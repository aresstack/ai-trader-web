"""Unit tests for the Comdirect DAX collector."""

from __future__ import annotations

import json
import tempfile
import unittest
from unittest.mock import patch
from datetime import datetime, timezone
from pathlib import Path
from urllib.parse import urlencode

from scripts.collect_dax import (
    EXPECTED_DAX_MEMBERS,
    build_archive_documents,
    extract_members,
    merge_provider_identifier,
    navigate_with_install_retry,
    parse_isin_from_url,
    parse_link_parameter,
    parse_plugin_parameter,
    parse_query_parameter,
)


class CollectDaxTest(unittest.TestCase):
    """Verify strict member extraction and stable provider identifier handling."""

    def make_payload(self, count: int = EXPECTED_DAX_MEMBERS) -> dict:
        rows = []
        for number in range(1, count + 1):
            isin = f"DE{number:010d}"
            url = "https://www.comdirect.de/inf/aktien/" + isin + "?" + urlencode({
                "ID_NOTATION_INDEX": "20735",
                "ID_NOTATION": str(244600 + number),
                "INDEX_FILTER": "true",
            })
            rows.append({
                "header": False,
                "cells": [f"Example Company {number}", "100,00 EUR"],
                "links": [{"text": f"Example Company {number}", "href": url}],
            })
        return {
            "url": "https://www.comdirect.de/inf/indizes/werte/dax-index-DE0008469008",
            "title": "DAX Werte",
            "tables": [{"index": 0, "caption": "DAX", "headers": ["Name", "Price"], "rows": rows}],
        }

    def test_extracts_all_forty_members_and_provider_ids(self) -> None:
        table, members = extract_members(self.make_payload())
        self.assertEqual(0, table["index"])
        self.assertEqual(EXPECTED_DAX_MEMBERS, len(members))
        self.assertEqual("DE0000000001", members[0]["isin"])
        self.assertEqual("244601", members[0]["notationId"])
        self.assertEqual("20735", members[0]["notationIndexId"])
        self.assertIn("INDEX_FILTER=true", members[0]["url"])

    def test_rejects_incomplete_constituent_table(self) -> None:
        with self.assertRaisesRegex(RuntimeError, "Expected 40 DAX constituents"):
            extract_members(self.make_payload(39))

    def test_rejects_duplicate_isin_rows(self) -> None:
        payload = self.make_payload()
        payload["tables"][0]["rows"].append(payload["tables"][0]["rows"][0])
        with self.assertRaisesRegex(RuntimeError, "Duplicate ISIN rows"):
            extract_members(payload)

    def test_extracts_isin_only_from_equity_url_path(self) -> None:
        self.assertEqual("DE000A1EWWW0", parse_isin_from_url(
            "https://www.comdirect.de/inf/aktien/DE000A1EWWW0?ID_NOTATION=244603"
        ))
        self.assertIsNone(parse_isin_from_url("https://www.comdirect.de/inf/indizes/dax"))
        self.assertEqual("DE000A1EWWW0", parse_isin_from_url(
            "https://www.comdirect.de/inf/aktien/detail/kennzahlen.html?isin=DE000A1EWWW0"
        ))

    def test_index_isin_must_not_be_misclassified_as_equity(self) -> None:
        self.assertIsNone(parse_isin_from_url(
            "https://www.comdirect.de/inf/indizes/DE0008469008"
        ))
        self.assertIsNone(parse_isin_from_url(
            "https://www.comdirect.de/inf/indizes/werte/dax-index-DE0008469008"
        ))

    def test_recognizes_comdirect_equity_seo_path(self) -> None:
        self.assertEqual("DE000BASF111", parse_isin_from_url(
            "https://www.comdirect.de/inf/aktien/basf-aktie-DE000BASF111"
        ))

    def test_ignores_non_equity_table_with_index_identifiers(self) -> None:
        payload = self.make_payload()
        payload["tables"].insert(0, {
            "index": -1, "caption": "Index navigation", "headers": [], "rows": [{
                "header": False, "cells": ["DAX", "DE0008469008"], "links": [
                    {"text": "DAX", "href": "https://www.comdirect.de/inf/indizes/DE0008469008",
                     "plugin": "{seoLink:{raw:{'ID_NOTATION':['20735']}}}"},
                    {"text": "MDAX", "href": "https://www.comdirect.de/inf/indizes/DE0008467416",
                     "plugin": "{seoLink:{raw:{'ID_NOTATION':['323547']}}}"},
                ]
            }]
        })

        selected_table, members = extract_members(payload)

        self.assertEqual(0, selected_table["index"])
        self.assertEqual(EXPECTED_DAX_MEMBERS, len(members))
        self.assertEqual("DE0000000001", members[0]["isin"])

    def test_reads_query_parameter_without_rebuilding_url(self) -> None:
        url = "https://www.comdirect.de/inf/aktien/DE000A1EWWW0?ID_NOTATION_INDEX=20735&ID_NOTATION=244603&INDEX_FILTER=true"
        self.assertEqual("244603", parse_query_parameter(url, "ID_NOTATION"))
        self.assertEqual("20735", parse_query_parameter(url, "ID_NOTATION_INDEX"))

    def test_reads_parameters_from_comdirect_plugin_with_plain_href(self) -> None:
        link = {
            "text": "Airbus",
            "href": "https://www.comdirect.de/inf/aktien/NL0000235190",
            "rawHref": "/inf/aktien/NL0000235190",
            "plugin": "{seoLink:{raw:{'ID_NOTATION':['244603'],'ID_NOTATION_INDEX':['20735'],'INDEX_FILTER':['true']}}}",
        }
        self.assertEqual("244603", parse_plugin_parameter(link["plugin"], "ID_NOTATION"))
        self.assertEqual("20735", parse_link_parameter(link, "ID_NOTATION_INDEX"))
        self.assertEqual("true", parse_link_parameter(link, "INDEX_FILTER"))
        self.assertIsNone(parse_query_parameter(link["href"], "ID_NOTATION"))

    def test_extracts_forty_plugin_only_links_without_rewriting_urls(self) -> None:
        payload = self.make_payload()
        for row in payload["tables"][0]["rows"]:
            link = row["links"][0]
            index_id = parse_query_parameter(link["href"], "ID_NOTATION_INDEX")
            notation_id = parse_query_parameter(link["href"], "ID_NOTATION")
            link["href"] = link["href"].split("?")[0]
            link["rawHref"] = link["href"].replace("https://www.comdirect.de", "")
            link["plugin"] = (
                "{seoLink:{raw:{'ID_NOTATION':['" + notation_id + "'],"
                "'ID_NOTATION_INDEX':['" + index_id + "'],'INDEX_FILTER':['true']}}}"
            )

        table, members = extract_members(payload)
        self.assertEqual(EXPECTED_DAX_MEMBERS, len(members))
        self.assertEqual("244601", members[0]["notationId"])
        self.assertEqual("20735", members[0]["notationIndexId"])
        self.assertEqual("true", members[0]["indexFilter"])
        self.assertEqual(
            "https://www.comdirect.de/inf/aktien/DE0000000001", members[0]["url"]
        )
        self.assertEqual(
            payload["tables"][0]["rows"][0]["links"][0]["plugin"],
            members[0]["sourceLinkPlugin"],
        )

    def test_rejects_conflicting_href_and_plugin_identifiers(self) -> None:
        payload = self.make_payload()
        payload["tables"][0]["rows"][0]["links"][0]["plugin"] = (
            "{seoLink:{raw:{'ID_NOTATION':['999999'],'ID_NOTATION_INDEX':['20735'],'INDEX_FILTER':['true']}}}"
        )
        with self.assertRaisesRegex(RuntimeError, "Conflicting ID_NOTATION"):
            extract_members(payload)

    def test_rejects_missing_index_filter_in_plugin_metadata(self) -> None:
        payload = self.make_payload()
        link = payload["tables"][0]["rows"][0]["links"][0]
        link["href"] = link["href"].split("?")[0]
        link["plugin"] = "{seoLink:{raw:{'ID_NOTATION':['244601'],'ID_NOTATION_INDEX':['20735']}}}"
        with self.assertRaisesRegex(RuntimeError, "INDEX_FILTER=true is missing"):
            extract_members(payload)

    def test_provider_ids_are_stored_on_the_matching_instrument(self) -> None:
        payload = self.make_payload()
        table, members = extract_members(payload)
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            index_path = root / "data/instruments/indices/dax/instrument.json"
            index_path.parent.mkdir(parents=True)
            index_path.write_text(json.dumps({
                "schemaVersion": "1.0.0",
                "instrumentId": "index:dax",
                "instrumentType": "INDEX",
                "identifiers": {"isin": "DE0008469008"},
                "registeredAt": "2026-10-27T21:51:44Z",
            }), encoding="utf-8")
            build_archive_documents(
                root, payload, table, members, datetime(2026, 10, 28, tzinfo=timezone.utc), "v0.1.0"
            )
            index_document = json.loads(index_path.read_text(encoding="utf-8"))
            index_ids = index_document["identifiers"]["providerIds"]
            self.assertEqual("20735", next(item["id"] for item in index_ids if item["provider"] == "comdirect.ID_NOTATION_INDEX"))
            equity_path = root / "data/instruments/equities/DE0000000001/instrument.json"
            equity_document = json.loads(equity_path.read_text(encoding="utf-8"))
            equity_ids = equity_document["identifiers"]["providerIds"]
            self.assertEqual(["comdirect.ID_NOTATION"], [item["provider"] for item in equity_ids])

    def test_navigation_retries_while_camoufox_is_installing(self) -> None:
        class FakeClient:
            def __init__(self) -> None:
                self.attempts = 0

            def call_tool(self, name: str, arguments: dict) -> dict:
                self.attempts += 1
                if self.attempts < 3:
                    raise RuntimeError("Argos is downloading its Camoufox browser; retry the tool in a minute.")
                return {"navigated": True, "url": arguments["url"]}

        client = FakeClient()
        with patch("scripts.collect_dax.time.sleep") as sleep:
            result = navigate_with_install_retry(
                client, "https://example.com", max_attempts=3, retry_delay_seconds=0
            )

        self.assertEqual(3, client.attempts)
        self.assertEqual(2, sleep.call_count)
        self.assertTrue(result["navigated"])

    def test_navigation_does_not_retry_unrelated_errors(self) -> None:
        class FakeClient:
            def call_tool(self, name: str, arguments: dict) -> dict:
                raise RuntimeError("Navigation was blocked by the network policy.")

        with patch("scripts.collect_dax.time.sleep") as sleep:
            with self.assertRaisesRegex(RuntimeError, "network policy"):
                navigate_with_install_retry(
                    FakeClient(), "https://example.com", max_attempts=3, retry_delay_seconds=0
                )

        sleep.assert_not_called()

    def test_provider_identifier_merge_is_idempotent(self) -> None:
        instrument = {"identifiers": {"isin": "DE000A1EWWW0"}}
        self.assertTrue(merge_provider_identifier(instrument, "comdirect.ID_NOTATION", "244603", "https://example.com/stock"))
        self.assertFalse(merge_provider_identifier(instrument, "comdirect.ID_NOTATION", "244603", "https://example.com/stock"))
        self.assertEqual(1, len(instrument["identifiers"]["providerIds"]))
        self.assertEqual("244603", instrument["identifiers"]["providerIds"][0]["id"])


if __name__ == "__main__":
    unittest.main()
