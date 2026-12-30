package com.aresstack.aitrader.adapter.comdirect.informer;

import com.aresstack.aitrader.application.company.AnalystLists;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Arrows and dots a page shows instead of words; how it names them is not known for certain. */
class PageSignsTest {
    private static String sign(String inner) {
        Element cell = Jsoup.parse("<table><tr>" + (inner.startsWith("<td") ? inner : "<td>" + inner + "</td>") + "</tr></table>").selectFirst("td");
        return PageSigns.sign(cell);
    }

    @Test void theNameOfAPictureTellsTheDirection() {
        for (String up : List.of("<svg><use xlink:href=\"/i.svg#cd_arrow-up-16\"></use></svg>", "<img src=\"/img/pfeil_hoch.gif\">", "<i class=\"icon icon-trendUp\"></i>",
                "<span class=\"sprite\" title=\"Kaufen\"></span>", "<span style=\"background-image: url('/img/arrow-green.png')\"></span>", "▲", "<td class=\"arrow--up\"></td>")) {
            assertEquals(AnalystLists.UP, sign(up), up);
        }
        for (String level : List.of("<svg><use href=\"#arrow-right\"></use></svg>", "<img alt=\"seitwärts\" src=\"/x/1.gif\">", "<i class=\"trend trend--neutral\"></i>", "→")) {
            assertEquals(AnalystLists.LEVEL, sign(level), level);
        }
        for (String down : List.of("<svg><use href=\"#arrow-down\"></use></svg>", "<img src=\"/img/pfeil-runter.png?v=3\">", "<i data-trend=\"negativ\"></i>", "▼")) {
            assertEquals(AnalystLists.DOWN, sign(down), down);
        }
    }

    @Test void whatIsNotClearStaysEmpty() {
        assertEquals("", sign("<svg><use href=\"#cd_dot-16\"></use></svg>"));
        assertEquals("", sign("<td class=\"text-right\"></td>"), "a cell aligned to the right shows no direction");
        assertEquals("", sign("<i class=\"arrow-up\"></i><i class=\"arrow-down\"></i>"), "two directions are none");
        assertEquals("unverändert", sign("unverändert"), "words stay words");
    }

    @Test void theArrowCountsMoreThanItsColour() {
        assertEquals(AnalystLists.UP, sign("<i class=\"arrow-up red\"></i>"));
        assertEquals(AnalystLists.LEVEL, sign("<i class=\"arrow-right green\"></i>"));
    }

    @Test void theLogLearnsHowThePageNamesThem() {
        Element table = Jsoup.parse("<table><thead><tr><th>Datum</th><th>Trend</th></tr></thead><tbody><tr><td>1</td><td><svg><use href=\"#cd_arrow-up-16\"></use></svg></td></tr>"
                + "<tr><td>2</td><td><svg><use href=\"#cd_arrow-up-16\"></use></svg></td></tr><tr><td>3</td><td><svg><use href=\"#cd_dot\"></use></svg></td></tr></tbody></table>").selectFirst("table");
        assertEquals(List.of("2× svg use[cd_arrow-up-16] = ▲", "1× svg use[cd_dot] = nicht erkannt"), PageSigns.describe(table));
    }
}
