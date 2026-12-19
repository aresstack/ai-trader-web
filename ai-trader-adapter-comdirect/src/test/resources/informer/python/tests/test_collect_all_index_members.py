"""Regression tests for catalog-driven constituent collection."""

import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from scripts.collect_all_index_members import (
    DOM_MEMBERS_EXPRESSION,
    extract_members,
    collect_one,
    fetch_members,
    validated_next_page,
    verify_observed_page,
    index_isin,
    public_document,
    select_targets,
    snapshot_status,
    write_capture,
)


class CollectAllIndexMembersTest(unittest.TestCase):
    def make_index(self, isin, name="Index", count=3):
        return {
            "name": name,
            "url": "https://www.comdirect.de/inf/indizes/werte/" + isin,
            "constituentCount": count,
        }

    def make_member(self, number, notation_index_id="20735"):
        isin = "DE%010d" % number
        return {
            "cells": ["", "Example Company %d" % number, "42,00"],
            "links": [{
                "text": "Example Company %d" % number,
                "href": "https://www.comdirect.de/inf/aktien/" + isin,
                "plugin": "{seoLink:{raw:{'ID_NOTATION':['%d'],'ID_NOTATION_INDEX':['%s'],'INDEX_FILTER':['true']}}}" %
                          (24000 + number, notation_index_id),
            }],
        }

    def test_extracts_other_index_members_without_rewriting_provider_urls(self):
        data = [{"rows": [self.make_member(1), self.make_member(2)]},
                {"rows": [self.make_member(3)]}]
        members = extract_members(data)
        self.assertEqual(3, len(members))
        self.assertEqual("DE0000000001", members[0]["isin"])
        self.assertEqual("24001", members[0]["notationId"])
        self.assertEqual("20735", members[0]["notationIndexId"])
        self.assertEqual("https://www.comdirect.de/inf/aktien/DE0000000001", members[0]["sourceUrl"])

    def test_rejects_duplicate_equities_across_read_chunks(self):
        with self.assertRaisesRegex(ValueError, "Duplicate equity ISIN"):
            extract_members([{"rows": [self.make_member(1)]}, {"rows": [self.make_member(1)]}])

    def test_complete_only_when_count_matches(self):
        rows = [{"isin": "DE0000000001"}]
        self.assertEqual("COMPLETE", snapshot_status(rows, 1))
        self.assertEqual("PARTIAL", snapshot_status(rows, 2))
        self.assertEqual("PARTIAL", snapshot_status(rows, None))
        self.assertEqual("UNAVAILABLE", snapshot_status([], 5))

    def test_resolves_identity_only_from_catalog_index_url(self):
        self.assertEqual("DE0008469008", index_isin(self.make_index("DE0008469008")))
        with self.assertRaisesRegex(ValueError, "unexpected host"):
            index_isin({"url": "https://example.org/inf/indizes/werte/DE0008469008"})
        with self.assertRaisesRegex(ValueError, "not a Comdirect index detail"):
            index_isin({"url": "https://www.comdirect.de/inf/aktien/DE0008469008"})

    def test_selects_missing_indexes_before_old_snapshots(self):
        indexes = [self.make_index("DE0000000001"),
                   self.make_index("DE0000000002"),
                   self.make_index("DE0000000003")]
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            public = root / "docs/assets/index-memberships"
            public.mkdir(parents=True)
            (public / "DE0000000001.json").write_text('{"collectedAt":"2026-10-20T00:00:00Z"}', encoding="utf-8")
            (public / "DE0000000002.json").write_text('{"collectedAt":"2026-10-15T00:00:00Z"}', encoding="utf-8")
            actual = select_targets(root, indexes, 2)
            self.assertEqual(["DE0000000003", "DE0000000002"], [index_isin(item) for item in actual])

    def test_publishes_partial_status_without_claiming_full_membership(self):
        index = self.make_index("DE0000000001", count=3)
        result = public_document(index, "2026-10-28T16:00:00Z",
                                 [{"isin": "DE0000000009"}], "PARTIAL")
        self.assertEqual(3, result["expectedCount"])
        self.assertEqual(1, result["memberCount"])
        self.assertEqual("PARTIAL", result["quality"])

    def test_archived_capture_is_source_schema_shaped(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            index = self.make_index("DE0000000001", count=1)
            document = public_document(index, "2026-10-28T16:00:00Z",
                                       [{"isin": "DE0000000009"}], "COMPLETE")
            path = write_capture(root, index, document, {"renderedRowCount": 1}, "v0.1.0")
            actual = json.loads(path.read_text(encoding="utf-8"))
            self.assertEqual("Comdirect", actual["source"]["provider"])
            self.assertEqual(document["members"], actual["payload"]["members"])
            self.assertTrue(path.is_relative_to(root))

    def test_prioritizes_dax_mdax_sdax_and_tecdax_before_other_missing_indices(self):
        indexes = [
            self.make_index("AT0000999982", name="ATX"),
            self.make_index("DE0009653386", name="SDAX"),
            self.make_index("DE0008467416", name="MDAX"),
            self.make_index("DE0008469008", name="DAX"),
            self.make_index("DE0007203275", name="TecDAX"),
        ]
        with tempfile.TemporaryDirectory() as temp:
            actual = select_targets(Path(temp), indexes, 4)
        self.assertEqual(
            ["DE0008469008", "DE0008467416", "DE0009653386", "DE0007203275"],
            [index_isin(item) for item in actual],
        )

    def test_rotates_oldest_existing_snapshot_before_fresher_priority_indices(self):
        indexes = [
            self.make_index("DE0008469008", name="DAX"),
            self.make_index("AT0000999982", name="ATX"),
            self.make_index("DE0008467416", name="MDAX"),
        ]
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            public = root / "docs/assets/index-memberships"
            public.mkdir(parents=True)
            for isin, timestamp in [
                ("DE0008469008", "2026-10-28T12:00:00Z"),
                ("AT0000999982", "2026-10-27T10:00:00Z"),
                ("DE0008467416", "2026-10-28T11:00:00Z"),
            ]:
                (public / (isin + ".json")).write_text(
                    json.dumps({"collectedAt": timestamp}), encoding="utf-8"
                )
            order = select_targets(root, indexes, 3)
        self.assertEqual(
            ["AT0000999982", "DE0008467416", "DE0008469008"],
            [index_isin(item) for item in order],
        )

    def test_preserves_partial_members_after_later_empty_attempt(self):
        index = self.make_index("AT0000600473", name="ROTX", count=14)
        partial = [
            {"isin": "DE0000000001", "name": "Example", "sourceUrl": "https://www.comdirect.de/inf/aktien/DE0000000001"}
        ]
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            with patch("scripts.collect_all_index_members.fetch_members", return_value=(partial, {})):
                self.assertEqual("PARTIAL", collect_one(object(), root, index, "v0.1.0")["status"])
            with patch("scripts.collect_all_index_members.fetch_members", return_value=([], {})):
                self.assertEqual("UNAVAILABLE", collect_one(object(), root, index, "v0.1.0")["status"])
            saved = json.loads(
                (root / "docs/assets/index-memberships/AT0000600473.json").read_text(encoding="utf-8")
            )
            self.assertEqual("PARTIAL", saved["membershipStatus"])
            self.assertEqual(1, saved["memberCount"])

    def test_does_not_overwrite_a_complete_snapshot_after_transient_failure(self):
        index = self.make_index("DE0008469008", name="DAX", count=1)
        member = {"isin": "DE0000000001", "name": "Test", "notationId": "123",
                  "sourceUrl": "https://www.comdirect.de/inf/aktien/DE0000000001"}
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            with patch("scripts.collect_all_index_members.fetch_members", return_value=([member], {"pagesRead": 1})):
                self.assertEqual("COMPLETE", collect_one(object(), root, index, "v0.1.0")["status"])
            with patch("scripts.collect_all_index_members.fetch_members", side_effect=RuntimeError("temporary blocker")):
                self.assertEqual("ERROR", collect_one(object(), root, index, "v0.1.0")["status"])
            path = root / "docs/assets/index-memberships/DE0008469008.json"
            saved = json.loads(path.read_text(encoding="utf-8"))
            self.assertEqual("COMPLETE", saved["membershipStatus"])
            self.assertEqual(1, saved["memberCount"])
            captures = sorted((root / "data/source-captures/Comdirect/index-memberships/DE0008469008").rglob("*.json"))
            self.assertGreaterEqual(len(captures), 1)

    def test_accepts_cif_check_redirect_only_with_observed_equity_rows(self):
        expected = "https://www.comdirect.de/inf/indizes/werte/dax-index-DE0008469008"
        verification_url = expected + "?CIF_Check=true"
        verify_observed_page(expected, expected, 0)
        verify_observed_page(expected, verification_url, 40)
        with self.assertRaisesRegex(RuntimeError, "changed unexpectedly"):
            verify_observed_page(expected, verification_url, 0)
        with self.assertRaisesRegex(RuntimeError, "changed unexpectedly"):
            verify_observed_page(expected, expected + "?CIF_Check=false", 40)
        with self.assertRaisesRegex(RuntimeError, "changed unexpectedly"):
            verify_observed_page(expected, expected.replace("DE0008469008", "DE0008467416"), 40)
        with self.assertRaisesRegex(RuntimeError, "different host"):
            verify_observed_page(expected, "https://example.com/inf/indizes/werte/dax-index-DE0008469008", 40)

    def test_uses_only_source_observed_pagination_urls(self):
        index = self.make_index("US6488151084", count=499)
        raw = "/inf/indizes/detail/werte/standard.html?OFFSET=1&ISIN=US6488151084&SORT=SHORT_NAME_INSTRUMENT&SORTDIR=ASCENDING"
        self.assertEqual("https://www.comdirect.de" + raw, validated_next_page(index, raw))
        with self.assertRaisesRegex(ValueError, "another index"):
            validated_next_page(index, raw.replace("US6488151084", "DE0008469008"))
        with self.assertRaisesRegex(ValueError, "unexpected path"):
            validated_next_page(index, "/inf/aktien/US6488151084?OFFSET=1&ISIN=US6488151084")
        with self.assertRaisesRegex(ValueError, "does not belong"):
            validated_next_page(index, "https://example.org/inf/indizes/detail/werte/standard.html?ISIN=US6488151084&OFFSET=1")

    def test_collects_distinct_members_across_all_source_pagination_pages(self):
        index = self.make_index("US6488151084", count=3)
        first_member = {"isin": "DE0000000001", "sourceUrl": "https://www.comdirect.de/inf/aktien/DE0000000001", "notationId": "1"}
        second_member = {"isin": "DE0000000002", "sourceUrl": "https://www.comdirect.de/inf/aktien/DE0000000002", "notationId": "2"}
        third_member = {"isin": "DE0000000003", "sourceUrl": "https://www.comdirect.de/inf/aktien/DE0000000003", "notationId": "3"}
        first_page = {
            "pageUrl": index["url"],
            "pageTitle": "S&P",
            "renderedRowCount": 2,
            "chunksRead": 1,
            "nextPage": "/inf/indizes/detail/werte/standard.html?OFFSET=1&ISIN=US6488151084",
        }
        second_page = {
            "pageUrl": "https://www.comdirect.de/inf/indizes/detail/werte/standard.html?OFFSET=1&ISIN=US6488151084",
            "pageTitle": "S&P",
            "renderedRowCount": 2,
            "chunksRead": 1,
            "nextPage": None,
        }
        with patch("scripts.collect_all_index_members.navigate_with_install_retry") as navigate:
            with patch("scripts.collect_all_index_members.read_rendered_page", side_effect=[
                ([first_member, second_member], first_page),
                ([second_member, third_member], second_page),
            ]):
                members, info = fetch_members(object(), index)
        self.assertEqual(3, len(members))
        self.assertEqual(2, info["pagesRead"])
        self.assertEqual("https://www.comdirect.de/inf/indizes/detail/werte/standard.html?OFFSET=1&ISIN=US6488151084",
                         navigate.call_args_list[1].args[1])

    def test_dom_extraction_is_bounded_and_uses_source_links(self):
        self.assertIn("__OFFSET__", DOM_MEMBERS_EXPRESSION)
        self.assertIn("__LIMIT__", DOM_MEMBERS_EXPRESSION)
        self.assertIn("data-plugin", DOM_MEMBERS_EXPRESSION)
        self.assertIn("inf", DOM_MEMBERS_EXPRESSION)


if __name__ == "__main__":
    unittest.main()
