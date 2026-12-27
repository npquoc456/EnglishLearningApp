import sys
import types
import unittest
from datetime import date

# Provide minimal boto3/botocore stubs when running unit tests locally without boto3 installed.
if "boto3" not in sys.modules:
    boto3_stub = types.ModuleType("boto3")
    boto3_stub.resource = lambda *args, **kwargs: None
    boto3_stub.client = lambda *args, **kwargs: None
    cond_mod = types.ModuleType("boto3.dynamodb.conditions")

    class _Key:
        def __init__(self, name):
            self.name = name

        def eq(self, val):
            return self

        def begins_with(self, val):
            return self

        def __and__(self, other):
            return self

    cond_mod.Key = _Key
    dyn_mod = types.ModuleType("boto3.dynamodb")
    sys.modules["boto3"] = boto3_stub
    sys.modules["boto3.dynamodb"] = dyn_mod
    sys.modules["boto3.dynamodb.conditions"] = cond_mod

if "botocore.exceptions" not in sys.modules:
    bc_mod = types.ModuleType("botocore")
    bc_exc = types.ModuleType("botocore.exceptions")

    class _ClientError(Exception):
        pass

    bc_exc.ClientError = _ClientError
    sys.modules["botocore"] = bc_mod
    sys.modules["botocore.exceptions"] = bc_exc

import backend.handler as handler


class BackendHelpersTest(unittest.TestCase):
    def test_aggregate_flashcard_sessions_ranks_missed_and_slowest(self):
        sessions = [
            {
                "items": [
                    {"word": "Resilience", "meaning": "Sự kiên cường", "isCorrect": False, "responseTimeMs": 4200},
                    {"word": "Ponder", "meaning": "Suy ngẫm", "isCorrect": True, "responseTimeMs": 6500},
                    {"word": "Diligent", "meaning": "Chăm chỉ", "isCorrect": True, "responseTimeMs": 1200},
                ]
            },
            {
                "items": [
                    {"word": "resilience", "meaning": "Sự kiên cường", "isCorrect": False, "responseTimeMs": 3800},
                    {"word": "Ponder", "meaning": "Suy ngẫm", "isCorrect": False, "responseTimeMs": 5500},
                ]
            },
        ]
        summary = handler.aggregate_flashcard_sessions(sessions)
        self.assertEqual(summary["totalSessions"], 2)
        self.assertEqual(summary["totalReviews"], 5)
        self.assertEqual(summary["overallAccuracy"], 40.0)
        self.assertEqual(summary["mostMissedWords"][0]["word"], "Resilience")
        self.assertEqual(summary["mostMissedWords"][0]["wrongCount"], 2)
        self.assertEqual(summary["slowestWords"][0]["word"], "Ponder")
        self.assertEqual(summary["slowestWords"][0]["avgResponseMs"], 6000)

    def test_compute_streak_summary_handles_current_and_longest(self):
        items = [
            {"SK": "DAY#2026-12-10", "activitiesCount": 1},
            {"SK": "DAY#2026-12-11", "activitiesCount": 2},
            {"SK": "DAY#2026-12-12", "activitiesCount": 1},
            {"SK": "DAY#2026-12-13", "activitiesCount": 1},
            {"SK": "DAY#2026-12-24", "activitiesCount": 1},
            {"SK": "DAY#2026-12-25", "activitiesCount": 3},
        ]
        summary = handler.compute_streak_summary(items, today=date(2026, 12, 26))
        self.assertFalse(summary["learnedToday"])
        self.assertEqual(summary["currentStreak"], 2)
        self.assertEqual(summary["longestStreak"], 4)
        self.assertEqual(len(summary["last7Days"]), 7)
        self.assertEqual(summary["last7Days"][-1]["date"], "2026-12-26")
        self.assertFalse(summary["last7Days"][-1]["active"])
        self.assertTrue(summary["last7Days"][-2]["active"])

    def test_parse_llm_evaluation_json_handles_markdown_fences_and_clamps_score(self):
        raw = """```json
        {
          "score": 120,
          "correctedText": "He went to school yesterday.",
          "grammarErrors": [{"original": "go", "correction": "went", "explanationVi": "Dùng thì quá khứ đơn với yesterday."}],
          "spellingErrors": [{"original": "yestrday", "correction": "yesterday", "explanationVi": "Thiếu chữ e trong từ."}],
          "overallFeedbackVi": "Cần chú ý thì quá khứ đơn."
        }
        ```"""
        parsed = handler.parse_llm_evaluation_json(raw)
        self.assertEqual(parsed["score"], 100)
        self.assertEqual(parsed["correctedText"], "He went to school yesterday.")
        self.assertEqual(len(parsed["grammarDetails"]), 1)
        self.assertEqual(parsed["grammarDetails"][0]["original"], "go")
        self.assertEqual(parsed["grammarDetails"][0]["correction"], "went")
        self.assertEqual(parsed["grammarDetails"][0]["explanationVi"], "Dùng thì quá khứ đơn với yesterday.")
        self.assertEqual(len(parsed["spellingDetails"]), 1)
        self.assertEqual(parsed["spellingDetails"][0]["original"], "yestrday")
        self.assertEqual(parsed["spellingDetails"][0]["correction"], "yesterday")
        self.assertIn("yestrday", parsed["spellingErrors"][0])
        self.assertIn("yesterday", parsed["spellingErrors"][0])

    def test_parse_flashcard_enrich_json(self):
        raw = '```json\n{"type": "Noun", "meaning": "Sự kiên trì", "example": "Perseverance leads to success."}\n```'
        res = handler.parse_flashcard_enrich_json(raw, "Perseverance")
        self.assertEqual(res["word"], "Perseverance")
        self.assertEqual(res["type"], "Noun")
        self.assertEqual(res["meaning"], "Sự kiên trì")
        self.assertEqual(res["example"], "Perseverance leads to success.")


if __name__ == "__main__":
    unittest.main()
