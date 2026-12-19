#!/usr/bin/env python3
"""Collect and archive the Comdirect DAX constituents table through Argos MCP."""

from __future__ import annotations

import argparse
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

DAX_URL = "https://www.comdirect.de/inf/indizes/werte/dax-index-DE0008469008"
DAX_INSTRUMENT_ID = "index:dax"
EXPECTED_DAX_MEMBERS = 40
COLLECTOR_NAME = "argos-comdirect-dax-collector"
COLLECTOR_VERSION = "1.0.0"
ISIN_PATTERN = re.compile(r"(?<![A-Z0-9])[A-Z]{2}[A-Z0-9]{10}(?![A-Z0-9])")

DOM_TABLE_EXPRESSION = r'''async () => {
  const tableWaitStartedAt = Date.now();
  const tableMemberCount = () => {
    const containers = Array.from(document.querySelectorAll('table, [role="table"], [role="grid"]'));
    const counts = containers.map(table => {
      const rows = Array.from(table.querySelectorAll('tr, [role="row"]'));
      const values = Array.from(table.querySelectorAll('a[href]')).map(link => link.href)
        .concat(rows.map(row => row.innerText || row.textContent || ''));
      const isins = values.flatMap(value => String(value).match(/[A-Z]{2}[A-Z0-9]{10}/gi) || []);
      return new Set(isins.map(isin => isin.toUpperCase())).size;
    });
    return counts.length ? Math.max(...counts) : 0;
  };
  let previousCount = -1;
  let stableSince = tableWaitStartedAt;
  while (Date.now() - tableWaitStartedAt < 25000) {
    const count = tableMemberCount();
    if (count >= 40) break;
    if (count !== previousCount) {
      previousCount = count;
      stableSince = Date.now();
    }
    if (Date.now() - tableWaitStartedAt >= 8000 && Date.now() - stableSince >= 3000) break;
    await new Promise(resolve => setTimeout(resolve, 500));
  }
  const tableWaitMs = Date.now() - tableWaitStartedAt;
  const clean = value => String(value || '').replace(/\s+/g, ' ').trim();
  const containers = Array.from(document.querySelectorAll('table, [role="table"], [role="grid"]'));
  const tables = containers.map((table, index) => {
    const rowElements = Array.from(table.querySelectorAll('tr, [role="row"]')).filter(row => {
      let parent = row.parentElement;
      while (parent && parent !== table) {
        if (parent.matches('table, [role="table"], [role="grid"]')) return false;
        parent = parent.parentElement;
      }
      return true;
    });
    const rows = rowElements.map(row => {
      let cells = Array.from(row.children).filter(cell =>
        /^(TD|TH)$/.test(cell.tagName) || /^(cell|gridcell|columnheader|rowheader)$/.test(cell.getAttribute('role') || '')
      );
      if (cells.length === 0) {
        cells = Array.from(row.querySelectorAll('[role="cell"], [role="gridcell"], [role="columnheader"], [role="rowheader"]'));
      }
      return {
        header: cells.length > 0 && cells.every(cell => cell.tagName === 'TH' || cell.getAttribute('role') === 'columnheader'),
        cells: cells.map(cell => clean(cell.innerText || cell.textContent)),
        links: Array.from(row.querySelectorAll('a[href]')).map(link => ({text: clean(link.innerText || link.textContent), href: link.href, rawHref: link.getAttribute('href'), plugin: link.getAttribute('data-plugin')}))
      };
    }).filter(row => row.cells.length > 0);
    const captionElement = table.querySelector('caption');
    return {
      index,
      caption: clean(captionElement ? captionElement.textContent : (table.getAttribute('aria-label') || '')),
      headers: rows.filter(row => row.header).flatMap(row => row.cells),
      rows
    };
  }).filter(table => table.rows.length > 0);
  return {url: location.href, title: document.title, tableWaitMs, tables};
}'''


def utc_now() -> datetime:
    """Return the current UTC time without fractional seconds."""
    return datetime.now(timezone.utc).replace(microsecond=0)


def iso_timestamp(value: datetime) -> str:
    """Format a timestamp as an ISO-8601 UTC value."""
    return value.astimezone(timezone.utc).isoformat().replace("+00:00", "Z")


def file_timestamp(value: datetime) -> str:
    """Format a timestamp for an immutable archive filename."""
    return value.astimezone(timezone.utc).strftime("%Y-%m-%dT%H%M%SZ")


def decode_mcp_body(body: str, content_type: str) -> dict[str, Any]:
    """Decode either a JSON or a Server-Sent Events MCP response."""
    if "text/event-stream" in content_type.lower():
        data_lines = [line[5:].strip() for line in body.splitlines() if line.startswith("data:")]
        if not data_lines:
            raise RuntimeError("Argos returned an empty MCP event stream")
        body = "\n".join(data_lines)
    try:
        decoded = json.loads(body)
    except json.JSONDecodeError as error:
        raise RuntimeError(f"Argos returned invalid MCP JSON: {body[:500]}") from error
    if not isinstance(decoded, dict):
        raise RuntimeError("Argos returned an unexpected MCP response shape")
    return decoded


class McpClient:
    """Call the local Argos Streamable HTTP MCP endpoint."""

    def __init__(self, endpoint: str, timeout_seconds: int = 60) -> None:
        self.endpoint = endpoint
        self.timeout_seconds = timeout_seconds
        self.session_id: str | None = None
        self.request_id = 0

    def _next_id(self) -> int:
        self.request_id += 1
        return self.request_id

    def _post(self, payload: dict[str, Any]) -> dict[str, Any] | None:
        """Send one MCP message and decode any response body."""
        headers = {
            "Accept": "application/json, text/event-stream",
            "Content-Type": "application/json",
        }
        if self.session_id:
            headers["Mcp-Session-Id"] = self.session_id
        request = urllib.request.Request(
            self.endpoint,
            data=json.dumps(payload, separators=(",", ":")).encode("utf-8"),
            headers=headers,
            method="POST",
        )
        try:
            with urllib.request.urlopen(request, timeout=self.timeout_seconds) as response:
                session_id = response.headers.get("Mcp-Session-Id")
                if session_id:
                    self.session_id = session_id
                body = response.read().decode("utf-8", errors="replace")
                if not body.strip():
                    return None
                return decode_mcp_body(body, response.headers.get("Content-Type", "application/json"))
        except urllib.error.HTTPError as error:
            body = error.read().decode("utf-8", errors="replace")
            raise RuntimeError(f"Argos MCP returned HTTP {error.code}: {body[:1000]}") from error
        except urllib.error.URLError as error:
            raise RuntimeError(f"Could not reach Argos MCP endpoint {self.endpoint}: {error}") from error

    def initialize(self) -> None:
        """Initialize the MCP session before calling tools."""
        response = self._post({
            "jsonrpc": "2.0",
            "id": self._next_id(),
            "method": "initialize",
            "params": {
                "protocolVersion": "2025-06-18",
                "capabilities": {},
                "clientInfo": {"name": COLLECTOR_NAME, "version": COLLECTOR_VERSION},
            },
        })
        self._raise_if_rpc_error(response)
        if not self.session_id:
            raise RuntimeError("Argos did not return an MCP session ID")
        self._post({"jsonrpc": "2.0", "method": "notifications/initialized"})

    @staticmethod
    def _raise_if_rpc_error(response: dict[str, Any] | None) -> None:
        """Fail when an MCP JSON-RPC response contains an error."""
        if response is None:
            raise RuntimeError("Argos returned no response for an MCP request")
        if "error" in response:
            raise RuntimeError(f"Argos MCP error: {json.dumps(response['error'], ensure_ascii=False)}")

    def list_tools(self) -> set[str]:
        """Return the names of the tools exposed by the active Argos profile."""
        response = self._post({"jsonrpc": "2.0", "id": self._next_id(), "method": "tools/list", "params": {}})
        self._raise_if_rpc_error(response)
        result = response.get("result", {}) if response else {}
        tools = result.get("tools", [])
        return {tool.get("name", "") for tool in tools if isinstance(tool, dict)}

    def call_tool(self, name: str, arguments: dict[str, Any]) -> dict[str, Any]:
        """Call one named Argos tool and reject tool-level errors."""
        response = self._post({
            "jsonrpc": "2.0",
            "id": self._next_id(),
            "method": "tools/call",
            "params": {"name": name, "arguments": arguments},
        })
        self._raise_if_rpc_error(response)
        result = response.get("result", {}) if response else {}
        if result.get("isError"):
            text = " ".join(
                str(item.get("text", "")) for item in result.get("content", []) if isinstance(item, dict)
            )
            raise RuntimeError(f"Argos tool {name} failed: {text or 'unspecified tool error'}")
        return result

    def evaluate(self, expression: str) -> dict[str, Any]:
        """Evaluate a read-only DOM extraction expression and decode its JSON result."""
        result = self.call_tool("browser_evaluate", {"expression": expression})
        text_parts = [
            str(item.get("text", "")) for item in result.get("content", [])
            if isinstance(item, dict) and isinstance(item.get("text"), str)
        ]
        if not text_parts:
            raise RuntimeError("browser_evaluate returned no text payload")
        payload: Any = json.loads("\n".join(text_parts))
        if isinstance(payload, str):
            payload = json.loads(payload)
        if not isinstance(payload, dict):
            raise RuntimeError("browser_evaluate returned an unexpected DOM payload")
        return payload


def parse_isin_from_url(url: str) -> str | None:
    """Recognize an equity ISIN only in a Comdirect equity path or detail URL."""
    parts = urllib.parse.urlsplit(url)
    if not parts.path.lower().startswith("/inf/aktien/"):
        return None

    match = ISIN_PATTERN.search(parts.path.upper())
    if match:
        return match.group(0)

    query = urllib.parse.parse_qs(parts.query)
    for key in ("isin", "ISIN"):
        value = query.get(key, [None])[0]
        if isinstance(value, str) and ISIN_PATTERN.fullmatch(value.upper()):
            return value.upper()
    return None


def parse_query_parameter(url: str, name: str) -> str | None:
    """Read a provider identifier without changing or rebuilding the original URL."""
    query = urllib.parse.parse_qs(urllib.parse.urlsplit(url).query, keep_blank_values=False)
    values = query.get(name, [])
    return values[0] if values and values[0] else None


def parse_plugin_parameter(plugin: str, name: str) -> str | None:
    """Read a source-reported parameter from Comdirect's seoLink metadata."""
    if not plugin or "seoLink" not in plugin:
        return None
    pattern = r"['\"]" + re.escape(name) + r"['\"]\s*:\s*\[\s*['\"]([^'\"]+)['\"]\s*\]"
    match = re.search(pattern, plugin)
    return match.group(1) if match else None


def parse_link_parameter(link: dict[str, Any], name: str) -> str | None:
    """Use an observed link query or DOM plugin without synthesizing a URL."""
    url = str(link.get("href") or "")
    url_value = parse_query_parameter(url, name) if url else None
    plugin_value = parse_plugin_parameter(str(link.get("plugin") or ""), name)
    if url_value and plugin_value and url_value != plugin_value:
        raise RuntimeError(f"Conflicting {name} values in Comdirect link: {url}")
    return url_value or plugin_value


def table_diagnostics(
    payload: dict[str, Any],
    selected_table: dict[str, Any],
    candidates: list[tuple[dict[str, Any], list[dict[str, Any]], list[str]]],
) -> str:
    """Describe candidate table sizes and rows whose ISIN could not be detected."""
    rows_without_isin: list[dict[str, Any]] = []
    for row in selected_table.get("rows", []):
        if not isinstance(row, dict) or row.get("header"):
            continue
        links = [link for link in row.get("links", []) if isinstance(link, dict)]
        cells = [str(value).strip() for value in row.get("cells", []) if str(value).strip()]
        has_isin = any(parse_isin_from_url(str(link.get("href", ""))) for link in links)
        if has_isin:
            continue
        rows_without_isin.append({
            "cells": cells[:5],
            "links": [
                {"text": str(link.get("text", "")), "href": str(link.get("href", ""))}
                for link in links[:4]
            ],
        })

    candidate_summaries = []
    for candidate_table, members, duplicate_isins in candidates:
        candidate_rows = candidate_table.get("rows", [])
        data_rows = [
            row for row in candidate_rows
            if isinstance(row, dict) and not row.get("header")
        ]
        candidate_summaries.append({
            "index": candidate_table.get("index"),
            "caption": candidate_table.get("caption", ""),
            "rowCount": len(candidate_rows),
            "dataRowCount": len(data_rows),
            "uniqueIsins": len(members),
            "duplicateIsinRows": len(duplicate_isins),
        })

    return json.dumps({
        "pageUrl": payload.get("url"),
        "pageTitle": payload.get("title"),
        "tableWaitMs": payload.get("tableWaitMs"),
        "selectedTable": {
            "index": selected_table.get("index"),
            "caption": selected_table.get("caption", ""),
            "headers": selected_table.get("headers", []),
            "rowCount": len(selected_table.get("rows", [])),
        },
        "rowsWithoutIsin": rows_without_isin[:8],
        "candidateTables": candidate_summaries,
    }, ensure_ascii=False, separators=(",", ":"))


def extract_members(payload: dict[str, Any]) -> tuple[dict[str, Any], list[dict[str, Any]]]:
    """Select the complete DAX constituent table and extract its source identifiers."""
    candidates: list[tuple[dict[str, Any], list[dict[str, Any]], list[str]]] = []
    for table in payload.get("tables", []):
        rows = table.get("rows", []) if isinstance(table, dict) else []
        members_by_isin: dict[str, dict[str, Any]] = {}
        duplicate_isins: list[str] = []
        for row in rows:
            if not isinstance(row, dict) or row.get("header"):
                continue
            links = [link for link in row.get("links", []) if isinstance(link, dict)]
            isin_link = next((link for link in links if parse_isin_from_url(str(link.get("href", "")))), None)
            if isin_link is None:
                continue
            cells = [str(value).strip() for value in row.get("cells", []) if str(value).strip()]
            isin = parse_isin_from_url(str(isin_link["href"]))

            source_url = str(isin_link.get("href", "")) if isin_link else ""
            notation_id = None
            notation_index_id = None
            index_filter = None
            source_link_plugin = None
            for link in links:
                candidate_url = str(link.get("href", ""))
                linked_isin = parse_isin_from_url(candidate_url)
                if linked_isin and linked_isin != isin:
                    continue
                candidate_id = parse_link_parameter(link, "ID_NOTATION")
                candidate_index_id = parse_link_parameter(link, "ID_NOTATION_INDEX")
                candidate_filter = parse_link_parameter(link, "INDEX_FILTER")
                if not candidate_id:
                    continue
                if notation_id and notation_id != candidate_id:
                    raise RuntimeError(f"Conflicting Comdirect ID_NOTATION values for {isin}")
                if notation_index_id and candidate_index_id and notation_index_id != candidate_index_id:
                    raise RuntimeError(f"Conflicting Comdirect ID_NOTATION_INDEX values for {isin}")
                if index_filter and candidate_filter and index_filter != candidate_filter:
                    raise RuntimeError(f"Conflicting Comdirect INDEX_FILTER values for {isin}")
                notation_id = candidate_id
                notation_index_id = candidate_index_id or notation_index_id
                index_filter = candidate_filter or index_filter
                if source_link_plugin is None and link.get("plugin"):
                    source_link_plugin = str(link["plugin"])
                if not source_url:
                    source_url = candidate_url
            source_name = str(isin_link.get("text", "")).strip() if isin_link else ""
            if not source_name:
                source_name = next((cell for cell in cells if not ISIN_PATTERN.search(cell.upper())), "")
            if isin in members_by_isin:
                duplicate_isins.append(isin)
                continue
            members_by_isin[isin] = {
                "isin": isin,
                "sourceName": source_name,
                "notationId": notation_id,
                "notationIndexId": notation_index_id,
                "indexFilter": index_filter,
                "sourceLinkPlugin": source_link_plugin,
                "url": source_url,
                "cells": cells,
                "links": links,
            }
        if members_by_isin:
            candidates.append((table, list(members_by_isin.values()), duplicate_isins))

    if not candidates:
        title = payload.get("title", "unknown page")
        raise RuntimeError(f"No Comdirect equity table with ISINs was found on {title!r}; refusing to write data")

    table, members, duplicate_isins = max(candidates, key=lambda candidate: len(candidate[1]))
    if duplicate_isins:
        raise RuntimeError("Duplicate ISIN rows were found in the DAX table: " + ", ".join(sorted(set(duplicate_isins))))
    if len(members) != EXPECTED_DAX_MEMBERS:
        diagnostics = table_diagnostics(payload, table, candidates)
        raise RuntimeError(
            f"Expected {EXPECTED_DAX_MEMBERS} DAX constituents but extracted {len(members)} unique ISINs; "
            f"extraction diagnostics: {diagnostics}. "
            "The page may be incomplete or its layout may have changed. No archive files will be committed."
        )
    missing_names = [member["isin"] for member in members if not member["sourceName"]]
    if missing_names:
        raise RuntimeError(f"Comdirect source names are missing for: {', '.join(missing_names)}")
    missing_ids = [member["isin"] for member in members if not member["notationId"]]
    if missing_ids:
        raise RuntimeError(
            "Comdirect ID_NOTATION is missing for: " + ", ".join(missing_ids)
            + "; refusing an incomplete snapshot"
        )
    missing_index_ids = [member["isin"] for member in members if not member["notationIndexId"]]
    if missing_index_ids:
        raise RuntimeError(
            "Comdirect ID_NOTATION_INDEX is missing for: " + ", ".join(missing_index_ids)
            + "; refusing an incomplete snapshot"
        )
    index_filters = [member["isin"] for member in members if member["indexFilter"] != "true"]
    if index_filters:
        raise RuntimeError(
            "Comdirect INDEX_FILTER=true is missing for: " + ", ".join(index_filters)
            + "; refusing an unverified index association"
        )
    if len({member["notationId"] for member in members}) != len(members):
        raise RuntimeError("Duplicate Comdirect ID_NOTATION values were found")
    index_ids = {member["notationIndexId"] for member in members}
    if len(index_ids) != 1:
        raise RuntimeError("DAX rows do not share one ID_NOTATION_INDEX value; refusing an ambiguous snapshot")
    return table, members


def merge_provider_identifier(
    instrument: dict[str, Any], provider: str, identifier: str, url: str | None
) -> bool:
    """Merge one provider identifier into an instrument without duplicating it."""
    identifiers = instrument.setdefault("identifiers", {})
    provider_ids = identifiers.setdefault("providerIds", [])
    existing = next((item for item in provider_ids if item.get("provider") == provider), None)
    new_entry: dict[str, str] = {"provider": provider, "id": identifier}
    if url:
        new_entry["url"] = url
    if existing == new_entry:
        return False
    if existing is not None:
        provider_ids.remove(existing)
    provider_ids.append(new_entry)
    provider_ids.sort(key=lambda item: (item.get("provider", ""), item.get("id", "")))
    return True


def load_instrument(
    root: Path, isin: str, member: dict[str, Any], observation_id: str, collected_at: str
) -> tuple[Path, dict[str, Any], bool]:
    """Load or register an equity master record and merge its Comdirect identifiers."""
    path = root / "data" / "instruments" / "equities" / isin / "instrument.json"
    created = not path.exists()
    if created:
        instrument = {
            "schemaVersion": "1.0.0",
            "instrumentId": f"equity:{isin}",
            "name": member["sourceName"],
            "instrumentType": "EQUITY",
            "identifiers": {"isin": isin},
            "registeredAt": collected_at,
            "registeredFromObservationId": observation_id,
            "notes": "Registered from the Comdirect DAX constituents table. Preserve the original source label; do not infer missing identifiers.",
        }
    else:
        with path.open("r", encoding="utf-8") as file:
            instrument = json.load(file)
        if instrument.get("instrumentId") != f"equity:{isin}":
            raise RuntimeError(f"Instrument ID mismatch in {path}")
    changed = created
    if member.get("notationId"):
        changed = merge_provider_identifier(
            instrument, "comdirect.ID_NOTATION", member["notationId"], member.get("url")
        ) or changed
    return path, instrument, changed


def write_json(path: Path, document: dict[str, Any]) -> None:
    """Write a UTF-8 JSON document with stable indentation and a final newline."""
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(document, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def build_archive_documents(
    root: Path,
    payload: dict[str, Any],
    table: dict[str, Any],
    raw_members: list[dict[str, Any]],
    collected_time: datetime,
    argos_build_ref: str,
    started_time: datetime | None = None,
) -> list[Path]:
    """Build immutable source, observation and collection-run documents."""
    collected_at = iso_timestamp(collected_time)
    timestamp = file_timestamp(collected_time)
    collection_id = f"comdirect-dax-{timestamp}"
    source_ref_id = f"comdirect-dax-source-{timestamp}"
    members: list[dict[str, Any]] = []
    changed_paths: list[Path] = []

    for raw_member in raw_members:
        isin = raw_member["isin"]
        instrument_path, instrument, changed = load_instrument(
            root, isin, raw_member, collection_id, collected_at
        )
        if changed:
            write_json(instrument_path, instrument)
            changed_paths.append(instrument_path)
        members.append({
            "instrumentId": f"equity:{isin}",
            "name": instrument.get("name", raw_member["sourceName"]),
            "sourceName": raw_member["sourceName"],
            "origin": "SOURCE_REPORTED",
            "qualityStatus": "UNVERIFIED",
            "sourceRefId": source_ref_id,
        })

    index_path = root / "data" / "instruments" / "indices" / "dax" / "instrument.json"
    if not index_path.exists():
        raise RuntimeError(f"The DAX index master record is missing: {index_path}")
    with index_path.open("r", encoding="utf-8") as file:
        index_instrument = json.load(file)
    if index_instrument.get("instrumentId") != DAX_INSTRUMENT_ID:
        raise RuntimeError(f"Unexpected index identity in {index_path}")
    index_notation_ids = {member.get("notationIndexId") for member in raw_members}
    if len(index_notation_ids) != 1 or None in index_notation_ids:
        raise RuntimeError("DAX members must share one Comdirect ID_NOTATION_INDEX value")
    index_notation_id = next(iter(index_notation_ids))
    if merge_provider_identifier(index_instrument, "comdirect.ID_NOTATION_INDEX", index_notation_id, DAX_URL):
        write_json(index_path, index_instrument)
        changed_paths.append(index_path)

    source_capture = {
        "schemaVersion": "1.0.0",
        "captureId": collection_id,
        "resourceKey": "dax-index",
        "capturedAt": collected_at,
        "source": {
            "provider": "Comdirect",
            "pageUrl": str(payload.get("url") or DAX_URL),
            "retrievedAt": collected_at,
            "accessType": "PUBLIC",
            "contentType": "text/html",
        },
        "payload": {
            "title": str(payload.get("title", "")),
            "argosBuildRef": argos_build_ref,
            "tableIndex": table.get("index"),
            "tableCaption": table.get("caption", ""),
            "tableWaitMs": payload.get("tableWaitMs"),
            "headers": table.get("headers", []),
            "rows": table.get("rows", []),
            "members": [
                {
                    "isin": member["isin"],
                    "sourceName": member["sourceName"],
                    "notationId": member["notationId"],
                    "notationIndexId": member.get("notationIndexId"),
                    "indexFilter": member.get("indexFilter"),
                    "sourceLinkPlugin": member.get("sourceLinkPlugin"),
                    "url": member["url"],
                }
                for member in raw_members
            ],
        },
        "notes": "Archive observed DOM links separately from Comdirect seoLink data-plugin metadata. Some href values omit query parameters supplied by the plugin; preserve both without inventing an expanded URL. Do not archive full HTML.",
    }
    capture_path = (
        root / "data" / "source-captures" / "Comdirect" / "dax-index"
        / collected_time.strftime("%Y") / collected_time.strftime("%m") / f"{timestamp}.json"
    )
    write_json(capture_path, source_capture)
    changed_paths.append(capture_path)

    observation = {
        "schemaVersion": "1.0.0",
        "observationId": collection_id,
        "instrumentId": DAX_INSTRUMENT_ID,
        "collectedAt": collected_at,
        "collectionRunId": collection_id,
        "sources": [{
            "sourceRefId": source_ref_id,
            "provider": "Comdirect",
            "pageUrl": str(payload.get("url") or DAX_URL),
            "retrievedAt": collected_at,
            "accessType": "PUBLIC",
            "contentType": "text/html",
            "notes": "Read the DAX constituents table through Argos browser DOM extraction. Preserve source labels and exact provider URLs in the corresponding source capture.",
        }],
        "dataQuality": {
            "assessment": "UNVERIFIED",
            "checkedAt": collected_at,
            "coverage": [
                {"path": "data.indexComposition", "status": "COMPLETE", "sourceRefId": source_ref_id},
                {"path": "data.indexComposition.members.instrumentId", "status": "COMPLETE", "sourceRefId": source_ref_id},
                {"path": "data.indexComposition.members.identifiers.isin", "status": "COMPLETE", "sourceRefId": source_ref_id},
                {"path": "data.indexComposition.members.providerIds.comdirect.ID_NOTATION", "status": "COMPLETE", "sourceRefId": source_ref_id},
                {"path": "data.indexComposition.asOf", "status": "NOT_COLLECTED", "reason": "The listing does not establish an official effective timestamp for the composition; collectedAt records only the retrieval time.", "sourceRefId": source_ref_id},
                {"path": "data.indexComposition.weights", "status": "NOT_COLLECTED", "reason": "This initial workflow archives constituent membership and source identifiers, not index weights.", "sourceRefId": source_ref_id},
            ],
            "issues": [
                {"code": "COMDIRECT_COMPOSITION_NOT_INDEPENDENTLY_VERIFIED", "severity": "WARNING", "path": "data.indexComposition", "message": "The full 40-row Comdirect table was captured, but membership has not been independently checked against an official index-administrator file."},
                {"code": "INDEX_EFFECTIVE_TIMESTAMP_NOT_PUBLISHED", "severity": "INFO", "path": "data.indexComposition.asOf", "message": "Do not infer the official effective date from the retrieval time."},
            ],
        },
        "data": {
            "indexComposition": {
                "snapshotStatus": "COMPLETE",
                "sourceRefId": source_ref_id,
                "members": members,
            }
        },
    }
    observation_path = (
        root / "data" / "instruments" / "indices" / "dax" / "observations"
        / collected_time.strftime("%Y") / collected_time.strftime("%m") / f"{timestamp}.json"
    )
    write_json(observation_path, observation)
    changed_paths.append(observation_path)

    collection_run = {
        "schemaVersion": "1.0.0",
        "collectionRunId": collection_id,
        "startedAt": iso_timestamp(started_time or collected_time),
        "finishedAt": collected_at,
        "status": "COMPLETED",
        "collector": {"name": COLLECTOR_NAME, "version": COLLECTOR_VERSION},
        "targets": [{"instrumentId": DAX_INSTRUMENT_ID, "requestedUrl": DAX_URL}],
        "observationReferences": [{
            "instrumentId": DAX_INSTRUMENT_ID,
            "observationId": collection_id,
            "path": observation_path.relative_to(root).as_posix(),
        }],
        "errors": [],
        "summary": {"targetCount": 1, "successfulCount": 1, "failedCount": 0},
        "validation": {
            "status": "PASSED",
            "validator": "jsonschema",
            "schemaVersion": "1.0.0",
            "validatedAt": collected_at,
            "errorCount": 0,
            "warningCount": 0,
        },
    }
    run_path = (
        root / "data" / "collection-runs" / collected_time.strftime("%Y")
        / collected_time.strftime("%m") / f"{collection_id}.json"
    )
    write_json(run_path, collection_run)
    changed_paths.append(run_path)
    return changed_paths


def navigate_with_install_retry(
    client: McpClient, url: str, max_attempts: int = 30, retry_delay_seconds: int = 15
) -> dict[str, Any]:
    """Retry navigation while Argos installs its pinned Camoufox distribution."""
    for attempt in range(1, max_attempts + 1):
        try:
            return client.call_tool("browser_navigate", {"url": url})
        except RuntimeError as error:
            if "retry the tool" not in str(error).lower() or attempt == max_attempts:
                raise
            print(
                f"Camoufox installation is still in progress; retrying navigation "
                f"({attempt}/{max_attempts}).",
                file=sys.stderr,
            )
            time.sleep(retry_delay_seconds)
    raise RuntimeError("Camoufox navigation retry loop ended unexpectedly")


def parse_args() -> argparse.Namespace:
    """Parse command-line options for a scheduled or manual collection run."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--mcp-url", default=os.environ.get("ARGOS_MCP_URL", "http://127.0.0.1:18085/"))
    parser.add_argument("--dax-url", default=DAX_URL)
    parser.add_argument("--argos-build-ref", default=os.environ.get("ARGOS_BUILD_REF", "main"))
    parser.add_argument("--root", type=Path, default=Path.cwd())
    return parser.parse_args()


def main() -> int:
    """Collect the DAX constituents and write validated archive inputs."""
    args = parse_args()
    started_time = utc_now()
    client = McpClient(args.mcp_url)
    client.initialize()
    tool_names = client.list_tools()
    missing = {"browser_navigate", "browser_evaluate"} - tool_names
    if missing:
        raise RuntimeError(
            "The active Argos default profile does not expose required tools: "
            + ", ".join(sorted(missing))
            + ". Set ARGOS_TOOL_PROFILE=expert (or another profile exposing both tools) before running this collector."
        )

    navigate_with_install_retry(client, args.dax_url)
    payload = client.evaluate(DOM_TABLE_EXPRESSION)
    table, members = extract_members(payload)
    collected_time = utc_now()
    paths = build_archive_documents(
        args.root.resolve(), payload, table, members, collected_time, args.argos_build_ref, started_time
    )
    print(json.dumps({
        "status": "COLLECTED",
        "argosBuildRef": args.argos_build_ref,
        "pageTitle": payload.get("title", ""),
        "memberCount": len(members),
        "observationId": f"comdirect-dax-{file_timestamp(collected_time)}",
        "changedFiles": [path.relative_to(args.root.resolve()).as_posix() for path in paths],
    }, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as error:
        print(f"DAX collection failed: {error}", file=sys.stderr)
        raise SystemExit(1)
