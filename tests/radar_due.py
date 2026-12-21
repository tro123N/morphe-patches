"""Scheduled workflow checks with a simulated GitHub response and no live requests."""
import json
import subprocess
import sys
import unittest
from datetime import datetime, timezone
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools/messradar"))
from due import due


def response(stamp):
    ref = {"target": {"committedDate": stamp}} if stamp is not None else None
    return {"data": {"repository": {"ref": ref}}}


class PublicationTest(unittest.TestCase):
    def scheduled(self, answer, minute=12):
        now = datetime(2026, 12, 21, 0, minute, tzinfo=timezone.utc)
        with patch("subprocess.check_output", return_value=json.dumps(answer)):
            return due("schedule", "example/patches", now)

    def test_schedule(self):
        self.assertTrue(self.scheduled(response(None)))
        self.assertTrue(self.scheduled(response("2026-12-20T23:27:00Z")))
        self.assertFalse(self.scheduled(response("2026-12-20T23:27:01Z")))
        self.assertFalse(self.scheduled(response("2026-12-21T00:02:00Z"), 57))
        self.assertTrue(self.scheduled(response("2026-12-20T19:00:00Z")))

    def test_invalid_is_not_bootstrap(self):
        for answer in ({"data": {}}, {"data": {"repository": None}},
                       {"errors": ["API error"], **response(None)},
                       response("invalid date"), response("2026-12-21T00:13:00Z")):
            with self.subTest(answer=answer), self.assertRaises((KeyError, TypeError, ValueError)):
                self.scheduled(answer)
        with patch("subprocess.check_output", side_effect=subprocess.CalledProcessError(1, "gh")):
            with self.assertRaises(subprocess.CalledProcessError):
                due("schedule", "example/patches", datetime.now(timezone.utc))

    def test_explicit_run(self):
        with patch("subprocess.check_output") as gh:
            for event in ("push", "workflow_dispatch"):
                self.assertTrue(due(event, "example/patches", datetime.now(timezone.utc)))
            gh.assert_not_called()


if __name__ == "__main__":
    unittest.main()
