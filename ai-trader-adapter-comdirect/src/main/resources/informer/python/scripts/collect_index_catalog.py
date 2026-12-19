#!/usr/bin/env python3
"""Collect the real Comdirect index overview and archive its index catalog."""

import argparse
import json
import os
import re
import sys
from datetime import datetime, timezone
from pathlib import Path
from typing import Any
from urllib.parse import urlencode, urlsplit

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from scripts.collect_dax import (
    McpClient,
    file_timestamp,
    iso_timestamp,
    navigate_with_install_retry,
    utc_now,
    write_json,
)

INDEX_URL = "https://www.comdirect.de/inf/maerkte/indizes.html"
COLLECTOR_NAME = "argos-comdirect-index-catalog"
COLLECTOR_VERSION = "1.0.0"

DOM_CATALOG_EXPRESSION = r"""async () => {
  const started = Date.now();
  const clean = value => String(value || '').replace(/\s+/g, ' ').trim();
  let table = null;
  while (Date.now() - started < 25000) {
    table = Array.from(document.querySelectorAll('table'))
      .filter(candidate => candidate.querySelectorAll('tr').length > 1)
      .sort((a, b) => b.querySelectorAll('tr').length - a.querySelectorAll('tr').length)[0] || null;
    if (table && table.querySelectorAll('tr').length > 2) break;
    await new Promise(resolve => setTimeout(resolve, 500));
  }
  if (!table) throw new Error('No index overview table found');
  const rows = Array.from(table.querySelectorAll('tr')).map(row => {
    const cells = Array.from(row.querySelectorAll(':scope > th, :scope > td'));
    return {
      header: cells.length > 0 && cells.every(cell => cell.tagName === 'TH'),
      cells: cells.map(cell => clean(cell.innerText || cell.textContent)),
      links: Array.from(row.querySelectorAll('a[href]')).map(link => ({
        text: clean(link.innerText || link.textContent),
        href: link.href,
        rawHref: link.getAttribute('href'),
        plugin: link.getAttribute('data-plugin')
      }))
    };
  }).filter(row => row.cells.length > 0);
  const filters = ['region', 'branche'].map(id => {
    const select = document.getElementById(id);
    return {
      id,
      name: select ? select.name : id,
      selectedValue: select ? select.value : '',
      options: select ? Array.from(select.options).map(option => ({
        label: clean(option.textContent),
        value: option.value
      })).filter(option => option.label && !/^[-—]+$/.test(option.label)) : []
    };
  });
  return {
    url: location.href,
    title: document.title,
    capturedAt: new Date().toISOString(),
    tableWaitMs: Date.now() - started,
    headers: rows.filter(row => row.header).flatMap(row => row.cells),
    rows,
    filters
  };
}"""


def parse_index_id(plugin: str) -> str | None:
    """Extract a Comdirect notation identifier from the source-reported plugin metadata."""
    match = re.search(r"['\"]ID_NOTATION['\"]\s*:\s*\[\s*['\"]([^'\"]+)['\"]", plugin or "")
    return match.group(1) if match else None


def extract_catalog(payload: dict[str, Any], filter_info: dict[str, str]) -> list[dict[str, Any]]:
    """Extract only actual index detail links from the observed overview table."""
    catalog = []
    seen_urls = set()
    for row in payload.get("rows", []):
        if not isinstance(row, dict) or row.get("header"):
            continue
        cells = [str(value).strip() for value in row.get("cells", [])]
        links = [link for link in row.get("links", []) if isinstance(link, dict)]
        link = next((
            item for item in links
            if urlsplit(str(item.get("href", ""))).path.lower().startswith("/inf/indizes/")
        ), None)
        if link is None:
            continue
        url = str(link.get("href", "")).strip()
        name = str(link.get("text", "")).strip()
        if not url or not name or url in seen_urls:
            continue
        seen_urls.add(url)
        region = cells[1] if len(cells) > 1 else ""
        if region.strip() in {"", "-", "--", "—"}:
            region = ""
        member_count = None
        for value in cells[2:]:
            if re.fullmatch(r"\d{1,4}", value):
                member_count = int(value)
                break
        catalog.append({
            "name": name,
            "url": url,
            "region": region or None,
            "constituentCount": member_count,
            "notationId": parse_index_id(str(link.get("plugin", ""))),
            "sourceLinkPlugin": link.get("plugin"),
            "matchedFilters": [filter_info],
            "cells": cells,
        })
    if len({item["url"] for item in catalog}) != len(catalog):
        raise RuntimeError("Duplicate index URLs found in the Comdirect catalog")
    return catalog


def build_documents(root: Path, payload: dict[str, Any], indexes: list[dict[str, Any]],
                    collected_time: datetime, argos_build_ref: str,
                    started_time: datetime) -> tuple[Path, Path]:
    """Write an immutable source archive and a minimal public index catalog."""
    timestamp = file_timestamp(collected_time)
    collected_at = iso_timestamp(collected_time)
    catalog_id = "comdirect-index-catalog-" + timestamp
    archive = {
        "schemaVersion": "1.0.0",
        "captureId": catalog_id,
        "capturedAt": collected_at,
        "source": {
            "provider": "Comdirect",
            "pageUrl": str(payload.get("url") or INDEX_URL),
            "retrievedAt": collected_at,
            "accessType": "PUBLIC",
            "contentType": "text/html"
        },
        "payload": {
            "title": str(payload.get("title", "")),
            "argosBuildRef": argos_build_ref,
            "tableWaitMs": payload.get("tableWaitMs"),
            "headers": payload.get("headers", []),
            "filters": payload.get("filters", []),
            "rows": payload.get("rows", []),
            "pages": payload.get("pages", []),
            "indexes": indexes
        },
        "notes": "Archive the observed index overview table and its region/sector filters. Preserve source URLs and data-plugin metadata as observed; do not synthesize provider URLs."
    }
    archive_path = root / "data" / "source-captures" / "Comdirect" / "index-catalog" / collected_time.strftime("%Y") / collected_time.strftime("%m") / (timestamp + ".json")
    public = {
        "schemaVersion": "1.0.0",
        "datasetType": "COMDIRECT_INDEX_CATALOG",
        "collectedAt": collected_at,
        "sourceProvider": "Comdirect",
        "sourceUrl": str(payload.get("url") or INDEX_URL),
        "sourceTitle": str(payload.get("title", "")),
        "selectedRegionFilter": next((f.get("selectedValue") for f in payload.get("filters", []) if f.get("id") == "region"), None),
        "selectedSectorFilter": next((f.get("selectedValue") for f in payload.get("filters", []) if f.get("id") == "branche"), None),
        "indexes": [
            {key: index.get(key) for key in ("name", "url", "region", "constituentCount", "notationId", "matchedFilters")}
            for index in indexes
        ],
        "filters": payload.get("filters", [])
    }
    public_path = root / "docs" / "assets" / "index-catalog.json"
    write_json(archive_path, archive)
    write_json(public_path, public)
    print(json.dumps({
        "status": "COLLECTED",
        "catalogId": catalog_id,
        "argosBuildRef": argos_build_ref,
        "indexCount": len(indexes),
        "archivePath": archive_path.relative_to(root).as_posix(),
        "publicPath": public_path.relative_to(root).as_posix(),
        "startedAt": iso_timestamp(started_time),
        "finishedAt": collected_at
    }, ensure_ascii=False, indent=2))
    return archive_path, public_path


def parse_args() -> argparse.Namespace:
    """Parse options for scheduled or manual index catalog collection."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--mcp-url", default=os.environ.get("ARGOS_MCP_URL", "http://127.0.0.1:18085/"))
    parser.add_argument("--index-url", default=INDEX_URL)
    parser.add_argument("--argos-build-ref", default=os.environ.get("ARGOS_BUILD_REF", "v0.1.0"))
    parser.add_argument("--root", type=Path, default=Path.cwd())
    return parser.parse_args()


def main() -> int:
    """Collect the Comdirect index catalog across every region and sector filter."""
    args = parse_args()
    started_time = utc_now()
    client = McpClient(args.mcp_url)
    client.initialize()
    tool_names = client.list_tools()
    missing = {"browser_navigate", "browser_evaluate"} - tool_names
    if missing:
        raise RuntimeError("Argos profile is missing required tools: " + ", ".join(sorted(missing)))

    navigate_with_install_retry(client, args.index_url)
    first_payload = client.evaluate(DOM_CATALOG_EXPRESSION)
    filter_options = first_payload.get("filters", [])
    filter_targets = []
    for filter_group in filter_options:
        group_id = str(filter_group.get("id", ""))
        filter_kind = "region" if group_id == "region" else "sector" if group_id == "branche" else ""
        for option in filter_group.get("options", []):
            value = str(option.get("value", "")).strip()
            label = str(option.get("label", "")).strip()
            if not value or not label or not filter_kind:
                continue
            filter_targets.append({"kind": filter_kind, "value": value, "label": label})

    pages = []
    merged_indexes: dict[str, dict[str, Any]] = {}
    for position, target in enumerate(filter_targets, start=1):
        parameter = "REGION" if target["kind"] == "region" else "BRANCH"
        request_type = "region" if target["kind"] == "region" else "branch"
        query = urlencode({parameter: target["value"], "TYPE": request_type})
        url = args.index_url.split("?", 1)[0] + "?" + query
        navigate_with_install_retry(client, url)
        payload = client.evaluate(DOM_CATALOG_EXPRESSION)
        extracted = extract_catalog(payload, target)
        pages.append({
            "filter": target,
            "url": str(payload.get("url") or url),
            "title": str(payload.get("title", "")),
            "tableWaitMs": payload.get("tableWaitMs"),
            "headers": payload.get("headers", []),
            "filters": payload.get("filters", []),
            "rows": payload.get("rows", []),
            "indexCount": len(extracted),
        })
        for index in extracted:
            existing = merged_indexes.get(index["url"])
            if existing is None:
                merged_indexes[index["url"]] = index
            else:
                for matched_filter in index["matchedFilters"]:
                    if matched_filter not in existing["matchedFilters"]:
                        existing["matchedFilters"].append(matched_filter)
                if not existing.get("notationId") and index.get("notationId"):
                    existing["notationId"] = index["notationId"]
        print(
            f"Collected {len(extracted)} index links for {target['kind']} "
            f"filter {target['label']} ({position}/{len(filter_targets)})."
        )

    if len(merged_indexes) < 5:
        raise RuntimeError(f"Only {len(merged_indexes)} index entries were found across all Comdirect filters")
    aggregate_payload = {
        "url": args.index_url,
        "title": str(first_payload.get("title", "")),
        "tableWaitMs": sum(int(page.get("tableWaitMs") or 0) for page in pages),
        "headers": first_payload.get("headers", []),
        "filters": filter_options,
        "rows": [],
        "pages": pages,
    }
    collected_time = utc_now()
    build_documents(
        args.root.resolve(), aggregate_payload, list(merged_indexes.values()),
        collected_time, args.argos_build_ref, started_time
    )
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as error:
        print("Index catalog collection failed: " + str(error), file=sys.stderr)
        raise SystemExit(1)
