"""Bridge between the stock project's Comdirect collectors and the AiTrader JVM.

The collector modules under ``scripts`` come from the stock project. They expect an Argos MCP
client with ``call_tool``/``evaluate``; :class:`BrowserClient` offers the same surface on top of
a Java browser object (Playwright) handed in from the JVM. Changed since: the members of an index
are read to the last page, and a doubled or unclear row no longer costs the index its whole list. The functions below reproduce the
orchestration of the scripts' ``main`` routines without their file archive and return JSON
text, which Java maps onto its own records.
"""

from __future__ import annotations

import json
from typing import Any
from urllib.parse import urlencode

from scripts.collect_dax import navigate_with_install_retry
from scripts.collect_index_catalog import DOM_CATALOG_EXPRESSION, INDEX_URL, extract_catalog
from scripts.collect_all_index_members import (
    fetch_members,
    index_isin,
    public_document,
    snapshot_status,
)
from scripts.compare_index_composition import compare_snapshots, require_complete_composition

TOOLS = {"browser_navigate", "browser_evaluate"}


class BrowserClient:
    """McpClient-compatible facade over a Java browser with navigate(url) and evaluate(js)."""

    def __init__(self, browser: Any) -> None:
        self.browser = browser

    def initialize(self) -> None:
        return None

    def list_tools(self) -> set[str]:
        return set(TOOLS)

    def call_tool(self, name: str, arguments: dict[str, Any]) -> dict[str, Any]:
        if name == "browser_navigate":
            self.browser.navigate(str(arguments["url"]))
            return {"content": [{"type": "text", "text": "ok"}]}
        if name == "browser_evaluate":
            text = self.browser.evaluate(str(arguments["expression"]))
            return {"content": [{"type": "text", "text": str(text)}]}
        raise RuntimeError("Unsupported browser tool: " + name)

    def evaluate(self, expression: str) -> dict[str, Any]:
        payload: Any = json.loads(str(self.browser.evaluate(expression)))
        if isinstance(payload, str):
            payload = json.loads(payload)
        if not isinstance(payload, dict):
            raise RuntimeError("Browser evaluation returned an unexpected DOM payload")
        return payload


def collect_catalog(browser: Any, index_url: str = INDEX_URL, progress: Any = None) -> str:
    """Walk every region and sector filter of the index overview and merge the index links."""
    client = BrowserClient(browser)
    navigate_with_install_retry(client, index_url)
    first_payload = client.evaluate(DOM_CATALOG_EXPRESSION)
    filter_targets = []
    for filter_group in first_payload.get("filters", []):
        group_id = str(filter_group.get("id", ""))
        filter_kind = "region" if group_id == "region" else "sector" if group_id == "branche" else ""
        for option in filter_group.get("options", []):
            value = str(option.get("value", "")).strip()
            label = str(option.get("label", "")).strip()
            if value and label and filter_kind:
                filter_targets.append({"kind": filter_kind, "value": value, "label": label})
    merged: dict[str, dict[str, Any]] = {}
    pages = 0
    for position, target in enumerate(filter_targets, start=1):
        parameter = "REGION" if target["kind"] == "region" else "BRANCH"
        request_type = "region" if target["kind"] == "region" else "branch"
        url = index_url.split("?", 1)[0] + "?" + urlencode({parameter: target["value"], "TYPE": request_type})
        navigate_with_install_retry(client, url)
        payload = client.evaluate(DOM_CATALOG_EXPRESSION)
        extracted = extract_catalog(payload, target)
        pages += 1
        for index in extracted:
            existing = merged.get(index["url"])
            if existing is None:
                merged[index["url"]] = index
            else:
                for matched in index["matchedFilters"]:
                    if matched not in existing["matchedFilters"]:
                        existing["matchedFilters"].append(matched)
                if not existing.get("notationId") and index.get("notationId"):
                    existing["notationId"] = index["notationId"]
        if progress is not None:
            progress.report(position, len(filter_targets), target["label"], len(merged))
    if len(merged) < 5:
        raise RuntimeError(f"Only {len(merged)} index entries were found across all Comdirect filters")
    indexes = []
    for index in merged.values():
        indexes.append({
            "isin": index_isin(index),
            "name": index["name"],
            "url": index["url"],
            "region": index.get("region"),
            "constituentCount": index.get("constituentCount"),
            "notationId": index.get("notationId"),
            "matchedFilters": index.get("matchedFilters", []),
        })
    return json.dumps({
        "sourceUrl": index_url,
        "sourceTitle": str(first_payload.get("title", "")),
        "filters": first_payload.get("filters", []),
        "pagesRead": pages,
        "indexes": indexes,
    }, ensure_ascii=False)


def collect_members(browser: Any, index_json: str) -> str:
    """Read every pagination page of one index and classify completeness honestly."""
    index = json.loads(index_json)
    client = BrowserClient(browser)
    members: list[dict[str, Any]] = []
    metadata: dict[str, Any] = {}
    error: str | None = None
    try:
        members, metadata = fetch_members(client, index)
        status = snapshot_status(members, index.get("constituentCount"))
    except Exception as failure:  # noqa: BLE001 - the status carries the failure to the caller
        status = "ERROR"
        error = str(failure)[:1000]
    from scripts.collect_dax import iso_timestamp, utc_now
    document = public_document(index, iso_timestamp(utc_now()), members, status, error)
    document["pagesRead"] = metadata.get("pagesRead", 0)
    document["renderedRowCount"] = metadata.get("renderedRowCount", 0)
    return json.dumps(document, ensure_ascii=False)


def compare_compositions(old_json: str, new_json: str) -> str:
    """Diff two COMPLETE member snapshots with the original comparison rules."""
    old = _observation(json.loads(old_json))
    new = _observation(json.loads(new_json))
    old["_validatedComposition"] = require_complete_composition(old, "old")
    new["_validatedComposition"] = require_complete_composition(new, "new")
    return json.dumps(compare_snapshots(old, new), ensure_ascii=False)


def _observation(snapshot: dict[str, Any]) -> dict[str, Any]:
    """Shape a member snapshot like the archive's index observation for the comparison script."""
    return {
        "observationId": snapshot.get("collectedAt"),
        "instrumentId": "index:" + str(snapshot.get("index")),
        "collectedAt": snapshot.get("collectedAt"),
        "dataQuality": {"coverage": [], "issues": []},
        "data": {
            "indexComposition": {
                "snapshotStatus": snapshot.get("membershipStatus"),
                "reportedMemberCount": snapshot.get("expectedCount"),
                "members": [
                    {"instrumentId": member["isin"], "name": member.get("name")}
                    for member in snapshot.get("members", [])
                ],
            }
        },
    }
