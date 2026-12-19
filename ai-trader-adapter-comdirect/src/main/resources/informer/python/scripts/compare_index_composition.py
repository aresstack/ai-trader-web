#!/usr/bin/env python3
"""Compare two complete index-composition observation snapshots."""

from __future__ import annotations

import argparse
import json
import sys
from decimal import Decimal, InvalidOperation
from pathlib import Path
from typing import Any


def load_observation(path: Path) -> dict[str, Any]:
    """Load one observation JSON file."""
    with path.open("r", encoding="utf-8") as file:
        document = json.load(file)
    if not isinstance(document, dict):
        raise ValueError(f"{path}: observation root must be a JSON object")
    return document


def require_complete_composition(observation: dict[str, Any], path: Path) -> dict[str, Any]:
    """Require a complete and internally consistent index snapshot."""
    composition = observation.get("data", {}).get("indexComposition")
    if not isinstance(composition, dict):
        raise ValueError(f"{path}: data.indexComposition is missing")
    if composition.get("snapshotStatus") != "COMPLETE":
        status = composition.get("snapshotStatus", "UNKNOWN")
        raise ValueError(
            f"{path}: snapshotStatus is {status!r}; compare only COMPLETE snapshots"
        )

    members = composition.get("members", [])
    reported_count = composition.get("reportedMemberCount")
    if reported_count is not None and reported_count != len(members):
        raise ValueError(
            f"{path}: reportedMemberCount is {reported_count}, but "
            f"{len(members)} member(s) are stored"
        )

    coverage = observation.get("dataQuality", {}).get("coverage", [])
    for item in coverage:
        if item.get("path") == "data.indexComposition" and item.get("status") != "COMPLETE":
            raise ValueError(
                f"{path}: dataQuality.coverage marks indexComposition as "
                f"{item.get('status')!r}"
            )

    for issue in observation.get("dataQuality", {}).get("issues", []):
        issue_path = issue.get("path", "")
        if (
            issue.get("severity") == "ERROR"
            and (issue_path == "data.indexComposition" or issue_path.startswith("data.indexComposition."))
        ):
            raise ValueError(
                f"{path}: blocking data-quality issue: {issue.get('message', issue.get('code'))}"
            )

    member_map: dict[str, dict[str, Any]] = {}
    for member in members:
        instrument_id = member.get("instrumentId")
        if not instrument_id:
            raise ValueError(f"{path}: index member is missing instrumentId")
        if instrument_id in member_map:
            raise ValueError(f"{path}: duplicate member instrumentId {instrument_id!r}")
        member_map[instrument_id] = member
    return {"composition": composition, "members": member_map}


def decimal_or_none(value: Any) -> Decimal | None:
    """Convert a numeric weight to Decimal without binary float comparison noise."""
    if value is None:
        return None
    try:
        return Decimal(str(value))
    except (InvalidOperation, ValueError):
        return None


def member_summary(instrument_id: str, member: dict[str, Any]) -> dict[str, Any]:
    """Create a compact member summary for the comparison report."""
    result = {"instrumentId": instrument_id}
    if member.get("name") is not None:
        result["name"] = member["name"]
    if member.get("weightPercent") is not None:
        result["weightPercent"] = member["weightPercent"]
    return result


def compare_snapshots(old: dict[str, Any], new: dict[str, Any]) -> dict[str, Any]:
    """Build an additions, removals, and weight-change report."""
    old_id = old.get("instrumentId")
    new_id = new.get("instrumentId")
    if not old_id or old_id != new_id:
        raise ValueError("Both observations must refer to the same index instrumentId")

    old_members = old["_validatedComposition"]["members"]
    new_members = new["_validatedComposition"]["members"]
    old_ids = set(old_members)
    new_ids = set(new_members)
    shared_ids = old_ids & new_ids

    added = [
        member_summary(instrument_id, new_members[instrument_id])
        for instrument_id in sorted(new_ids - old_ids)
    ]
    removed = [
        member_summary(instrument_id, old_members[instrument_id])
        for instrument_id in sorted(old_ids - new_ids)
    ]

    weight_changes = []
    for instrument_id in sorted(shared_ids):
        old_weight = decimal_or_none(old_members[instrument_id].get("weightPercent"))
        new_weight = decimal_or_none(new_members[instrument_id].get("weightPercent"))
        if old_weight is None or new_weight is None or old_weight == new_weight:
            continue
        weight_changes.append({
            "instrumentId": instrument_id,
            "name": new_members[instrument_id].get("name", old_members[instrument_id].get("name")),
            "fromWeightPercent": float(old_weight),
            "toWeightPercent": float(new_weight),
            "changePercentagePoints": float(new_weight - old_weight)
        })

    old_composition = old["_validatedComposition"]["composition"]
    new_composition = new["_validatedComposition"]["composition"]
    return {
        "schemaVersion": "1.0.0",
        "comparisonType": "INDEX_COMPOSITION",
        "instrumentId": old_id,
        "fromObservationId": old.get("observationId"),
        "toObservationId": new.get("observationId"),
        "fromCollectedAt": old.get("collectedAt"),
        "toCollectedAt": new.get("collectedAt"),
        "fromAsOf": old_composition.get("asOf"),
        "toAsOf": new_composition.get("asOf"),
        "addedMembers": added,
        "removedMembers": removed,
        "weightChanges": weight_changes,
        "unchangedMembershipCount": len(shared_ids)
    }


def main() -> int:
    """Compare two snapshots and write a JSON report to standard output."""
    parser = argparse.ArgumentParser(
        description="Compare two COMPLETE index-composition observation snapshots."
    )
    parser.add_argument("old_snapshot", type=Path, help="Path to the older observation JSON")
    parser.add_argument("new_snapshot", type=Path, help="Path to the newer observation JSON")
    args = parser.parse_args()

    try:
        old = load_observation(args.old_snapshot)
        new = load_observation(args.new_snapshot)
        old["_validatedComposition"] = require_complete_composition(old, args.old_snapshot)
        new["_validatedComposition"] = require_complete_composition(new, args.new_snapshot)
        report = compare_snapshots(old, new)
    except (OSError, json.JSONDecodeError, ValueError) as error:
        print(f"Index comparison failed: {error}", file=sys.stderr)
        return 2

    print(json.dumps(report, indent=2, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
