import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
SCRIPT = ROOT / "scripts" / "compare_index_composition.py"


def create_observation(observation_id, collected_at, snapshot_status, members, reported_count=None):
    """Create a minimal index observation for a CLI test."""
    composition = {
        "snapshotStatus": snapshot_status,
        "members": members,
    }
    if reported_count is not None:
        composition["reportedMemberCount"] = reported_count

    return {
        "schemaVersion": "1.0.0",
        "observationId": observation_id,
        "instrumentId": "index:test-index",
        "collectedAt": collected_at,
        "dataQuality": {
            "assessment": "VERIFIED",
            "checkedAt": collected_at,
            "coverage": [
                {
                    "path": "data.indexComposition",
                    "status": "COMPLETE" if snapshot_status == "COMPLETE" else "PARTIAL",
                    **({} if snapshot_status == "COMPLETE" else {"reason": "Test snapshot is incomplete"}),
                }
            ],
            "issues": [],
        },
        "data": {
            "indexComposition": composition,
        },
    }


def create_member(instrument_id, name, weight):
    """Create one index member for a comparison test."""
    return {
        "instrumentId": instrument_id,
        "name": name,
        "weightPercent": weight,
    }


class CompareIndexCompositionTest(unittest.TestCase):
    def run_comparison(self, old_observation, new_observation):
        """Run the comparison CLI against temporary JSON files."""
        with tempfile.TemporaryDirectory() as directory:
            old_path = Path(directory) / "old.json"
            new_path = Path(directory) / "new.json"
            old_path.write_text(json.dumps(old_observation), encoding="utf-8")
            new_path.write_text(json.dumps(new_observation), encoding="utf-8")
            return subprocess.run(
                [sys.executable, str(SCRIPT), str(old_path), str(new_path)],
                capture_output=True,
                text=True,
                check=False,
            )

    def test_report_detects_added_removed_and_reweighted_members(self):
        old_observation = create_observation(
            "old",
            "2026-10-27T18:00:00+01:00",
            "COMPLETE",
            [
                create_member("equity:A", "Company A", 60.0),
                create_member("equity:B", "Company B", 40.0),
            ],
            reported_count=2,
        )
        new_observation = create_observation(
            "new",
            "2026-10-28T18:00:00+01:00",
            "COMPLETE",
            [
                create_member("equity:B", "Company B", 45.0),
                create_member("equity:C", "Company C", 55.0),
            ],
            reported_count=2,
        )

        result = self.run_comparison(old_observation, new_observation)

        self.assertEqual(0, result.returncode, result.stderr)
        report = json.loads(result.stdout)
        self.assertEqual(["equity:C"], [member["instrumentId"] for member in report["addedMembers"]])
        self.assertEqual(["equity:A"], [member["instrumentId"] for member in report["removedMembers"]])
        self.assertEqual(1, len(report["weightChanges"]))
        self.assertEqual("equity:B", report["weightChanges"][0]["instrumentId"])
        self.assertEqual(5.0, report["weightChanges"][0]["changePercentagePoints"])
        self.assertEqual(1, report["unchangedMembershipCount"])

    def test_report_refuses_incomplete_snapshot(self):
        old_observation = create_observation(
            "old",
            "2026-10-27T18:00:00+01:00",
            "PARTIAL",
            [create_member("equity:A", "Company A", 100.0)],
        )
        new_observation = create_observation(
            "new",
            "2026-10-28T18:00:00+01:00",
            "COMPLETE",
            [create_member("equity:A", "Company A", 100.0)],
            reported_count=1,
        )

        result = self.run_comparison(old_observation, new_observation)

        self.assertEqual(2, result.returncode)
        self.assertIn("compare only COMPLETE snapshots", result.stderr)

    def test_report_refuses_different_index_instruments(self):
        old_observation = create_observation(
            "old",
            "2026-10-27T18:00:00+01:00",
            "COMPLETE",
            [create_member("equity:A", "Company A", 100.0)],
            reported_count=1,
        )
        new_observation = create_observation(
            "new",
            "2026-10-28T18:00:00+01:00",
            "COMPLETE",
            [create_member("equity:A", "Company A", 100.0)],
            reported_count=1,
        )
        new_observation["instrumentId"] = "index:other-index"

        result = self.run_comparison(old_observation, new_observation)

        self.assertEqual(2, result.returncode)
        self.assertIn("same index instrumentId", result.stderr)


if __name__ == "__main__":
    unittest.main()
