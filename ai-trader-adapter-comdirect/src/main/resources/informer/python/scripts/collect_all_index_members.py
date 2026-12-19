#!/usr/bin/env python3
"""Collect constituent lists for every index discovered in the Comdirect catalog."""

from __future__ import annotations

import argparse
import json
import os
import re
import sys
import time
from datetime import datetime
from pathlib import Path
from typing import Any
from urllib.parse import parse_qs, urljoin, urlsplit

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from scripts.collect_dax import (
    McpClient,
    file_timestamp,
    iso_timestamp,
    navigate_with_install_retry,
    parse_isin_from_url,
    parse_link_parameter,
    utc_now,
    write_json,
)

CATALOG_PATH = Path("docs/assets/index-catalog.json")
PUBLIC_DIRECTORY = Path("docs/assets/index-memberships")
CAPTURE_DIRECTORY = Path("data/source-captures/Comdirect/index-memberships")
ISIN_SUFFIX = re.compile(r"([A-Z]{2}[A-Z0-9]{10})$")
MEMBER_BATCH_SIZE = 40
MAX_INDEX_PAGES = 60
PRIORITY_INDEX_ISINS = (
    "DE0008469008",  # DAX
    "DE0008467416",  # MDAX
    "DE0009653386",  # SDAX
    "DE0007203275",  # TecDAX
    "DE0009660084",  # DAXsector Automobile
)
COLLECTOR_VERSION = "1.0.0"

# Read only source-reported equity links. Never reconstruct vendor query parameters.
DOM_MEMBERS_EXPRESSION = r"""async () => {
  const offset = __OFFSET__;
  const limit = __LIMIT__;
  const expected = __EXPECTED__;
  const startedAt = Date.now();
  const clean = value => String(value || '').replace(/\s+/g, ' ').trim();
  const findRows = () => {
    const tables = Array.from(document.querySelectorAll('table, [role="table"], [role="grid"]'));
    return tables.map(table => {
      const rows = Array.from(table.querySelectorAll('tr, [role="row"]'));
      const equityRows = rows.filter(row =>
        Array.from(row.querySelectorAll('a[href]')).some(link =>
          /\/inf\/aktien\//.test(link.href || '')));
      return {table, rows: equityRows};
    }).sort((a,b) => b.rows.length - a.rows.length)[0] || {table: null, rows: []};
  };
  let candidate = findRows();
  let stableSince = Date.now();
  let previous = -1;
  while (Date.now() - startedAt < 18000) {
    candidate = findRows();
    const count = candidate.rows.length;
    if (count >= expected && expected > 0) break;
    if (count !== previous) { previous = count; stableSince = Date.now(); }
    if (count > 0 && Date.now() - stableSince >= 1200) break;
    if (!count && Date.now() - startedAt >= 6000) break;
    await new Promise(resolve => setTimeout(resolve, 300));
  }
  const nextLink = document.querySelector('a[aria-label^="Nächste Seite"]');
  const plugin = nextLink ? nextLink.getAttribute('data-plugin') || '' : '';
  const match = plugin.match(/raw:'([^']+)'/);
  const nextPage = match ? match[1] : (nextLink ? nextLink.getAttribute('href') : null);
  return {
    url: location.href,
    title: document.title,
    rowCount: candidate.rows.length,
    nextPage,
    tableFound: Boolean(candidate.table),
    rows: candidate.rows.slice(offset, offset + limit).map(row => ({
      cells: Array.from(row.querySelectorAll('td, [role="cell"]')).map(cell => clean(cell.innerText || cell.textContent)).slice(0, 12),
      links: Array.from(row.querySelectorAll('a[href]'))
        .filter(link => /\/inf\/aktien\//.test(link.href || ''))
        .map(link => ({
          text: clean(link.innerText || link.textContent),
          href: link.href,
          plugin: link.getAttribute('data-plugin')
        }))
    }))
  };
}"""


def index_isin(index: dict[str, Any]) -> str:
    """Resolve a stable index key from the observed Comdirect detail URL."""
    url = str(index.get("url", ""))
    parts = urlsplit(url)
    if parts.hostname not in {"www.comdirect.de", "comdirect.de"}:
        raise ValueError("Index URL has an unexpected host: " + url)
    if not parts.path.startswith("/inf/indizes/"):
        raise ValueError("Index URL is not a Comdirect index detail page: " + url)
    match = ISIN_SUFFIX.search(parts.path.upper())
    if not match:
        raise ValueError("Index detail URL contains no ISIN: " + url)
    return match.group(1)


def select_targets(root: Path, indexes: list[dict[str, Any]], limit: int) -> list[dict[str, Any]]:
    """Collect never-attempted indexes first, then the oldest attempted indexes."""
    unique: dict[str, dict[str, Any]] = {}
    for index in indexes:
        unique.setdefault(index_isin(index), index)
    ordered = sorted(unique.items(), key=lambda item: item[0])
    def priority(item: tuple[str, dict[str, Any]]) -> tuple[int, str, int, str]:
        isin, _ = item
        rank = PRIORITY_INDEX_ISINS.index(isin) if isin in PRIORITY_INDEX_ISINS else len(PRIORITY_INDEX_ISINS)
        path = root / PUBLIC_DIRECTORY / (isin + ".json")
        if not path.exists():
            return (0, "", rank, isin)
        try:
            document = read_json(path)
            collected_at = str(document.get("collectedAt") or "")
        except (OSError, ValueError):
            return (0, "", rank, isin)
        return (1, collected_at, rank, isin)
    ordered.sort(key=priority)
    targets = [index for _, index in ordered]
    return targets[:limit] if limit else targets


def read_json(path: Path) -> dict[str, Any]:
    """Read an existing JSON document from disk."""
    with path.open("r", encoding="utf-8") as handle:
        data = json.load(handle)
    if not isinstance(data, dict):
        raise ValueError("Expected JSON object in " + str(path))
    return data


def extract_members(payloads: list[dict[str, Any]]) -> list[dict[str, Any]]:
    """Merge real equity rows and reject contradictory or duplicate ISINs."""
    by_isin: dict[str, dict[str, Any]] = {}
    for payload in payloads:
        for row in payload.get("rows", []):
            links = [item for item in row.get("links", []) if isinstance(item, dict)]
            source_link = next(
                (item for item in links if parse_isin_from_url(str(item.get("href") or ""))),
                None,
            )
            if not source_link:
                continue
            isin = parse_isin_from_url(str(source_link.get("href")))
            if not isin:
                continue
            name = str(source_link.get("text") or "").strip()
            if not name or name.lower() == "anzeigen":
                name = next(
                    (str(value).strip() for value in row.get("cells", []) if value and "anzeigen" not in str(value).lower()),
                    "",
                )
            if not name:
                raise ValueError("Missing company label for " + isin)
            notation_values = {
                parse_link_parameter(link, "ID_NOTATION")
                for link in links if parse_link_parameter(link, "ID_NOTATION")
            }
            if len(notation_values) > 1:
                raise ValueError("Conflicting notation IDs for " + isin)
            index_values = {
                parse_link_parameter(link, "ID_NOTATION_INDEX")
                for link in links if parse_link_parameter(link, "ID_NOTATION_INDEX")
            }
            if len(index_values) > 1:
                raise ValueError("Conflicting index notation IDs for " + isin)
            member = {
                "name": name,
                "sourceName": name,
                "isin": isin,
                "notationId": next(iter(notation_values), None),
                "notationIndexId": next(iter(index_values), None),
                "sourceUrl": str(source_link["href"]),
            }
            if isin in by_isin:
                raise ValueError("Duplicate equity ISIN: " + isin)
            by_isin[isin] = member
    return list(by_isin.values())


def read_rendered_page(client: McpClient, expected: int) -> tuple[list[dict[str, Any]], dict[str, Any]]:
    """Read one complete visible table page through bounded MCP result chunks."""
    payloads: list[dict[str, Any]] = []
    offset = 0
    total = None
    while True:
        expression = (
            DOM_MEMBERS_EXPRESSION.replace("__OFFSET__", str(offset))
            .replace("__LIMIT__", str(MEMBER_BATCH_SIZE))
            .replace("__EXPECTED__", str(expected))
        )
        payload = client.evaluate(expression)
        observed_total = int(payload.get("rowCount") or 0)
        if total is not None and observed_total != total:
            raise RuntimeError("Index table changed while reading: " + str(payload.get("url")))
        total = observed_total
        payloads.append(payload)
        offset += len(payload.get("rows", []))
        if offset >= total:
            break
        if not payload["rows"] or offset > 12000:
            raise RuntimeError("Cannot read the complete rendered table")
    page = payloads[0]
    return extract_members(payloads), {
        "pageUrl": page.get("url"),
        "pageTitle": page.get("title"),
        "renderedRowCount": total,
        "chunksRead": len(payloads),
        "nextPage": page.get("nextPage"),
    }


def validated_next_page(index: dict[str, Any], raw_link: str) -> str:
    """Follow only a Comdirect pagination URL observed in the page's seoLink metadata."""
    url = urljoin(index["url"], raw_link)
    parts = urlsplit(url)
    query = parse_qs(parts.query)
    if parts.hostname not in {"www.comdirect.de", "comdirect.de"}:
        raise ValueError("Pagination URL does not belong to Comdirect")
    if parts.path != "/inf/indizes/detail/werte/standard.html":
        raise ValueError("Pagination URL has an unexpected path")
    if query.get("ISIN", [None])[0] != index_isin(index):
        raise ValueError("Pagination URL refers to another index")
    if not query.get("OFFSET", [""])[0].isdigit():
        raise ValueError("Pagination URL has no numeric OFFSET")
    return url


def verify_observed_page(requested_url: str, observed_url: str, row_count: int) -> None:
    """Reject navigations to unrelated pages or empty verification redirects."""
    requested = urlsplit(requested_url)
    observed = urlsplit(observed_url)
    if observed.hostname not in {"www.comdirect.de", "comdirect.de"}:
        raise RuntimeError("Browser navigated to a different host")
    if observed.path != requested.path:
        raise RuntimeError("Index page URL changed unexpectedly: " + observed_url)
    requested_query = parse_qs(requested.query)
    observed_query = parse_qs(observed.query)
    if requested_query == observed_query:
        return
    auxiliary_query = dict(observed_query)
    auxiliary_query.pop("CIF_Check", None)
    if (
        row_count > 0
        and observed_query.get("CIF_Check") == ["true"]
        and auxiliary_query == requested_query
    ):
        return
    raise RuntimeError("Index page URL changed unexpectedly: " + observed_url)


def fetch_members(client: McpClient, index: dict[str, Any]) -> tuple[list[dict[str, Any]], dict[str, Any]]:
    """Visit every source-reported pagination page and merge distinct equity members."""
    expected = index.get("constituentCount")
    expected = expected if isinstance(expected, int) and expected > 0 else 0
    next_url = str(index["url"])
    seen_pages: set[str] = set()
    members_by_isin: dict[str, dict[str, Any]] = {}
    source_pages: list[dict[str, Any]] = []
    for _ in range(MAX_INDEX_PAGES):
        if next_url in seen_pages:
            raise RuntimeError("Comdirect pagination revisited a page: " + next_url)
        seen_pages.add(next_url)
        navigate_with_install_retry(client, next_url)
        page_members, page = read_rendered_page(client, expected)
        observed_url = str(page.get("pageUrl") or "")
        verify_observed_page(next_url, observed_url, len(page_members))
        source_pages.append(page)
        for member in page_members:
            existing = members_by_isin.get(member["isin"])
            if existing is not None:
                if existing["sourceUrl"] != member["sourceUrl"] or existing["notationId"] != member["notationId"]:
                    raise RuntimeError("Conflicting member rows across index pages: " + member["isin"])
                continue
            members_by_isin[member["isin"]] = member
        if expected and len(members_by_isin) >= expected:
            break
        raw_next = page.get("nextPage")
        if not raw_next:
            break
        next_url = validated_next_page(index, str(raw_next))
    else:
        raise RuntimeError("Exceeded maximum index pagination pages")
    return list(members_by_isin.values()), {
        "pageTitle": source_pages[0].get("pageTitle") if source_pages else "",
        "sourcePages": source_pages,
        "pagesRead": len(source_pages),
        "renderedRowCount": sum(int(page.get("renderedRowCount") or 0) for page in source_pages),
        "chunksRead": sum(int(page.get("chunksRead") or 0) for page in source_pages),
    }


def snapshot_status(members: list[dict[str, Any]], expected_count: Any) -> str:
    """Classify completeness without inventing missing constituent rows."""
    if not members:
        return "UNAVAILABLE"
    if not isinstance(expected_count, int) or expected_count <= 0:
        return "PARTIAL"
    if len(members) == expected_count:
        return "COMPLETE"
    return "PARTIAL"


def public_document(index: dict[str, Any], collected_at: str, members: list[dict[str, Any]],
                    status: str, error: str | None = None) -> dict[str, Any]:
    """Create a browser-ready result with an explicit quality status."""
    return {
        "schemaVersion": "1.0.0",
        "datasetType": "PUBLIC_INDEX_CONSTITUENTS",
        "index": index_isin(index),
        "indexName": index["name"],
        "indexUrl": index["url"],
        "expectedCount": index.get("constituentCount"),
        "collectedAt": collected_at,
        "sourceProvider": "Comdirect",
        "membershipStatus": status,
        "quality": "UNVERIFIED" if status == "COMPLETE" else status,
        "memberCount": len(members),
        "members": members,
        "error": error,
    }


def write_capture(root: Path, index: dict[str, Any], document: dict[str, Any],
                  metadata: dict[str, Any], argos_ref: str) -> Path:
    """Archive the structured evidence for each individual index attempt."""
    timestamp = datetime.fromisoformat(document["collectedAt"].replace("Z", "+00:00"))
    isin = index_isin(index)
    stamp = file_timestamp(timestamp)
    path = root / CAPTURE_DIRECTORY / isin / timestamp.strftime("%Y") / timestamp.strftime("%m") / (stamp + ".json")
    capture = {
        "schemaVersion": "1.0.0",
        "captureId": "comdirect-index-membership-" + isin + "-" + stamp,
        "resourceKey": "index-membership-" + isin,
        "capturedAt": document["collectedAt"],
        "source": {
            "provider": "Comdirect",
            "pageUrl": index["url"],
            "retrievedAt": document["collectedAt"],
            "accessType": "PUBLIC",
            "contentType": "text/html",
        },
        "payload": {
            "indexName": index["name"],
            "expectedCount": document["expectedCount"],
            "rendered": metadata,
            "status": document["membershipStatus"],
            "memberCount": document["memberCount"],
            "members": document["members"],
            "error": document["error"],
            "argosBuildRef": argos_ref,
        },
        "notes": "Contains structured observed equity links, not a reconstructed URL or full HTML. Completeness is checked against the index catalog.",
    }
    write_json(path, capture)
    return path


def collect_one(client: McpClient, root: Path, index: dict[str, Any],
                argos_ref: str) -> dict[str, Any]:
    """Collect one index independently so failures cannot halt the remaining batch."""
    members: list[dict[str, Any]] = []
    metadata: dict[str, Any] = {}
    error: str | None = None
    try:
        members, metadata = fetch_members(client, index)
        status = snapshot_status(members, index.get("constituentCount"))
    except Exception as failure:
        status = "ERROR"
        error = str(failure)[:1000]
    document = public_document(index, iso_timestamp(utc_now()), members, status, error)
    write_capture(root, index, document, metadata, argos_ref)
    public_path = root / PUBLIC_DIRECTORY / (index_isin(index) + ".json")
    previous = read_json(public_path) if public_path.exists() else None
    keep_previous = (
        previous is not None
        and (
            (previous.get("membershipStatus") == "COMPLETE" and status != "COMPLETE")
            or (
                status in {"ERROR", "UNAVAILABLE", "PARTIAL"}
                and len(previous.get("members", [])) > len(members)
            )
        )
    )
    if not keep_previous:
        write_json(public_path, document)
    return {"index": index_isin(index), "name": index["name"], "status": status,
            "expected": index.get("constituentCount"), "retrieved": len(members),
            "error": error}


def parse_args() -> argparse.Namespace:
    """Read batch settings for unattended or manual collection."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path.cwd())
    parser.add_argument("--mcp-url", default=os.environ.get("ARGOS_MCP_URL", "http://127.0.0.1:18085/"))
    parser.add_argument("--argos-build-ref", default=os.environ.get("ARGOS_BUILD_REF", "v0.1.0"))
    parser.add_argument("--limit", type=int, default=16, help="Number of indexes per run; 0 means all.")
    parser.add_argument("--pause-seconds", type=float, default=2.0)
    return parser.parse_args()


def main() -> int:
    """Process catalog indexes in incremental batches with individual audit records."""
    args = parse_args()
    if args.limit < 0 or args.pause_seconds < 0:
        raise ValueError("Limit and pause must be nonnegative")
    root = args.root.resolve()
    catalog = read_json(root / CATALOG_PATH)
    if catalog.get("datasetType") != "COMDIRECT_INDEX_CATALOG":
        raise RuntimeError("The index catalog has the wrong dataset type")
    targets = select_targets(root, catalog.get("indexes", []), args.limit)
    if not targets:
        raise RuntimeError("No index targets found in the published catalog")
    client = McpClient(args.mcp_url)
    client.initialize()
    if not {"browser_navigate", "browser_evaluate"}.issubset(client.list_tools()):
        raise RuntimeError("Argos does not expose the required browser tools")
    results = []
    for position, index in enumerate(targets):
        if position:
            time.sleep(args.pause_seconds)
        result = collect_one(client, root, index, args.argos_build_ref)
        results.append(result)
        print(json.dumps(result, ensure_ascii=False), flush=True)
    summary = {
        "targetCount": len(results),
        "complete": sum(r["status"] == "COMPLETE" for r in results),
        "partial": sum(r["status"] == "PARTIAL" for r in results),
        "unavailable": sum(r["status"] == "UNAVAILABLE" for r in results),
        "errors": sum(r["status"] == "ERROR" for r in results),
    }
    print(json.dumps({"summary": summary, "results": results}, ensure_ascii=False, indent=2))
    if summary["errors"] == len(results):
        raise RuntimeError("Every index failed; refusing to publish a broken batch")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as failure:
        print("Generic index member collection failed: " + str(failure), file=sys.stderr)
        raise SystemExit(1)
