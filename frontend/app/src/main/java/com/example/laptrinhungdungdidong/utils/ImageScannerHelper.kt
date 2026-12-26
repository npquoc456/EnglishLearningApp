package com.example.laptrinhungdungdidong.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class ScanMode {
    AUTO,
    OBJECT,
    OCR
}

data class OcrLineBox(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
)

data class ScannedVocabCandidate(
    val term: String,
    val definition: String,
    val phonetic: String = "",
    val wordType: String = "",
    val confidence: Float? = null,
    val source: String = "OCR"
)

object ImageScannerHelper {

    private val LEADING_BULLET_REGEX = Regex("^\\s*(?:\\d+[\\.\\)\\-:]|[•●▪\\-–—\\*])\\s*")
    private val SEPARATOR_REGEX = Regex("[:–—\\-=]")
    private val MULTI_SPACE_REGEX = Regex("\\s{2,}|\t")
    private val ENGLISH_TERM_REGEX = Regex("^[A-Za-z][A-Za-z'\\- ]{1,29}$")

    private val GENERIC_LABELS = setOf(
        "product", "material", "material property", "pattern", "font", "text",
        "rectangle", "square", "angle", "line", "brand", "logo", "design",
        "snapshot", "photography", "still life", "close-up", "macro photography",
        "monochrome", "black-and-white", "darkness", "shadow", "space", "event",
        "art", "illustration", "graphic design", "screenshot", "multimedia",
        "software", "circle", "oval", "symmetry", "line art"
    )

    fun parseOcrLines(lines: List<OcrLineBox>): List<ScannedVocabCandidate> {
        val cleaned = lines.filter { it.text.isNotBlank() }
        if (cleaned.isEmpty()) return emptyList()

        val sorted = cleaned.sortedBy { (it.top + it.bottom) / 2 }
        val rows = mutableListOf<MutableList<OcrLineBox>>()
        val rowCenters = mutableListOf<Int>()
        val rowHeights = mutableListOf<Int>()

        for (box in sorted) {
            val centerY = (box.top + box.bottom) / 2
            val height = max(1, box.bottom - box.top)
            var matchedIdx = -1
            for (i in rows.indices) {
                val threshold = max(rowHeights[i], height) * 0.65
                if (abs(centerY - rowCenters[i]) <= threshold) {
                    matchedIdx = i
                    break
                }
            }
            if (matchedIdx >= 0) {
                rows[matchedIdx].add(box)
                val all = rows[matchedIdx]
                rowCenters[matchedIdx] = all.map { (it.top + it.bottom) / 2 }.average().toInt()
                rowHeights[matchedIdx] = all.maxOf { max(1, it.bottom - it.top) }
            } else {
                rows.add(mutableListOf(box))
                rowCenters.add(centerY)
                rowHeights.add(height)
            }
        }

        val results = mutableListOf<ScannedVocabCandidate>()
        val seenTerms = mutableSetOf<String>()

        fun addCandidate(termRaw: String, defRaw: String) {
            val term = termRaw.replace(LEADING_BULLET_REGEX, "").trim()
            val def = defRaw.trim()
            if (term.length < 2) return
            val key = term.lowercase(Locale.US)
            if (seenTerms.add(key)) {
                results.add(
                    ScannedVocabCandidate(
                        term = term,
                        definition = def,
                        source = "OCR"
                    )
                )
            }
        }

        for (row in rows) {
            val ordered = row.sortedBy { it.left }
            if (ordered.size >= 2) {
                val firstText = ordered.first().text.replace(LEADING_BULLET_REGEX, "").trim()
                val restText = ordered.drop(1).joinToString(" ") { it.text.trim() }.trim()
                // If first column already contains a separator, parse each line independently
                if (SEPARATOR_REGEX.containsMatchIn(firstText)) {
                    for (box in ordered) {
                        parseSingleLine(box.text, ::addCandidate)
                    }
                } else if (firstText.isNotEmpty() && restText.isNotEmpty()) {
                    addCandidate(firstText, restText)
                }
            } else {
                parseSingleLine(ordered.first().text, ::addCandidate)
            }
            if (results.size >= 30) break
        }

        return results.take(30)
    }

    private fun parseSingleLine(
        rawLine: String,
        onFound: (term: String, def: String) -> Unit
    ) {
        val cleaned = rawLine.replace(LEADING_BULLET_REGEX, "").trim()
        if (cleaned.isEmpty()) return

        val sepParts = cleaned.split(SEPARATOR_REGEX, limit = 2)
        if (sepParts.size == 2 && sepParts[0].trim().isNotEmpty() && sepParts[1].trim().isNotEmpty()) {
            onFound(sepParts[0], sepParts[1])
            return
        }

        val spaceParts = cleaned.split(MULTI_SPACE_REGEX, limit = 2)
        if (spaceParts.size == 2 && spaceParts[0].trim().isNotEmpty() && spaceParts[1].trim().isNotEmpty()) {
            onFound(spaceParts[0], spaceParts[1])
            return
        }

        // Single English word/phrase without definition -> keep for auto-translation
        if (ENGLISH_TERM_REGEX.matches(cleaned) && cleaned.split(Regex("\\s+")).size <= 3) {
            onFound(cleaned, "")
        }
    }

    fun filterObjectLabels(rawLabels: List<Pair<String, Float>>): List<Pair<String, Float>> {
        val bestByLabel = linkedMapOf<String, Pair<String, Float>>()
        for ((rawName, confidence) in rawLabels) {
            val trimmed = rawName.trim()
            if (trimmed.isEmpty() || confidence < 0.55f) continue
            val key = trimmed.lowercase(Locale.US)
            if (key in GENERIC_LABELS) continue
            val existing = bestByLabel[key]
            if (existing == null || confidence > existing.second) {
                bestByLabel[key] = trimmed to confidence
            }
        }
        return bestByLabel.values
            .sortedByDescending { it.second }
            .take(10)
    }

    suspend fun scanImage(
        context: Context,
        uri: Uri,
        mode: ScanMode
    ): List<ScannedVocabCandidate> {
        val bitmap = withContext(Dispatchers.IO) {
            decodeOrientedBitmap(context, uri)
        }
        try {
            val rawCandidates = when (mode) {
                ScanMode.OCR -> runOcr(bitmap)
                ScanMode.OBJECT -> runObjectScan(bitmap)
                ScanMode.AUTO -> {
                    val ocrResults = runOcr(bitmap)
                    val hasPairedDefs = ocrResults.any { it.definition.isNotBlank() }
                    if (hasPairedDefs || ocrResults.size >= 3) {
                        ocrResults
                    } else {
                        val objectResults = runObjectScan(bitmap)
                        if (objectResults.isNotEmpty()) objectResults else ocrResults
                    }
                }
            }
            if (rawCandidates.isEmpty()) return emptyList()
            return enrichCandidates(rawCandidates)
        } finally {
            bitmap.recycle()
        }
    }

    private suspend fun runOcr(bitmap: Bitmap): List<ScannedVocabCandidate> {
        val image = InputImage.fromBitmap(bitmap, 0)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val visionText = recognizer.process(image).awaitResult()
        val lines = mutableListOf<OcrLineBox>()
        for (block in visionText.textBlocks) {
            for (line in block.lines) {
                val box = line.boundingBox ?: continue
                lines.add(
                    OcrLineBox(
                        text = line.text,
                        left = box.left,
                        top = box.top,
                        right = box.right,
                        bottom = box.bottom
                    )
                )
            }
        }
        return parseOcrLines(lines)
    }

    private suspend fun runObjectScan(bitmap: Bitmap): List<ScannedVocabCandidate> {
        val collected = mutableListOf<Pair<String, Float>>()
        val fullImage = InputImage.fromBitmap(bitmap, 0)

        val labeler = ImageLabeling.getClient(
            ImageLabelerOptions.Builder()
                .setConfidenceThreshold(0.55f)
                .build()
        )
        try {
            val fullLabels = labeler.process(fullImage).awaitResult()
            for (lbl in fullLabels) {
                collected.add(lbl.text to lbl.confidence)
            }
        } catch (_: Exception) {
        }

        val detector = ObjectDetection.getClient(
            ObjectDetectorOptions.Builder()
                .setDetectorMode(ObjectDetectorOptions.SINGLE_IMAGE_MODE)
                .enableMultipleObjects()
                .enableClassification()
                .build()
        )
        try {
            val detectedObjects = detector.process(fullImage).awaitResult()
            val validObjects = detectedObjects
                .filter { it.boundingBox.width() >= 48 && it.boundingBox.height() >= 48 }
                .take(5)

            for (obj in validObjects) {
                for (lbl in obj.labels) {
                    collected.add(lbl.text to lbl.confidence)
                }
                val box = obj.boundingBox
                val padX = (box.width() * 0.1f).toInt()
                val padY = (box.height() * 0.1f).toInt()
                val left = max(0, box.left - padX)
                val top = max(0, box.top - padY)
                val right = min(bitmap.width, box.right + padX)
                val bottom = min(bitmap.height, box.bottom + padY)
                val cropW = right - left
                val cropH = bottom - top
                if (cropW >= 48 && cropH >= 48) {
                    val cropBitmap = Bitmap.createBitmap(bitmap, left, top, cropW, cropH)
                    try {
                        val cropImage = InputImage.fromBitmap(cropBitmap, 0)
                        val cropLabels = labeler.process(cropImage).awaitResult()
                        for (lbl in cropLabels) {
                            collected.add(lbl.text to lbl.confidence)
                        }
                    } catch (_: Exception) {
                    } finally {
                        cropBitmap.recycle()
                    }
                }
            }
        } catch (_: Exception) {
        }

        return filterObjectLabels(collected).map { (label, conf) ->
            ScannedVocabCandidate(
                term = label.lowercase(Locale.US),
                definition = "",
                wordType = "noun",
                confidence = conf,
                source = "OBJECT"
            )
        }
    }

    private suspend fun enrichCandidates(
        candidates: List<ScannedVocabCandidate>
    ): List<ScannedVocabCandidate> = coroutineScope {
        val toEnrich = candidates.take(15)
        val remainder = candidates.drop(15)
        val enriched = toEnrich.map { candidate ->
            async(Dispatchers.IO) {
                val suggestion = withTimeoutOrNull(4500L) {
                    EnglishDictionaryHelper.lookupSuspend(candidate.term)
                }
                if (suggestion != null) {
                    candidate.copy(
                        definition = candidate.definition.ifBlank {
                            suggestion.definitions.firstOrNull().orEmpty()
                        },
                        phonetic = candidate.phonetic.ifBlank {
                            suggestion.phonetic.orEmpty()
                        },
                        wordType = candidate.wordType.ifBlank {
                            suggestion.wordType.orEmpty()
                        }
                    )
                } else {
                    candidate
                }
            }
        }.awaitAll()
        enriched + remainder
    }

    private fun decodeOrientedBitmap(context: Context, uri: Uri, maxDim: Int = 1280): Bitmap {
        val resolver = context.contentResolver

        val orientation = resolver.openInputStream(uri)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }

        var sampleSize = 1
        while (bounds.outWidth / sampleSize > maxDim || bounds.outHeight / sampleSize > maxDim) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: throw IllegalArgumentException("Không thể đọc ảnh từ thiết bị")

        val rotationDegrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (rotationDegrees == 0f) return decoded

        val matrix = Matrix().apply { postRotate(rotationDegrees) }
        val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (rotated !== decoded) decoded.recycle()
        return rotated
    }

    private suspend fun <T> Task<T>.awaitResult(): T =
        suspendCancellableCoroutine { cont ->
            addOnSuccessListener { result ->
                if (cont.isActive) cont.resume(result)
            }
            addOnFailureListener { e ->
                if (cont.isActive) cont.resumeWithException(e)
            }
        }
}
