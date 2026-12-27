"""AWS Lambda HTTP API v2 handler for English Learning App (NT118).

Routes:
  - GET    /health                 (public)
  - GET    /me                     (JWT)
  - PUT    /me                     (JWT)
  - POST   /me/avatar/upload-url   (JWT)
  - GET    /flashcards             (JWT)
  - POST   /flashcards             (JWT)
  - DELETE /flashcards/{id}        (JWT)
  - POST   /attempts               (JWT)
  - GET    /attempts/summary       (JWT)
"""

from __future__ import annotations

import json
import logging
import os
import uuid
from datetime import datetime, timedelta, timezone
from decimal import Decimal
from typing import Any

import boto3
from boto3.dynamodb.conditions import Key
from botocore.exceptions import ClientError

logger = logging.getLogger()
logger.setLevel(logging.INFO)

TABLE_NAME = os.environ["TABLE_NAME"]
AVATARS_BUCKET = os.environ["AVATARS_BUCKET"]

dynamodb = boto3.resource("dynamodb")
table = dynamodb.Table(TABLE_NAME)
s3_client = boto3.client("s3")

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
    "Trắc Nghiệm",
    "Điền Từ",
    "Luyện Nghe",
    "Luyện Viết",
}

MAX_WEEKLY_SESSIONS = 7
PRESIGN_GET_EXPIRES_SECONDS = 900
PRESIGN_PUT_EXPIRES_SECONDS = 300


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


def _query_by_prefix(pk: str, sk_prefix: str) -> list[dict[str, Any]]:
    items: list[dict[str, Any]] = []
    kwargs: dict[str, Any] = {
        "KeyConditionExpression": Key("PK").eq(pk) & Key("SK").begins_with(sk_prefix),
    }
    while True:
        result = table.query(**kwargs)
        items.extend(result.get("Items", []))
        last_key = result.get("LastEvaluatedKey")
        if not last_key:
            break
        kwargs["ExclusiveStartKey"] = last_key
    return items


def _compute_stats(pk: str) -> tuple[dict[str, int], list[dict[str, Any]]]:
    cards = _query_by_prefix(pk, "CARD#")
    attempts = _query_by_prefix(pk, "ATTEMPT#")

    words_learned = len(cards)
    sessions_count = len(attempts)

    attempt_dates: set[str] = set()
    now = _now_utc()
    week_ago = now - timedelta(days=6)
    weekly_sessions = 0

    for item in attempts:
        created_at = str(item.get("createdAt", ""))
        if not created_at:
            continue
        try:
            dt = datetime.fromisoformat(created_at.replace("Z", "+00:00"))
        except ValueError:
            continue
        dt_utc = dt.astimezone(timezone.utc)
        attempt_dates.add(dt_utc.date().isoformat())
        if dt_utc.date() >= week_ago.date():
            weekly_sessions += 1

    day_streak = 0
    cursor_date = now.date()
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


def _build_presigned_get(key: str) -> str | None:
    if not key:
        return None
    try:
        return s3_client.generate_presigned_url(
            "get_object",
            Params={"Bucket": AVATARS_BUCKET, "Key": key},
            ExpiresIn=PRESIGN_GET_EXPIRES_SECONDS,
        )
    except ClientError:
        logger.exception("Failed to generate presigned GET URL")
        return None


def _ensure_profile(sub: str, claims: dict[str, str]) -> dict[str, Any]:
    pk = _user_pk(sub)
    resp = table.get_item(Key={"PK": pk, "SK": "PROFILE"})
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
    table.put_item(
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
            item = table.get_item(Key={"PK": pk, "SK": "PROFILE"}).get("Item", {})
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

    result = table.update_item(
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
    upload_url = s3_client.generate_presigned_url(
        "put_object",
        Params={
            "Bucket": AVATARS_BUCKET,
            "Key": avatar_key,
            "ContentType": content_type,
        },
        ExpiresIn=PRESIGN_PUT_EXPIRES_SECONDS,
    )

    table.update_item(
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
    items = _query_by_prefix(_user_pk(sub), "CARD#")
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
    table.put_item(Item=item)
    return _response(201, _format_card(item))


def _handle_delete_flashcard(sub: str, card_id: str) -> dict[str, Any]:
    card_id = card_id.strip()
    if not card_id or len(card_id) > 64 or "/" in card_id:
        return _response(400, {"error": "Invalid flashcard id"})
    try:
        table.delete_item(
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
    table.put_item(Item=item)
    stats, _ = _compute_stats(pk)
    return _response(201, {"attempt": _format_attempt(item), "stats": stats})


def _handle_attempts_summary(sub: str) -> dict[str, Any]:
    stats, attempts = _compute_stats(_user_pk(sub))
    attempts.sort(key=lambda x: str(x.get("createdAt", "")), reverse=True)
    recent = [_format_attempt(item) for item in attempts[:20]]
    return _response(200, {"stats": stats, "recent": recent})


def lambda_handler(event: dict[str, Any], context: Any) -> dict[str, Any]:
    route_key = str(event.get("routeKey", ""))
    request_id = getattr(context, "aws_request_id", "")

    if route_key == "GET /health":
        return _response(
            200,
            {
                "status": "ok",
                "service": "nt118-english-learning-api",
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

        return _response(404, {"error": f"Route not found: {route_key}"})
    except ClientError:
        logger.exception("AWS ClientError route=%s request_id=%s", route_key, request_id)
        return _response(500, {"error": "Database or storage error"})
    except Exception:
        logger.exception("Unhandled error route=%s request_id=%s", route_key, request_id)
        return _response(500, {"error": "Internal server error"})
