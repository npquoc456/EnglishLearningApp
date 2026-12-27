"""AWS Lambda HTTP API v2 handler for English Learning App (NT118).

Tables (separate DynamoDB table per domain):
  - TABLE_NAME               : user profiles, flashcards, exercise attempts
  - FLASHCARD_SESSIONS_TABLE : flashcard practice sessions (analytics over last 20 sessions)
  - WRITING_REVIEWS_TABLE    : AI writing evaluation history (via 9router cx/gpt-5.6-sol)
  - STREAKS_TABLE            : daily learning streak logs + daily reminder settings

Routes:
  - GET    /health                        (public)
  - GET    /me                            (JWT)
  - PUT    /me                            (JWT)
  - POST   /me/avatar/upload-url          (JWT)
  - GET    /flashcards                    (JWT)
  - POST   /flashcards                    (JWT)
  - DELETE /flashcards/{id}               (JWT)
  - POST   /attempts                      (JWT)
  - GET    /attempts/summary              (JWT)
  - POST   /analytics/flashcard-sessions  (JWT)
  - GET    /analytics/flashcard-summary   (JWT)
  - POST   /writing/evaluate              (JWT)
  - GET    /writing/history               (JWT)
  - GET    /streaks                       (JWT)
  - PUT    /streaks/reminder              (JWT)
"""

from __future__ import annotations

import json
import logging
import os
import re
import urllib.error
import urllib.request
import uuid
from datetime import date, datetime, timedelta, timezone
from decimal import Decimal
from typing import Any

import boto3
from boto3.dynamodb.conditions import Key
from botocore.exceptions import ClientError

logger = logging.getLogger()
logger.setLevel(logging.INFO)

TABLE_NAME = os.environ.get("TABLE_NAME", "")
FLASHCARD_SESSIONS_TABLE = os.environ.get("FLASHCARD_SESSIONS_TABLE", "")
WRITING_REVIEWS_TABLE = os.environ.get("WRITING_REVIEWS_TABLE", "")
STREAKS_TABLE = os.environ.get("STREAKS_TABLE", "")
AVATARS_BUCKET = os.environ.get("AVATARS_BUCKET", "")
LLM_BASE_URL = os.environ.get("LLM_BASE_URL", "https://9router.onprem.site/v1").rstrip("/")
LLM_MODEL = os.environ.get("LLM_MODEL", "cx/gpt-5.6-sol")
LLM_API_KEY_PARAM = os.environ.get("LLM_API_KEY_PARAM", "/nt118-english-learning/dev/9router-api-key")

VN_TZ = timezone(timedelta(hours=7))

_dynamodb = None
_s3_client = None
_ssm_client = None
_cached_llm_key: str | None = None

ALLOWED_AVATAR_CONTENT_TYPES = {
    "image/jpeg": "jpg",
    "image/png": "png",
    "image/webp": "webp",
}

ALLOWED_EXERCISE_TYPES = {
    "Quiz",
    "FillBlank",
    "Listening",
    "Writing",
    "Speaking",
    "Trắc Nghiệm",
    "Điền Từ",
    "Luyện Nghe",
    "Luyện Viết",
    "Luyện Nói",
}

MAX_WEEKLY_SESSIONS = 7
PRESIGN_GET_EXPIRES_SECONDS = 900
PRESIGN_PUT_EXPIRES_SECONDS = 300
MAX_ANALYTICS_SESSIONS = 20
DEFAULT_REMINDER_TIMEZONE = "Asia/Ho_Chi_Minh"


def _get_table(table_name: str):
    global _dynamodb
    if _dynamodb is None:
        _dynamodb = boto3.resource("dynamodb")
    return _dynamodb.Table(table_name)


def _get_s3():
    global _s3_client
    if _s3_client is None:
        _s3_client = boto3.client("s3")
    return _s3_client


def _get_llm_api_key() -> str:
    global _cached_llm_key, _ssm_client
    if _cached_llm_key:
        return _cached_llm_key
    if _ssm_client is None:
        _ssm_client = boto3.client("ssm")
    resp = _ssm_client.get_parameter(Name=LLM_API_KEY_PARAM, WithDecryption=True)
    value = str(resp.get("Parameter", {}).get("Value", "")).strip()
    if not value:
        raise RuntimeError("LLM API key parameter is empty")
    _cached_llm_key = value
    return value


def _json_default(value: Any) -> Any:
    if isinstance(value, Decimal):
        if value % 1 == 0:
            return int(value)
        return float(value)
    raise TypeError(f"Object of type {type(value).__name__} is not JSON serializable")


def _response(status_code: int, body: dict[str, Any]) -> dict[str, Any]:
    return {
        "statusCode": status_code,
        "headers": {
            "Content-Type": "application/json; charset=utf-8",
            "Cache-Control": "no-store",
        },
        "body": json.dumps(body, default=_json_default, ensure_ascii=False),
    }


def _now_utc() -> datetime:
    return datetime.now(timezone.utc)


def _now_iso() -> str:
    return _now_utc().isoformat().replace("+00:00", "Z")


def _today_vn() -> date:
    return datetime.now(VN_TZ).date()


def _parse_json_body(event: dict[str, Any]) -> dict[str, Any] | None:
    raw = event.get("body")
    if raw is None or raw == "":
        return {}
    if event.get("isBase64Encoded"):
        import base64

        raw = base64.b64decode(raw).decode("utf-8")
    try:
        parsed = json.loads(raw)
    except (ValueError, TypeError):
        return None
    if not isinstance(parsed, dict):
        return None
    return parsed


def _get_claims(event: dict[str, Any]) -> dict[str, str]:
    claims = (
        event.get("requestContext", {})
        .get("authorizer", {})
        .get("jwt", {})
        .get("claims", {})
    )
    if not isinstance(claims, dict):
        return {}
    return {k: str(v) for k, v in claims.items() if v is not None}


def _default_display_name(claims: dict[str, str]) -> str:
    name = claims.get("name", "").strip()
    if name:
        return name[:80]
    given = claims.get("given_name", "").strip()
    family = claims.get("family_name", "").strip()
    combined = f"{given} {family}".strip()
    if combined:
        return combined[:80]
    email = claims.get("email", "").strip()
    if email and "@" in email:
        return email.split("@", 1)[0][:80]
    return "Learner"


def _user_pk(sub: str) -> str:
    return f"USER#{sub}"


def _query_by_prefix(table, pk: str, sk_prefix: str, scan_forward: bool = True, limit: int | None = None) -> list[dict[str, Any]]:
    items: list[dict[str, Any]] = []
    kwargs: dict[str, Any] = {
        "KeyConditionExpression": Key("PK").eq(pk) & Key("SK").begins_with(sk_prefix),
        "ScanIndexForward": scan_forward,
    }
    if limit is not None:
        kwargs["Limit"] = limit
    while True:
        result = table.query(**kwargs)
        items.extend(result.get("Items", []))
        if limit is not None and len(items) >= limit:
            return items[:limit]
        last_key = result.get("LastEvaluatedKey")
        if not last_key:
            break
        kwargs["ExclusiveStartKey"] = last_key
    return items


# ---------------------------------------------------------------------------
# Pure helper functions (unit-tested in backend/test_handler.py)
# ---------------------------------------------------------------------------


def aggregate_flashcard_sessions(sessions: list[dict[str, Any]]) -> dict[str, Any]:
    word_stats: dict[str, dict[str, Any]] = {}
    total_reviews = 0
    total_correct = 0
    total_ms = 0

    for session in sessions:
        items = session.get("items") or []
        for entry in items:
            word = str(entry.get("word", "")).strip()
            if not word:
                continue
            meaning = str(entry.get("meaning", "")).strip()
            is_correct = bool(entry.get("isCorrect", False))
            response_ms = int(entry.get("responseTimeMs", 0))
            if response_ms < 0:
                response_ms = 0

            key = word.lower()
            stat = word_stats.get(key)
            if stat is None:
                stat = {
                    "word": word,
                    "meaning": meaning,
                    "attempts": 0,
                    "wrongCount": 0,
                    "correctCount": 0,
                    "totalResponseMs": 0,
                    "maxResponseMs": 0,
                }
                word_stats[key] = stat
            elif not stat["meaning"] and meaning:
                stat["meaning"] = meaning

            stat["attempts"] += 1
            if is_correct:
                stat["correctCount"] += 1
                total_correct += 1
            else:
                stat["wrongCount"] += 1
            stat["totalResponseMs"] += response_ms
            if response_ms > stat["maxResponseMs"]:
                stat["maxResponseMs"] = response_ms

            total_reviews += 1
            total_ms += response_ms

    enriched: list[dict[str, Any]] = []
    for stat in word_stats.values():
        attempts = stat["attempts"]
        avg_ms = int(round(stat["totalResponseMs"] / attempts)) if attempts else 0
        error_rate = round((stat["wrongCount"] / attempts) * 100, 1) if attempts else 0.0
        enriched.append(
            {
                "word": stat["word"],
                "meaning": stat["meaning"],
                "attempts": attempts,
                "wrongCount": stat["wrongCount"],
                "correctCount": stat["correctCount"],
                "errorRate": error_rate,
                "avgResponseMs": avg_ms,
                "maxResponseMs": stat["maxResponseMs"],
            }
        )

    most_missed = [w for w in enriched if w["wrongCount"] > 0]
    most_missed.sort(key=lambda w: (-w["wrongCount"], -w["errorRate"], -w["avgResponseMs"]))

    slowest = list(enriched)
    slowest.sort(key=lambda w: (-w["avgResponseMs"], -w["maxResponseMs"], -w["wrongCount"]))

    overall_accuracy = round((total_correct / total_reviews) * 100, 1) if total_reviews else 0.0
    avg_decision_ms = int(round(total_ms / total_reviews)) if total_reviews else 0

    return {
        "totalSessions": len(sessions),
        "totalReviews": total_reviews,
        "overallAccuracy": overall_accuracy,
        "avgDecisionMs": avg_decision_ms,
        "mostMissedWords": most_missed[:10],
        "slowestWords": slowest[:10],
    }


def compute_streak_summary(day_items: list[dict[str, Any]], today: date) -> dict[str, Any]:
    counts_by_date: dict[str, int] = {}
    for item in day_items:
        sk = str(item.get("SK", ""))
        day_str = str(item.get("date", "")).strip()
        if not day_str and sk.startswith("DAY#"):
            day_str = sk[4:]
        if not day_str:
            continue
        count = int(item.get("activitiesCount", 0))
        if count > 0:
            counts_by_date[day_str] = count

    parsed_dates: list[date] = []
    for ds in counts_by_date:
        try:
            parsed_dates.append(date.fromisoformat(ds))
        except ValueError:
            continue
    active_set = set(parsed_dates)

    learned_today = today in active_set

    current_streak = 0
    cursor = today if learned_today else (today - timedelta(days=1))
    while cursor in active_set:
        current_streak += 1
        cursor -= timedelta(days=1)

    longest_streak = 0
    run = 0
    prev: date | None = None
    for d in sorted(active_set):
        if prev is not None and (d - prev).days == 1:
            run += 1
        else:
            run = 1
        if run > longest_streak:
            longest_streak = run
        prev = d

    last_7_days = []
    for offset in range(6, -1, -1):
        d = today - timedelta(days=offset)
        ds = d.isoformat()
        cnt = counts_by_date.get(ds, 0)
        last_7_days.append({"date": ds, "active": cnt > 0, "activitiesCount": cnt})

    return {
        "currentStreak": current_streak,
        "longestStreak": longest_streak,
        "learnedToday": learned_today,
        "last7Days": last_7_days,
    }


def _normalize_error_details(raw: Any) -> list[dict[str, str]]:
    if not isinstance(raw, list):
        return []
    out: list[dict[str, str]] = []
    for item in raw[:12]:
        if isinstance(item, dict):
            original = ""
            correction = ""
            explanation = ""
            for k in ("original", "word", "error", "mistake"):
                if item.get(k):
                    original = str(item[k]).strip()
                    break
            for k in ("correction", "fix", "suggested"):
                if item.get(k):
                    correction = str(item[k]).strip()
                    break
            for k in ("explanationVi", "explanation", "reason"):
                if item.get(k):
                    explanation = str(item[k]).strip()
                    break
            if original or correction or explanation:
                out.append(
                    {
                        "original": original,
                        "correction": correction,
                        "explanationVi": explanation,
                    }
                )
        elif isinstance(item, str):
            text = item.strip()
            if text:
                out.append({"original": "", "correction": "", "explanationVi": text})
    return out


def _format_error_strings(details: list[dict[str, str]]) -> list[str]:
    out: list[str] = []
    for d in details:
        original = d.get("original", "")
        correction = d.get("correction", "")
        explanation = d.get("explanationVi", "")
        if original and correction:
            base = f"\"{original}\" → \"{correction}\""
            out.append(f"{base}: {explanation}" if explanation else base)
        elif explanation:
            out.append(explanation)
    return out


def parse_llm_evaluation_json(raw_text: str, fallback_text: str = "") -> dict[str, Any]:
    cleaned = raw_text.strip()
    fence_match = re.search(r"```(?:json)?\s*(\{.*?\})\s*```", cleaned, flags=re.DOTALL)
    candidate = fence_match.group(1) if fence_match else cleaned
    if not candidate.startswith("{"):
        start = candidate.find("{")
        end = candidate.rfind("}")
        if start >= 0 and end > start:
            candidate = candidate[start : end + 1]

    parsed = json.loads(candidate)
    if not isinstance(parsed, dict):
        raise ValueError("LLM output JSON is not an object")

    try:
        score = int(round(float(parsed.get("score", 0))))
    except (TypeError, ValueError):
        score = 0
    score = max(0, min(100, score))

    corrected = str(parsed.get("correctedText", "")).strip() or fallback_text
    grammar_details = _normalize_error_details(parsed.get("grammarErrors"))
    spelling_details = _normalize_error_details(parsed.get("spellingErrors"))
    grammar_errors = _format_error_strings(grammar_details)
    spelling_errors = _format_error_strings(spelling_details)
    feedback_vi = str(parsed.get("overallFeedbackVi", "")).strip()
    if not feedback_vi:
        feedback_vi = "AI đã kiểm tra bài viết của bạn."

    return {
        "score": score,
        "correctedText": corrected,
        "grammarDetails": grammar_details,
        "spellingDetails": spelling_details,
        "grammarErrors": grammar_errors,
        "spellingErrors": spelling_errors,
        "overallFeedbackVi": feedback_vi,
    }


def _extract_responses_text(data: dict[str, Any]) -> str:
    output = data.get("output")
    if isinstance(output, list):
        chunks: list[str] = []
        for item in output:
            if not isinstance(item, dict):
                continue
            for content in item.get("content") or []:
                if isinstance(content, dict) and content.get("type") == "output_text":
                    chunks.append(str(content.get("text", "")))
        if chunks:
            return "\n".join(chunks).strip()
    if isinstance(data.get("output_text"), str):
        return data["output_text"].strip()
    choices = data.get("choices")
    if isinstance(choices, list) and choices:
        msg = choices[0].get("message", {})
        if isinstance(msg, dict) and msg.get("content"):
            return str(msg["content"]).strip()
    return ""


def _call_9router_evaluate(prompt_topic: str, user_text: str) -> dict[str, Any]:
    api_key = _get_llm_api_key()
    instructions = (
        "Bạn là giáo viên tiếng Anh chuyên sửa bài cho học viên Việt Nam. "
        "Hãy đánh giá lỗi ngữ pháp và lỗi chính tả của đoạn viết tiếng Anh. "
        "BẮT BUỘC trả về DUY NHẤT JSON hợp lệ với đúng cấu trúc sau: "
        "{\"score\": số nguyên 0-100, "
        "\"correctedText\": \"đoạn tiếng Anh đã sửa hoàn chỉnh\", "
        "\"grammarErrors\": [{\"original\": \"từ/cụm sai đúng như trong bài gốc\", \"correction\": \"từ/cụm đúng trong bài đã sửa\", \"explanationVi\": \"giải thích ngắn gọn HOÀN TOÀN BẰNG TIẾNG VIỆT\"}], "
        "\"spellingErrors\": [{\"original\": \"từ sai chính tả đúng như trong bài gốc\", \"correction\": \"từ viết đúng trong bài đã sửa\", \"explanationVi\": \"giải thích ngắn gọn HOÀN TOÀN BẰNG TIẾNG VIỆT\"}], "
        "\"overallFeedbackVi\": \"nhận xét khích lệ ngắn gọn bằng tiếng Việt\"}. "
        "QUY TẮC BẮT BUỘC: Mọi explanationVi và overallFeedbackVi PHẢI viết bằng tiếng Việt tự nhiên, KHÔNG viết câu giải thích bằng tiếng Anh (chỉ để từ tiếng Anh trong ngoặc kép để đối chiếu)."
    )
    user_message = f"Prompt topic: {prompt_topic or 'Free writing'}\nLearner writing:\n{user_text}"
    headers = {
        "Authorization": f"Bearer {api_key}",
        "Content-Type": "application/json",
        "User-Agent": "english-learning-backend/1.0",
    }

    responses_payload = {
        "model": LLM_MODEL,
        "instructions": instructions,
        "input": user_message,
        "max_output_tokens": 1200,
    }
    req = urllib.request.Request(
        f"{LLM_BASE_URL}/responses",
        data=json.dumps(responses_payload).encode("utf-8"),
        headers=headers,
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=22) as resp:
            raw_json = json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as exc:
        if exc.code not in (404, 405):
            raise
        chat_payload = {
            "model": LLM_MODEL,
            "messages": [
                {"role": "system", "content": instructions},
                {"role": "user", "content": user_message},
            ],
            "max_tokens": 1200,
        }
        chat_req = urllib.request.Request(
            f"{LLM_BASE_URL}/chat/completions",
            data=json.dumps(chat_payload).encode("utf-8"),
            headers=headers,
            method="POST",
        )
        with urllib.request.urlopen(chat_req, timeout=22) as resp:
            raw_json = json.loads(resp.read().decode("utf-8"))

    raw_text = _extract_responses_text(raw_json)
    if not raw_text:
        raise ValueError("LLM returned empty text")
    return parse_llm_evaluation_json(raw_text, fallback_text=user_text)


def parse_flashcard_enrich_json(raw_text: str, word: str) -> dict[str, str]:
    cleaned = raw_text.strip()
    fence_match = re.search(r"```(?:json)?\s*(\{.*?\})\s*```", cleaned, flags=re.DOTALL)
    candidate = fence_match.group(1) if fence_match else cleaned
    if not candidate.startswith("{"):
        start = candidate.find("{")
        end = candidate.rfind("}")
        if start >= 0 and end > start:
            candidate = candidate[start : end + 1]
    parsed = json.loads(candidate)
    if not isinstance(parsed, dict):
        raise ValueError("LLM output JSON is not an object")
    word_type = str(parsed.get("type", "")).strip()[:40]
    meaning = str(parsed.get("meaning", "")).strip()[:300]
    example = str(parsed.get("example", "")).strip()[:500]
    if not meaning:
        raise ValueError("Missing meaning in LLM response")
    return {
        "word": word,
        "type": word_type,
        "meaning": meaning,
        "example": example,
    }


def _call_9router_enrich(word: str) -> dict[str, str]:
    api_key = _get_llm_api_key()
    instructions = (
        "Bạn là từ điển Anh-Việt cho người học tiếng Anh. "
        "Hãy trả về DUY NHẤT JSON hợp lệ với đúng 3 khóa: "
        "{\"type\": \"Noun/Verb/Adjective/Adverb/Phrase\", "
        "\"meaning\": \"nghĩa tiếng Việt ngắn gọn, dễ hiểu\", "
        "\"example\": \"1 câu ví dụ tiếng Anh tự nhiên có dùng từ này\"}."
    )
    headers = {
        "Authorization": f"Bearer {api_key}",
        "Content-Type": "application/json",
        "User-Agent": "english-learning-backend/1.0",
    }
    responses_payload = {
        "model": LLM_MODEL,
        "instructions": instructions,
        "input": f"Từ vựng: {word}",
        "max_output_tokens": 500,
    }
    req = urllib.request.Request(
        f"{LLM_BASE_URL}/responses",
        data=json.dumps(responses_payload).encode("utf-8"),
        headers=headers,
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=20) as resp:
            raw_json = json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as exc:
        if exc.code not in (404, 405):
            raise
        chat_payload = {
            "model": LLM_MODEL,
            "messages": [
                {"role": "system", "content": instructions},
                {"role": "user", "content": f"Từ vựng: {word}"},
            ],
            "max_tokens": 500,
        }
        chat_req = urllib.request.Request(
            f"{LLM_BASE_URL}/chat/completions",
            data=json.dumps(chat_payload).encode("utf-8"),
            headers=headers,
            method="POST",
        )
        with urllib.request.urlopen(chat_req, timeout=20) as resp:
            raw_json = json.loads(resp.read().decode("utf-8"))

    raw_text = _extract_responses_text(raw_json)
    if not raw_text:
        raise ValueError("LLM returned empty text")
    return parse_flashcard_enrich_json(raw_text, word)


def _handle_enrich_flashcard(body: dict[str, Any]) -> dict[str, Any]:
    word = str(body.get("word", "")).strip()
    if not word or len(word) > 60:
        return _response(400, {"error": "word must be between 1 and 60 characters"})
    try:
        result = _call_9router_enrich(word)
    except urllib.error.HTTPError as exc:
        logger.exception("9router HTTP error on enrich code=%s", exc.code)
        return _response(502, {"error": f"AI service returned HTTP {exc.code}"})
    except Exception:
        logger.exception("Failed to enrich flashcard with 9router")
        return _response(502, {"error": "AI auto-fill failed. Please try again."})
    return _response(200, result)


# ---------------------------------------------------------------------------
# Streak helper
# ---------------------------------------------------------------------------


def _record_daily_activity(sub: str, kind: str) -> None:
    if not STREAKS_TABLE:
        return
    table = _get_table(STREAKS_TABLE)
    today_str = _today_vn().isoformat()
    now = _now_iso()
    kind_field = {
        "flashcard": "flashcardCount",
        "writing": "writingCount",
        "quiz": "quizCount",
    }.get(kind, "otherCount")

    try:
        table.update_item(
            Key={"PK": _user_pk(sub), "SK": f"DAY#{today_str}"},
            UpdateExpression=(
                f"SET #d = :day, updatedAt = :ua "
                f"ADD activitiesCount :one, {kind_field} :one"
            ),
            ExpressionAttributeNames={"#d": "date"},
            ExpressionAttributeValues={
                ":day": today_str,
                ":ua": now,
                ":one": 1,
            },
        )
    except ClientError:
        logger.exception("Failed to record daily streak activity sub=%s kind=%s", sub, kind)


def _compute_stats(pk: str) -> tuple[dict[str, int], list[dict[str, Any]]]:
    app_table = _get_table(TABLE_NAME)
    cards = _query_by_prefix(app_table, pk, "CARD#")
    attempts = _query_by_prefix(app_table, pk, "ATTEMPT#")

    writing_reviews: list[dict[str, Any]] = []
    if WRITING_REVIEWS_TABLE:
        writing_reviews = _query_by_prefix(_get_table(WRITING_REVIEWS_TABLE), pk, "WRITING#")

    flashcard_sessions: list[dict[str, Any]] = []
    if FLASHCARD_SESSIONS_TABLE:
        flashcard_sessions = _query_by_prefix(_get_table(FLASHCARD_SESSIONS_TABLE), pk, "SESSION#")

    learned_words: set[str] = set()
    for card in cards:
        w = str(card.get("word", "")).strip().lower()
        if w:
            learned_words.add(w)
    for session in flashcard_sessions:
        for entry in session.get("items") or []:
            if bool(entry.get("isCorrect", False)):
                w = str(entry.get("word", "")).strip().lower()
                if w:
                    learned_words.add(w)

    words_learned = len(learned_words)
    sessions_count = len(attempts) + len(writing_reviews) + len(flashcard_sessions)

    today_vn = _today_vn()
    week_ago_vn = today_vn - timedelta(days=6)
    weekly_sessions = 0
    attempt_dates: set[str] = set()

    for item in attempts + writing_reviews + flashcard_sessions:
        created_at = str(item.get("createdAt", ""))
        if not created_at:
            continue
        try:
            dt = datetime.fromisoformat(created_at.replace("Z", "+00:00"))
        except ValueError:
            continue
        dt_vn = dt.astimezone(VN_TZ)
        attempt_dates.add(dt_vn.date().isoformat())
        if dt_vn.date() >= week_ago_vn:
            weekly_sessions += 1

    day_streak = 0
    if STREAKS_TABLE:
        day_items = _query_by_prefix(_get_table(STREAKS_TABLE), pk, "DAY#")
        streak_summary = compute_streak_summary(day_items, today_vn)
        day_streak = streak_summary["currentStreak"]
    else:
        cursor_date = today_vn
        if cursor_date.isoformat() not in attempt_dates:
            yesterday = cursor_date - timedelta(days=1)
            if yesterday.isoformat() in attempt_dates:
                cursor_date = yesterday
        while cursor_date.isoformat() in attempt_dates:
            day_streak += 1
            cursor_date -= timedelta(days=1)

    weekly_progress = min(100, int(round((weekly_sessions / MAX_WEEKLY_SESSIONS) * 100)))

    stats = {
        "wordsLearned": words_learned,
        "sessionsCount": sessions_count,
        "dayStreak": day_streak,
        "weeklyProgress": weekly_progress,
    }
    return stats, attempts


# ---------------------------------------------------------------------------
# Existing handlers: Profile, Avatar, Flashcards, Attempts
# ---------------------------------------------------------------------------


def _build_presigned_get(key: str) -> str | None:
    if not key:
        return None
    try:
        return _get_s3().generate_presigned_url(
            "get_object",
            Params={"Bucket": AVATARS_BUCKET, "Key": key},
            ExpiresIn=PRESIGN_GET_EXPIRES_SECONDS,
        )
    except ClientError:
        logger.exception("Failed to generate presigned GET URL")
        return None


def _ensure_profile(sub: str, claims: dict[str, str]) -> dict[str, Any]:
    app_table = _get_table(TABLE_NAME)
    pk = _user_pk(sub)
    resp = app_table.get_item(Key={"PK": pk, "SK": "PROFILE"})
    item = resp.get("Item")
    if item:
        return item

    now = _now_iso()
    item = {
        "PK": pk,
        "SK": "PROFILE",
        "userId": sub,
        "email": claims.get("email", ""),
        "displayName": _default_display_name(claims),
        "learningGoal": "IELTS 6.5",
        "dailyMinutes": 20,
        "phoneNumber": "",
        "avatarKey": "",
        "createdAt": now,
        "updatedAt": now,
    }
    app_table.put_item(
        Item=item,
        ConditionExpression="attribute_not_exists(PK)",
    )
    return item


def _format_profile(item: dict[str, Any], stats: dict[str, int]) -> dict[str, Any]:
    avatar_key = str(item.get("avatarKey", ""))
    return {
        "userId": item.get("userId", ""),
        "email": item.get("email", ""),
        "displayName": item.get("displayName", "Learner"),
        "learningGoal": item.get("learningGoal", "IELTS 6.5"),
        "dailyMinutes": int(item.get("dailyMinutes", 20)),
        "phoneNumber": item.get("phoneNumber", ""),
        "avatarKey": avatar_key,
        "avatarUrl": _build_presigned_get(avatar_key),
        "createdAt": item.get("createdAt", ""),
        "updatedAt": item.get("updatedAt", ""),
        "stats": stats,
    }


def _handle_get_me(sub: str, claims: dict[str, str]) -> dict[str, Any]:
    pk = _user_pk(sub)
    try:
        item = _ensure_profile(sub, claims)
    except ClientError as exc:
        if exc.response.get("Error", {}).get("Code") == "ConditionalCheckFailedException":
            item = _get_table(TABLE_NAME).get_item(Key={"PK": pk, "SK": "PROFILE"}).get("Item", {})
        else:
            raise
    stats, _ = _compute_stats(pk)
    return _response(200, _format_profile(item, stats))


def _handle_put_me(sub: str, claims: dict[str, str], body: dict[str, Any]) -> dict[str, Any]:
    display_name = str(body.get("displayName", "")).strip()
    learning_goal = str(body.get("learningGoal", "")).strip()
    phone_number = str(body.get("phoneNumber", "")).strip()
    raw_minutes = body.get("dailyMinutes")

    if not display_name or len(display_name) > 80:
        return _response(400, {"error": "displayName must be between 1 and 80 characters"})
    if not learning_goal or len(learning_goal) > 80:
        return _response(400, {"error": "learningGoal must be between 1 and 80 characters"})
    if len(phone_number) > 30:
        return _response(400, {"error": "phoneNumber must be at most 30 characters"})

    try:
        if isinstance(raw_minutes, bool) or raw_minutes is None:
            raise ValueError("invalid")
        daily_minutes = int(raw_minutes)
    except (TypeError, ValueError):
        return _response(400, {"error": "dailyMinutes must be an integer between 1 and 480"})
    if daily_minutes < 1 or daily_minutes > 480:
        return _response(400, {"error": "dailyMinutes must be between 1 and 480"})

    pk = _user_pk(sub)
    _ensure_profile(sub, claims)
    now = _now_iso()

    result = _get_table(TABLE_NAME).update_item(
        Key={"PK": pk, "SK": "PROFILE"},
        UpdateExpression=(
            "SET displayName = :dn, learningGoal = :lg, "
            "dailyMinutes = :dm, phoneNumber = :pn, updatedAt = :ua"
        ),
        ExpressionAttributeValues={
            ":dn": display_name,
            ":lg": learning_goal,
            ":dm": daily_minutes,
            ":pn": phone_number,
            ":ua": now,
        },
        ReturnValues="ALL_NEW",
    )
    stats, _ = _compute_stats(pk)
    return _response(200, _format_profile(result.get("Attributes", {}), stats))


def _handle_avatar_upload_url(sub: str, claims: dict[str, str], body: dict[str, Any]) -> dict[str, Any]:
    content_type = str(body.get("contentType", "")).strip().lower()
    ext = ALLOWED_AVATAR_CONTENT_TYPES.get(content_type)
    if not ext:
        return _response(
            400,
            {"error": "contentType must be one of: image/jpeg, image/png, image/webp"},
        )

    pk = _user_pk(sub)
    _ensure_profile(sub, claims)

    avatar_key = f"avatars/{sub}/avatar.{ext}"
    upload_url = _get_s3().generate_presigned_url(
        "put_object",
        Params={
            "Bucket": AVATARS_BUCKET,
            "Key": avatar_key,
            "ContentType": content_type,
        },
        ExpiresIn=PRESIGN_PUT_EXPIRES_SECONDS,
    )

    _get_table(TABLE_NAME).update_item(
        Key={"PK": pk, "SK": "PROFILE"},
        UpdateExpression="SET avatarKey = :ak, updatedAt = :ua",
        ExpressionAttributeValues={
            ":ak": avatar_key,
            ":ua": _now_iso(),
        },
    )

    return _response(
        200,
        {
            "uploadUrl": upload_url,
            "avatarKey": avatar_key,
            "contentType": content_type,
            "expiresIn": PRESIGN_PUT_EXPIRES_SECONDS,
        },
    )


def _format_card(item: dict[str, Any]) -> dict[str, Any]:
    return {
        "id": item.get("cardId", ""),
        "word": item.get("word", ""),
        "type": item.get("type", ""),
        "meaning": item.get("meaning", ""),
        "example": item.get("example", ""),
        "createdAt": item.get("createdAt", ""),
    }


def _handle_list_flashcards(sub: str) -> dict[str, Any]:
    items = _query_by_prefix(_get_table(TABLE_NAME), _user_pk(sub), "CARD#")
    items.sort(key=lambda x: str(x.get("createdAt", "")), reverse=True)
    return _response(200, {"items": [_format_card(item) for item in items]})


def _handle_create_flashcard(sub: str, body: dict[str, Any]) -> dict[str, Any]:
    word = str(body.get("word", "")).strip()
    meaning = str(body.get("meaning", "")).strip()
    word_type = str(body.get("type", "")).strip()
    example = str(body.get("example", "")).strip()

    if not word or len(word) > 100:
        return _response(400, {"error": "word must be between 1 and 100 characters"})
    if not meaning or len(meaning) > 300:
        return _response(400, {"error": "meaning must be between 1 and 300 characters"})
    if len(word_type) > 40:
        return _response(400, {"error": "type must be at most 40 characters"})
    if len(example) > 500:
        return _response(400, {"error": "example must be at most 500 characters"})

    card_id = uuid.uuid4().hex
    item = {
        "PK": _user_pk(sub),
        "SK": f"CARD#{card_id}",
        "cardId": card_id,
        "word": word,
        "type": word_type,
        "meaning": meaning,
        "example": example,
        "createdAt": _now_iso(),
    }
    _get_table(TABLE_NAME).put_item(Item=item)
    return _response(201, _format_card(item))


def _handle_delete_flashcard(sub: str, card_id: str) -> dict[str, Any]:
    card_id = card_id.strip()
    if not card_id or len(card_id) > 64 or "/" in card_id:
        return _response(400, {"error": "Invalid flashcard id"})
    try:
        _get_table(TABLE_NAME).delete_item(
            Key={"PK": _user_pk(sub), "SK": f"CARD#{card_id}"},
            ConditionExpression="attribute_exists(PK)",
        )
    except ClientError as exc:
        if exc.response.get("Error", {}).get("Code") == "ConditionalCheckFailedException":
            return _response(404, {"error": "Flashcard not found"})
        raise
    return _response(200, {"deleted": True, "id": card_id})


def _format_attempt(item: dict[str, Any]) -> dict[str, Any]:
    return {
        "id": item.get("attemptId", ""),
        "exerciseType": item.get("exerciseType", ""),
        "score": int(item.get("score", 0)),
        "total": int(item.get("total", 0)),
        "createdAt": item.get("createdAt", ""),
    }


def _handle_create_attempt(sub: str, body: dict[str, Any]) -> dict[str, Any]:
    exercise_type = str(body.get("exerciseType", "")).strip()
    raw_score = body.get("score")
    raw_total = body.get("total")

    if exercise_type not in ALLOWED_EXERCISE_TYPES:
        return _response(400, {"error": "Invalid exerciseType"})
    try:
        if isinstance(raw_score, bool) or isinstance(raw_total, bool):
            raise ValueError("bool not allowed")
        score = int(raw_score)
        total = int(raw_total)
    except (TypeError, ValueError):
        return _response(400, {"error": "score and total must be integers"})
    if total < 1 or score < 0 or score > total:
        return _response(400, {"error": "score must be between 0 and total, and total >= 1"})

    pk = _user_pk(sub)
    now = _now_iso()
    attempt_id = uuid.uuid4().hex[:12]
    item = {
        "PK": pk,
        "SK": f"ATTEMPT#{now}#{attempt_id}",
        "attemptId": attempt_id,
        "exerciseType": exercise_type,
        "score": score,
        "total": total,
        "createdAt": now,
    }
    _get_table(TABLE_NAME).put_item(Item=item)
    _record_daily_activity(sub, "quiz")
    stats, _ = _compute_stats(pk)
    return _response(201, {"attempt": _format_attempt(item), "stats": stats})


def _handle_attempts_summary(sub: str) -> dict[str, Any]:
    stats, attempts = _compute_stats(_user_pk(sub))
    attempts.sort(key=lambda x: str(x.get("createdAt", "")), reverse=True)
    recent = [_format_attempt(item) for item in attempts[:20]]
    return _response(200, {"stats": stats, "recent": recent})


# ---------------------------------------------------------------------------
# Feature 1: Flashcard practice sessions & analytics (separate DynamoDB table)
# ---------------------------------------------------------------------------


def _handle_create_flashcard_session(sub: str, body: dict[str, Any]) -> dict[str, Any]:
    raw_items = body.get("items")
    if not isinstance(raw_items, list) or not (1 <= len(raw_items) <= 100):
        return _response(400, {"error": "items must be a list of 1 to 100 flashcard reviews"})

    cleaned_items: list[dict[str, Any]] = []
    wrong_count = 0
    total_ms = 0

    for entry in raw_items:
        if not isinstance(entry, dict):
            return _response(400, {"error": "each review item must be an object"})
        word = str(entry.get("word", "")).strip()
        meaning = str(entry.get("meaning", "")).strip()
        is_correct = entry.get("isCorrect")
        raw_ms = entry.get("responseTimeMs")

        if not word or len(word) > 100:
            return _response(400, {"error": "word must be between 1 and 100 characters"})
        if len(meaning) > 300:
            return _response(400, {"error": "meaning must be at most 300 characters"})
        if not isinstance(is_correct, bool):
            return _response(400, {"error": "isCorrect must be a boolean"})
        try:
            if isinstance(raw_ms, bool) or raw_ms is None:
                raise ValueError("invalid ms")
            response_ms = int(raw_ms)
        except (TypeError, ValueError):
            return _response(400, {"error": "responseTimeMs must be an integer"})
        if response_ms < 50 or response_ms > 300_000:
            response_ms = max(50, min(300_000, response_ms))

        if not is_correct:
            wrong_count += 1
        total_ms += response_ms
        cleaned_items.append(
            {
                "word": word,
                "meaning": meaning,
                "isCorrect": is_correct,
                "responseTimeMs": response_ms,
            }
        )

    now = _now_iso()
    session_id = uuid.uuid4().hex[:12]
    avg_ms = int(round(total_ms / len(cleaned_items)))
    item = {
        "PK": _user_pk(sub),
        "SK": f"SESSION#{now}#{session_id}",
        "sessionId": session_id,
        "totalCards": len(cleaned_items),
        "wrongCount": wrong_count,
        "avgResponseMs": avg_ms,
        "items": cleaned_items,
        "createdAt": now,
    }
    _get_table(FLASHCARD_SESSIONS_TABLE).put_item(Item=item)
    _record_daily_activity(sub, "flashcard")

    return _response(
        201,
        {
            "sessionId": session_id,
            "totalCards": len(cleaned_items),
            "wrongCount": wrong_count,
            "avgResponseMs": avg_ms,
            "createdAt": now,
        },
    )


def _handle_flashcard_analytics(sub: str) -> dict[str, Any]:
    sessions = _query_by_prefix(
        _get_table(FLASHCARD_SESSIONS_TABLE),
        _user_pk(sub),
        "SESSION#",
        scan_forward=False,
        limit=MAX_ANALYTICS_SESSIONS,
    )
    summary = aggregate_flashcard_sessions(sessions)
    return _response(200, summary)


# ---------------------------------------------------------------------------
# Feature 2: AI Writing Evaluation via 9router cx/gpt-5.6-sol (separate table)
# ---------------------------------------------------------------------------


def _format_writing_review(item: dict[str, Any]) -> dict[str, Any]:
    return {
        "id": item.get("reviewId", ""),
        "prompt": item.get("prompt", ""),
        "userText": item.get("userText", ""),
        "score": int(item.get("score", 0)),
        "correctedText": item.get("correctedText", ""),
        "grammarDetails": item.get("grammarDetails", []),
        "spellingDetails": item.get("spellingDetails", []),
        "grammarErrors": item.get("grammarErrors", []),
        "spellingErrors": item.get("spellingErrors", []),
        "overallFeedbackVi": item.get("overallFeedbackVi", ""),
        "modelId": item.get("modelId", LLM_MODEL),
        "createdAt": item.get("createdAt", ""),
    }


def _handle_evaluate_writing(sub: str, body: dict[str, Any]) -> dict[str, Any]:
    prompt_topic = str(body.get("prompt", "")).strip()
    user_text = str(body.get("userText", "")).strip()

    if len(prompt_topic) > 400:
        return _response(400, {"error": "prompt must be at most 400 characters"})
    if len(user_text) < 5 or len(user_text) > 1500:
        return _response(400, {"error": "userText must be between 5 and 1500 characters"})

    try:
        evaluation = _call_9router_evaluate(prompt_topic, user_text)
    except urllib.error.HTTPError as exc:
        logger.exception("9router HTTP error code=%s", exc.code)
        return _response(502, {"error": f"AI service returned HTTP {exc.code}"})
    except Exception:
        logger.exception("Failed to evaluate writing with 9router")
        return _response(502, {"error": "AI writing evaluation failed. Please try again."})

    now = _now_iso()
    review_id = uuid.uuid4().hex[:12]
    item = {
        "PK": _user_pk(sub),
        "SK": f"WRITING#{now}#{review_id}",
        "reviewId": review_id,
        "prompt": prompt_topic,
        "userText": user_text,
        "score": evaluation["score"],
        "correctedText": evaluation["correctedText"],
        "grammarDetails": evaluation["grammarDetails"],
        "spellingDetails": evaluation["spellingDetails"],
        "grammarErrors": evaluation["grammarErrors"],
        "spellingErrors": evaluation["spellingErrors"],
        "overallFeedbackVi": evaluation["overallFeedbackVi"],
        "modelId": LLM_MODEL,
        "createdAt": now,
    }
    _get_table(WRITING_REVIEWS_TABLE).put_item(Item=item)
    _record_daily_activity(sub, "writing")

    return _response(200, _format_writing_review(item))


def _handle_writing_history(sub: str) -> dict[str, Any]:
    items = _query_by_prefix(
        _get_table(WRITING_REVIEWS_TABLE),
        _user_pk(sub),
        "WRITING#",
        scan_forward=False,
        limit=20,
    )
    return _response(200, {"items": [_format_writing_review(item) for item in items]})


# ---------------------------------------------------------------------------
# Feature 3: Streaks & Daily Reminder settings (separate DynamoDB table)
# ---------------------------------------------------------------------------


def _handle_get_streaks(sub: str) -> dict[str, Any]:
    table = _get_table(STREAKS_TABLE)
    pk = _user_pk(sub)
    settings_resp = table.get_item(Key={"PK": pk, "SK": "SETTINGS"})
    settings_item = settings_resp.get("Item") or {}
    reminder = {
        "enabled": bool(settings_item.get("reminderEnabled", False)),
        "hour": int(settings_item.get("reminderHour", 20)),
        "minute": int(settings_item.get("reminderMinute", 0)),
        "timezone": str(settings_item.get("timezone", DEFAULT_REMINDER_TIMEZONE)),
    }
    day_items = _query_by_prefix(table, pk, "DAY#")
    summary = compute_streak_summary(day_items, _today_vn())
    summary["reminder"] = reminder
    return _response(200, summary)


def _handle_put_reminder(sub: str, body: dict[str, Any]) -> dict[str, Any]:
    enabled = body.get("enabled")
    raw_hour = body.get("hour")
    raw_minute = body.get("minute")
    tz = str(body.get("timezone", DEFAULT_REMINDER_TIMEZONE)).strip() or DEFAULT_REMINDER_TIMEZONE

    if not isinstance(enabled, bool):
        return _response(400, {"error": "enabled must be a boolean"})
    try:
        if isinstance(raw_hour, bool) or isinstance(raw_minute, bool):
            raise ValueError("bool not allowed")
        hour = int(raw_hour)
        minute = int(raw_minute)
    except (TypeError, ValueError):
        return _response(400, {"error": "hour and minute must be integers"})
    if not (0 <= hour <= 23) or not (0 <= minute <= 59):
        return _response(400, {"error": "hour must be 0..23 and minute must be 0..59"})
    if len(tz) > 64:
        return _response(400, {"error": "timezone must be at most 64 characters"})

    table = _get_table(STREAKS_TABLE)
    table.put_item(
        Item={
            "PK": _user_pk(sub),
            "SK": "SETTINGS",
            "reminderEnabled": enabled,
            "reminderHour": hour,
            "reminderMinute": minute,
            "timezone": tz,
            "updatedAt": _now_iso(),
        }
    )
    return _response(
        200,
        {
            "reminder": {
                "enabled": enabled,
                "hour": hour,
                "minute": minute,
                "timezone": tz,
            }
        },
    )


# ---------------------------------------------------------------------------
# Entry point
# ---------------------------------------------------------------------------


def lambda_handler(event: dict[str, Any], context: Any) -> dict[str, Any]:
    route_key = str(event.get("routeKey", ""))
    request_id = getattr(context, "aws_request_id", "")

    if route_key == "GET /health":
        return _response(
            200,
            {
                "status": "ok",
                "service": "nt118-english-learning-api",
                "llmModel": LLM_MODEL,
                "timestamp": _now_iso(),
            },
        )

    claims = _get_claims(event)
    sub = claims.get("sub", "").strip()
    if not sub:
        logger.warning("Unauthorized request route=%s request_id=%s", route_key, request_id)
        return _response(401, {"error": "Unauthorized"})

    logger.info("Handling route=%s sub=%s request_id=%s", route_key, sub, request_id)

    try:
        if route_key == "GET /me":
            return _handle_get_me(sub, claims)
        if route_key == "PUT /me":
            body = _parse_json_body(event)
            if body is None:
                return _response(400, {"error": "Invalid JSON body"})
            return _handle_put_me(sub, claims, body)
        if route_key == "POST /me/avatar/upload-url":
            body = _parse_json_body(event)
            if body is None:
                return _response(400, {"error": "Invalid JSON body"})
            return _handle_avatar_upload_url(sub, claims, body)
        if route_key == "GET /flashcards":
            return _handle_list_flashcards(sub)
        if route_key == "POST /flashcards":
            body = _parse_json_body(event)
            if body is None:
                return _response(400, {"error": "Invalid JSON body"})
            return _handle_create_flashcard(sub, body)
        if route_key == "POST /flashcards/enrich":
            body = _parse_json_body(event)
            if body is None:
                return _response(400, {"error": "Invalid JSON body"})
            return _handle_enrich_flashcard(body)
        if route_key == "DELETE /flashcards/{id}":
            path_params = event.get("pathParameters") or {}
            card_id = str(path_params.get("id", ""))
            return _handle_delete_flashcard(sub, card_id)
        if route_key == "POST /attempts":
            body = _parse_json_body(event)
            if body is None:
                return _response(400, {"error": "Invalid JSON body"})
            return _handle_create_attempt(sub, body)
        if route_key == "GET /attempts/summary":
            return _handle_attempts_summary(sub)
        if route_key == "POST /analytics/flashcard-sessions":
            body = _parse_json_body(event)
            if body is None:
                return _response(400, {"error": "Invalid JSON body"})
            return _handle_create_flashcard_session(sub, body)
        if route_key == "GET /analytics/flashcard-summary":
            return _handle_flashcard_analytics(sub)
        if route_key == "POST /writing/evaluate":
            body = _parse_json_body(event)
            if body is None:
                return _response(400, {"error": "Invalid JSON body"})
            return _handle_evaluate_writing(sub, body)
        if route_key == "GET /writing/history":
            return _handle_writing_history(sub)
        if route_key == "GET /streaks":
            return _handle_get_streaks(sub)
        if route_key == "PUT /streaks/reminder":
            body = _parse_json_body(event)
            if body is None:
                return _response(400, {"error": "Invalid JSON body"})
            return _handle_put_reminder(sub, body)

        return _response(404, {"error": f"Route not found: {route_key}"})
    except ClientError:
        logger.exception("AWS ClientError route=%s request_id=%s", route_key, request_id)
        return _response(500, {"error": "Database or storage error"})
    except Exception:
        logger.exception("Unhandled error route=%s request_id=%s", route_key, request_id)
        return _response(500, {"error": "Internal server error"})
