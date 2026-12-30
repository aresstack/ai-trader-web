#!/usr/bin/env python3
"""Build the list of well-known instruments behind the instrument search.

The broker's search returns bare numbers without saying how well they fit, and often leaves out what
everybody means ("DAX", "Apple"). The application therefore knows the names itself: every index of the
bundled index data with all its members, the tickers of a public list and the everyday names of
curated.tsv. Prices and details still come from the broker, asked by the ISIN.

Usage: build_known_instruments.py <index-seed.json.gz> <indices_data.py of pytickersymbols> <output .tsv>

The ticker list is the package pytickersymbols (MIT licence, see LICENSE-pytickersymbols). Its data file is
read as a literal and never executed.
"""

import ast
import gzip
import json
import re
import sys
import unicodedata
from collections import OrderedDict
from pathlib import Path

HERE = Path(__file__).resolve().parent

# How well known the members of an index are. Members of several indexes count by the best of them.
MEMBER_RANK = {
    "DE0008469008": 90,  # DAX
    "US2605661048": 88,  # Dow Jones Industrial Average
    "US6311011026": 85,  # Nasdaq-100
    "US78380F1021": 84,  # S&P 100
    "EU0009658145": 82,  # Euro Stoxx 50
    "EU0009658160": 80,  # Stoxx Europe 50
    "DE0008467416": 78,  # MDAX
    "DE0007203275": 77,  # TecDAX
    "US6488151084": 75,  # S&P 500
    "DE0009653386": 72,  # SDAX
    "CH0009980894": 70,  # SMI
    "AT0000999982": 66,  # ATX
    "FR0003500008": 66,  # CAC 40
    "NL0000000107": 64,  # AEX
    "DE000SLA1748": 62,  # Cboe UK 100
    "DE000SLA2QL2": 60,  # Cboe Italy 40
    "ES0SI0000005": 60,  # IBEX 35
    "DE0008469602": 55,  # CDAX
    "DE0007203325": 54,  # Prime All Share
    "BE0389555039": 52,  # BEL 20
    "NO0000000021": 52,  # OBX
    "HK0000004322": 52,  # Hang Seng
    "JP9010C00002": 50,  # Nikkei 225
    "PTING0200002": 46,  # PSI 20
    "XC0009694271": 34,  # Nasdaq Composite
    "XC0009695252": 32,  # TSX
}
OTHER_MEMBER = 28
OTHER_INDEX = 40
CURATED_WITHOUT_INDEX = 45
# A depositary receipt stands behind the share itself.
RECEIPT_RANK = 60

# Entries of the ticker list that name another company or a ticker nobody uses.
WRONG_NAME = {"NL0000226223", "GB00B1WY2338"}
WRONG_TICKER = {"DE0005313506", "DE0005800601", "DE0007276503", "US02079K1079", "DE0007664005"}

# Security descriptions such as "DL-,01", "EO 0,25", "SP.ADR/4", "CL.A" or "-,0001" and what follows them.
NOMINAL = re.compile(r"(?:\s+|(?<=\w)\.)(?:(?:SP\.?\s?)?AD[RS]\.?\s?/.*|SP\.?\s?AD[RS]\b.*|CL\.?\s?[A-C]\b.*|-?,\d+.*"
                     r"|(?:DL|EO|LS|SF|SK|NK|DK|HD|YC|YN|CD|AD|ZL|RC|KC|UF|TN|IS|CLS)\s?[-.,]?\s?[-.,]?\d.*)$", re.I)
# What the index data says about the calculation of an index, often cut off in the middle.
CALCULATION = re.compile(r"\s*(?:\((?:GBP|EUR|USD|net|total|price|return|soci)\w*\b.*|\($|\bINDEX\s*\(.*|\s+INDEX$|,rth$"
                         r"|\s+Per(?:f(?:o\w*)?)?(?:-\w*)?$|(?<=\s)IND$)", re.I)
ENDINGS = re.compile(r"\s+(?:O\.\s?N\.?|O\.?N\.|ON|NA|INH|NAM|NOM|REG|NEW|VZO|NK\d+|-)$", re.I)
KEPT_SHORT = {"INC": "Inc", "INC.": "Inc.", "CORP": "Corp", "CORP.": "Corp.", "LTD": "Ltd", "LTD.": "Ltd.", "CO": "Co", "CO.": "Co.",
              "THE": "The", "AND": "and", "OF": "of", "PLC": "plc", "GRP": "Group", "HLDG": "Holding"}
LEGAL = {"ag", "se", "kgaa", "inc", "corp", "corporation", "co", "company", "ltd", "limited", "plc", "nv", "sa", "spa", "asa", "ab",
         "oyj", "group", "holding", "holdings", "the", "a", "b", "c", "n", "v", "s", "p", "adr"}


def fold(text: str) -> str:
    """Lower case, umlauts written out, no accents, every separator a blank; the application folds the same way."""
    text = text.lower()
    for umlaut, plain in (("ä", "ae"), ("ö", "oe"), ("ü", "ue"), ("ß", "ss"), ("ø", "o"), ("æ", "ae"), ("å", "a"), ("ł", "l")):
        text = text.replace(umlaut, plain)
    text = "".join(c for c in unicodedata.normalize("NFD", text) if not unicodedata.combining(c))
    return " ".join(re.sub(r"[^a-z0-9]+", " ", text).split())


def core(text: str) -> str:
    """The folded name without legal form and share class at its end."""
    words = fold(text).split()
    while len(words) > 1 and words[-1] in LEGAL:
        words.pop()
    return "".join(words)


def valid_isin(isin: str) -> bool:
    if not re.fullmatch(r"[A-Z]{2}[A-Z0-9]{9}[0-9]", isin):
        return False
    digits = "".join(str(int(c, 36)) for c in isin)
    total = 0
    for i, c in enumerate(reversed(digits)):
        d = int(c) * (2 if i % 2 else 1)
        total += d - 9 if d > 9 else d
    return total % 10 == 0


def clean(name: str) -> str:
    """A security description turned back into a readable company name."""
    name = re.sub(r"\s*\.\.$", "", " ".join(name.split()))
    name = NOMINAL.sub("", name)
    while True:
        shorter = ENDINGS.sub("", name)
        if shorter == name:
            break
        name = shorter
    letters = [c for c in name if c.isalpha()]
    if letters and sum(c.isupper() for c in letters) > 0.8 * len(letters) and len(letters) > 4:
        words = []
        for word in name.split(" "):
            if word in KEPT_SHORT:
                words.append(KEPT_SHORT[word])
            elif len(re.sub(r"[^A-Za-z]", "", word)) > 3:
                words.append("-".join(part.capitalize() if len(part) > 2 else part for part in word.split("-")))
            else:
                words.append(word)
        name = " ".join(words)
    return name.strip()


def clean_index(name: str) -> str:
    """An index name without the notes on its calculation."""
    shorter = CALCULATION.sub("", re.sub(r"\s*\.\.$", "", " ".join(name.split()))).strip()
    return clean(shorter or name)


def readable(name: str) -> int:
    """Sort key: the smaller the nicer. Cut-off names and security descriptions come last."""
    shouting = name.upper() == name and len(name) > 5
    return (4 if name.endswith("..") else 0) + (2 if shouting or NOMINAL.search(name) or ENDINGS.search(name) else 0)


def read_curated(path: Path):
    entries = OrderedDict()
    for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
        if not line.strip() or line.startswith("#"):
            continue
        parts = line.split("\t")
        if len(parts) != 5:
            raise ValueError(f"{path.name}:{number}: 5 columns expected, {len(parts)} found")
        isin, kind, rank, name, others = (part.strip() for part in parts)
        if not valid_isin(isin):
            raise ValueError(f"{path.name}:{number}: {isin} is no valid ISIN")
        if isin in entries:
            raise ValueError(f"{path.name}:{number}: {isin} is listed twice")
        entries[isin] = {"kind": kind or "Aktie", "rank": int(rank) if rank else None, "name": name,
                         "others": [other.strip() for other in others.split("|") if other.strip()]}
    return entries


def read_tickers(path: Path):
    """ISIN to (name, home ticker) of the public ticker list."""
    data = None
    for node in ast.parse(path.read_text(encoding="utf-8")).body:
        if isinstance(node, ast.Assign) and getattr(node.targets[0], "id", "") == "INDICES":
            data = ast.literal_eval(node.value)
    if data is None:
        raise ValueError("No INDICES in " + str(path))
    found = {}
    for index in data.values():
        for company in index["companies"]:
            symbol = company.get("symbol") or ""
            home = symbol if symbol.endswith((".A", ".B")) else symbol.split(".")[0]
            for isin in company.get("isins") or []:
                found.setdefault(isin, (re.sub(r"\s*\(.*\)$", "", company["name"]), home))
    return found


def main() -> int:
    seed = json.loads(gzip.decompress(Path(sys.argv[1]).read_bytes()))
    tickers = read_tickers(Path(sys.argv[2]))
    curated = read_curated(HERE / "curated.tsv")
    names, member_of = OrderedDict(), {}
    for composition in seed["compositions"]:
        for isin, name, *_ in composition["members"]:
            if not name or not valid_isin(isin):
                continue
            names.setdefault(isin, [])
            if name not in names[isin]:
                names[isin].append(name)
            member_of.setdefault(isin, set()).add(composition["index"])

    entries = []

    def add(isin, kind, rank, name, others, order):
        kept, seen = [], {fold(name)}
        for other in others:
            if other and fold(other) and fold(other) not in seen:
                seen.add(fold(other))
                kept.append(other)
        if any("\t" in value or "|" in value for value in [name, *kept]):
            raise ValueError("Separator inside a name of " + isin)
        entries.append((-rank, order, name.lower(), isin, "\t".join((isin, kind, str(rank), name, "|".join(kept)))))

    order = {isin: number for number, isin in enumerate(curated)}
    late = len(order)
    indexes = {index["isin"]: index["name"] for index in seed["catalog"]["indexes"]}
    for isin, name in indexes.items():
        entry = curated.get(isin, {})
        add(isin, "Index", entry.get("rank") or OTHER_INDEX, entry.get("name") or clean_index(name), entry.get("others", []) + [clean_index(name)],
            order.get(isin, late))
    for isin, known in names.items():
        if isin in indexes:
            continue
        entry = curated.get(isin, {})
        nicest = sorted(known, key=lambda value: (readable(value), known.index(value)))
        rank = max(MEMBER_RANK.get(index, OTHER_MEMBER) for index in member_of[isin])
        receipt = any(re.search(r"\bAD[RS]\b", value) for value in known)
        if receipt:
            rank = min(rank, RECEIPT_RANK)
        others = list(entry.get("others", []))
        listed = tickers.get(isin)
        name = entry.get("name") or clean(nicest[0])
        if listed:
            # The list names one ticker for all share classes of a company; the ones written by hand are exact.
            if listed[1] and not others and isin not in WRONG_TICKER:
                others.append(listed[1])
            if isin not in WRONG_NAME:
                others.append(listed[0])
                if not entry.get("name") and nicest[0].endswith(".."):
                    name = listed[0]
        others += [clean(value) for value in nicest]
        add(isin, "Aktie", entry.get("rank") or rank, name, others, order.get(isin, late))
    for isin, entry in curated.items():
        if isin in indexes or isin in names:
            continue
        others = list(entry["others"])
        if isin in tickers and tickers[isin][1]:
            others.append(tickers[isin][1])
        add(isin, entry["kind"], entry["rank"] or CURATED_WITHOUT_INDEX, entry["name"], others, order[isin])
        print("not in the index data:", isin, entry["name"], file=sys.stderr)

    entries.sort()
    header = [
        "# Well-known instruments the search finds by their everyday names, best known first.",
        "# Built by tools/known-instruments/build_known_instruments.py; do not edit, change curated.tsv there instead.",
        "# ISIN <tab> kind <tab> rank <tab> name <tab> other names, tickers and former names, separated by |",
        "# Tickers partly from pytickersymbols, MIT License, Copyright (c) 2023 portfolio+ (tools/known-instruments/LICENSE-pytickersymbols).",
    ]
    Path(sys.argv[3]).write_text("\n".join(header + [entry[-1] for entry in entries]) + "\n", encoding="utf-8")
    print(len(entries), "instruments,", sum(1 for entry in entries if entry[-1].split("\t")[4]), "with further names", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
