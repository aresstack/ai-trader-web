import unittest

from scripts.collect_index_catalog import extract_catalog, parse_index_id


class CollectIndexCatalogTest(unittest.TestCase):
    def test_extracts_index_links_from_actual_comdirect_rows(self):
        payload = {
            "rows": [
                {
                    "header": False,
                    "cells": ["", "Deutschland", "DAX Performance-Index", "40", "Realtime", "25.668,55"],
                    "links": [{
                        "text": "DAX Performance-Index",
                        "href": "https://www.comdirect.de/inf/indizes/werte/dax-index-DE0008469008",
                        "plugin": "{seoLink:{raw:{'ID_NOTATION':['20735']}}}",
                    }],
                },
                {
                    "header": False,
                    "cells": ["", "Deutschland", "TecDAX", "30", "Realtime", "4.107,22"],
                    "links": [{
                        "text": "TecDAX",
                        "href": "https://www.comdirect.de/inf/indizes/werte/DE0007203275",
                        "plugin": None,
                    }],
                },
                {
                    "header": False,
                    "cells": ["", "--", "DAX FUTURE", "--"],
                    "links": [{
                        "text": "DAX FUTURE",
                        "href": "https://www.comdirect.de/inf/futures/detail/chart.html?ID_NOTATION=426137",
                        "plugin": None,
                    }],
                },
            ]
        }
        indexes = extract_catalog(payload, {"kind": "region", "value": "de", "label": "Deutschland"})
        self.assertEqual(2, len(indexes))
        self.assertEqual("DAX Performance-Index", indexes[0]["name"])
        self.assertEqual(40, indexes[0]["constituentCount"])
        self.assertEqual("20735", indexes[0]["notationId"])
        self.assertEqual("TecDAX", indexes[1]["name"])
        self.assertEqual("https://www.comdirect.de/inf/indizes/werte/DE0007203275", indexes[1]["url"])

    def test_preserves_index_link_without_provider_identifier(self):
        payload = {
            "rows": [{
                "header": False,
                "cells": ["", "Deutschland", "TecDAX", "30"],
                "links": [{
                    "text": "TecDAX",
                    "href": "https://www.comdirect.de/inf/indizes/werte/DE0007203275",
                    "plugin": None,
                }],
            }]
        }
        index = extract_catalog(payload, {"kind": "region", "value": "de", "label": "Deutschland"})[0]
        self.assertIsNone(index["notationId"])
        self.assertEqual("TecDAX", index["name"])

    def test_parses_provider_identifier_without_rewriting_source_link(self):
        plugin = "{seoLink:{raw:{'ID_NOTATION':['20735']}}}"
        self.assertEqual("20735", parse_index_id(plugin))
        self.assertIsNone(parse_index_id(""))

    def test_allows_a_filter_with_no_matching_index_rows(self):
        self.assertEqual([], extract_catalog({"rows": []}, {"kind": "sector", "value": "bio", "label": "Biotechnologie"}))


if __name__ == "__main__":
    unittest.main()
