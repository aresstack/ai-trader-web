#!/usr/bin/env python3
"""Build the bundled index seed from the published data of the stock repository.

The seed holds the newest real Comdirect collection (index catalog and one member snapshot per
index) so that a fresh installation shows the market overview at once; the application refreshes
it in the background when it is older than its freshness limit.

Usage: build_index_seed.py <stock-repo-root> <output .json.gz>
"""

import gzip
import json
import re
import sys
from pathlib import Path

ISIN_SUFFIX = re.compile(r"([A-Z]{2}[A-Z0-9]{9}[0-9])$")


def index_isin(url: str) -> str:
    match = ISIN_SUFFIX.search(url.rstrip("/").rsplit("/", 1)[-1].upper())
    if not match:
        raise ValueError("No ISIN in index URL " + url)
    return match.group(1)


def main() -> int:
    root, output = Path(sys.argv[1]), Path(sys.argv[2])
    assets = root / "docs" / "assets"
    catalog = json.loads((assets / "index-catalog.json").read_text(encoding="utf-8"))
    indexes = []
    for index in catalog["indexes"]:
        indexes.append({
            "isin": index_isin(index["url"]),
            "name": index["name"],
            "url": index["url"],
            "region": index.get("region"),
            "constituentCount": index.get("constituentCount"),
            "notationId": index.get("notationId"),
            "filters": [{"kind": f["kind"], "value": f["value"], "label": f.get("label")} for f in index.get("matchedFilters", [])],
        })
    compositions = []
    for file in sorted((assets / "index-memberships").glob("*.json")):
        snapshot = json.loads(file.read_text(encoding="utf-8"))
        compositions.append({
            "index": snapshot["index"],
            "indexName": snapshot.get("indexName"),
            "collectedAt": snapshot["collectedAt"],
            "membershipStatus": snapshot["membershipStatus"],
            "expectedCount": snapshot.get("expectedCount"),
            "error": snapshot.get("error"),
            "members": [[m["isin"], m.get("name"), m.get("notationId"), m.get("notationIndexId")] for m in snapshot.get("members", [])],
        })
    seed = {
        "schemaVersion": 1,
        "origin": "Comdirect Informer, öffentlich erhoben vom Stock-Projekt",
        "catalog": {
            "collectedAt": catalog["collectedAt"],
            "source": catalog.get("sourceProvider", "Comdirect"),
            "sourceUrl": catalog.get("sourceUrl", ""),
            "indexes": indexes,
        },
        "compositions": compositions,
    }
    output.parent.mkdir(parents=True, exist_ok=True)
    with gzip.open(output, "wt", encoding="utf-8") as stream:
        json.dump(seed, stream, ensure_ascii=False, separators=(",", ":"))
    print(f"{len(indexes)} indexes, {len(compositions)} compositions, catalog {catalog['collectedAt']} -> {output}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
