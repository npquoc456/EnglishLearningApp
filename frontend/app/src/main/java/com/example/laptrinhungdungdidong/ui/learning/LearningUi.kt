package com.example.laptrinhungdungdidong.ui.learning

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton

internal object LearningUi {
    val burgundy = Color.rgb(156, 28, 64)
    val ink = Color.rgb(31, 41, 55)
    val muted = Color.rgb(107, 114, 128)
    val green = Color.rgb(22, 101, 52)
    val red = Color.rgb(185, 28, 28)
    fun dp(view: View, n: Int) = (n * view.resources.displayMetrics.density).toInt()
    fun background(color: Int, radius: Float = 16f): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
    }

    fun screen(activity: AppCompatActivity, title: String): LinearLayout {
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(250, 247, 248))
        }
        val bar = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(this, 12), dp(this, 8), dp(this, 16), dp(this, 8))
            setBackgroundColor(Color.WHITE)
        }
        bar.addView(TextView(activity).apply {
            text = "‹"; textSize = 32f; setTextColor(burgundy)
            gravity = Gravity.CENTER; contentDescription = "Quay lại"
            setOnClickListener { activity.finish() }
        }, LinearLayout.LayoutParams(dp(bar, 44), dp(bar, 44)))
        val heading = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        heading.addView(text(activity, "FLASHCARD VN", 10f, burgundy, true))
        heading.addView(text(activity, title, 19f, ink, true))
        bar.addView(heading)
        root.addView(bar)
        val scroll = ScrollView(activity).apply { isFillViewport = true }
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this, 16), dp(this, 16), dp(this, 16), dp(this, 24))
        }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        activity.setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            insets
        }
        return content
    }

    fun text(activity: AppCompatActivity, value: CharSequence, size: Float = 15f, color: Int = ink,
             bold: Boolean = false): TextView = TextView(activity).apply {
        text = value; textSize = size; setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setLineSpacing(4f, 1.08f)
        setPadding(0, dp(this, 4), 0, dp(this, 6))
    }

    fun button(activity: AppCompatActivity, label: String, primary: Boolean = true): MaterialButton =
        MaterialButton(activity).apply {
            text = label; isAllCaps = false; textSize = 14f
            cornerRadius = dp(this, 12)
            backgroundTintList = android.content.res.ColorStateList.valueOf(if (primary) burgundy else Color.WHITE)
            setTextColor(if (primary) Color.WHITE else burgundy)
            if (!primary) { strokeWidth = dp(this, 1); strokeColor = android.content.res.ColorStateList.valueOf(burgundy) }
            minHeight = dp(this, 48)
        }

    fun card(activity: AppCompatActivity): LinearLayout = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        background = background(Color.WHITE, dp(this, 16).toFloat())
        setPadding(dp(this, 18), dp(this, 16), dp(this, 18), dp(this, 16))
        val margin = dp(this, 12)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = margin }
    }
}
