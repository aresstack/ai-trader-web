package com.aresstack.aitrader.adapter.sec;

import com.aresstack.aitrader.application.context.ArticleReader;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Synthetic documents in the layout of EDGAR's archive; company and content are invented. */
class SecFilingTextTest {
    private static final String FOLDER = "https://www.sec.gov/Archives/edgar/data/999001/000099900126000012/";
    private final Map<String, String> pages = new LinkedHashMap<>();
    private final List<String> requested = new ArrayList<>();
    private final SecFilingText reader = new SecFilingText(address -> {
        requested.add(address.toString());
        String body = pages.get(address.toString());
        return body == null ? new SecHttp.Response(404, "") : new SecHttp.Response(200, body);
    });

    @Test void readsTheReportAndItsPressRelease() {
        pages.put(FOLDER + "demo-8k.htm", "<html><head><title>8-K</title><style>p{}</style></head><body><ix:header><ix:hidden>x</ix:hidden></ix:header>"
                + "<p>Item 2.02 Results of Operations</p><div>On December 28, Demo Corp issued a press release &amp; furnished it as Exhibit&nbsp;99.1.</div></body></html>");
        pages.put(FOLDER + "index.json", "{\"directory\":{\"item\":[{\"name\":\"demo-8k.htm\"},{\"name\":\"demo-ex991.htm\"},"
                + "{\"name\":\"R1.htm\"},{\"name\":\"../evil-ex99.htm\"},{\"name\":\"demo-ex991.jpg\"}]}}");
        pages.put(FOLDER + "demo-ex991.htm", "<html><body><table><tr><td>Revenue</td><td>12.3</td></tr></table><p>Demo Corp lowers outlook.</p></body></html>");

        ArticleReader.Article article = reader.read(FOLDER + "demo-8k.htm");

        assertTrue(article.text().startsWith("Item 2.02 Results of Operations\nOn December 28, Demo Corp issued a press release & furnished it as Exhibit 99.1."), article.text());
        assertTrue(article.text().contains("--- Anlage demo-ex991.htm ---\nRevenue 12.3\nDemo Corp lowers outlook."), article.text());
        assertEquals(3, requested.size());
        assertFalse(article.note().contains("Keine Pressemitteilung"));
    }

    @Test void aReportWithoutAttachmentSaysSoAndOtherAddressesAreRefused() {
        pages.put(FOLDER + "demo-10q.htm", "<p>Quarterly report</p>");
        pages.put(FOLDER + "index.json", "{\"directory\":{\"item\":[{\"name\":\"demo-10q.htm\"}]}}");
        assertTrue(reader.read(FOLDER + "demo-10q.htm").note().contains("Keine Pressemitteilung"));
        assertTrue(SecFilingText.reads(FOLDER + "demo-10q.htm"));
        assertFalse(SecFilingText.reads("https://www.sec.gov.example.com/Archives/edgar/data/1/000099900126000012/a.htm"));
        assertThrows(IllegalStateException.class, () -> reader.read("https://example.com/a.htm"));
    }
}
