package com.aresstack.aitrader.adapter.comdirect.informer;

import com.aresstack.aitrader.application.port.IndexCatalogPort;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.MarketIndex;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The Python collectors run through the Java bridge against a scripted browser that answers
 * with Comdirect-shaped DOM payloads: catalog walk over filters, paginated member pages with
 * seoLink metadata, completeness classification and composition comparison.
 */
class InformerBridgeTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String DAX_URL = "https://www.comdirect.de/inf/indizes/werte/dax-index-DE0008469008";

    /** Answers navigate/evaluate from a script keyed by the current URL and the expression kind. */
    static final class ScriptedBrowser implements BrowserBridge {
        final List<String> visited = new ArrayList<>();
        String current = "";

        @Override public void navigate(String url) {
            visited.add(url);
            current = url;
        }

        @Override public String evaluate(String expression) {
            try {
                if (expression.contains("findRows")) return JSON.writeValueAsString(membersPayload(expression));
                return JSON.writeValueAsString(catalogPayload());
            } catch (Exception failure) {
                throw new IllegalStateException(failure);
            }
        }

        private ObjectNode catalogPayload() {
            ObjectNode payload = JSON.createObjectNode().put("url", current).put("title", "Indizes").put("tableWaitMs", 10);
            ArrayNode filters = payload.putArray("filters");
            ObjectNode region = filters.addObject().put("id", "region").put("name", "REGION").put("selectedValue", "");
            region.putArray("options").addObject().put("label", "Deutschland").put("value", "de");
            ObjectNode sector = filters.addObject().put("id", "branche").put("name", "BRANCH").put("selectedValue", "");
            sector.putArray("options").addObject().put("label", "Banken").put("value", "bank");
            ArrayNode rows = payload.putArray("rows");
            if (current.contains("TYPE=branch")) {
                row(rows, "Deutschland", "DAXsector Banks", "7", "https://www.comdirect.de/inf/indizes/werte/DE0009660183", null);
            } else {
                row(rows, "Deutschland", "DAX Performance-Index", "40", DAX_URL, "{seoLink:{raw:{'ID_NOTATION':['20735']}}}");
                row(rows, "Deutschland", "TecDAX", "30", "https://www.comdirect.de/inf/indizes/werte/DE0007203275", null);
                row(rows, "Deutschland", "MDAX", "50", "https://www.comdirect.de/inf/indizes/werte/DE0008467416", null);
                row(rows, "Deutschland", "SDAX", "70", "https://www.comdirect.de/inf/indizes/werte/DE0009653386", null);
                row(rows, "--", "DAX FUTURE", "--", "https://www.comdirect.de/inf/futures/detail/chart.html?ID_NOTATION=426137", null);
            }
            return payload;
        }

        private static void row(ArrayNode rows, String region, String name, String count, String href, String plugin) {
            ObjectNode row = rows.addObject().put("header", false);
            ArrayNode cells = row.putArray("cells");
            for (String cell : new String[] {"", region, name, count, "Realtime", "1,00"}) cells.add(cell);
            ObjectNode link = row.putArray("links").addObject().put("text", name).put("href", href).put("rawHref", href);
            if (plugin != null) link.put("plugin", plugin);
            else link.putNull("plugin");
        }

        /** Forty DAX members over two pagination pages of 25 and 15 rows, read in chunks. */
        private ObjectNode membersPayload(String expression) {
            int offset = Integer.parseInt(expression.replaceAll("(?s).*const offset = (\\d+);.*", "$1"));
            int limit = Integer.parseInt(expression.replaceAll("(?s).*const limit = (\\d+);.*", "$1"));
            boolean secondPage = current.contains("OFFSET=25");
            int first = secondPage ? 25 : 0;
            int count = secondPage ? 15 : 25;
            ObjectNode payload = JSON.createObjectNode().put("url", current).put("title", "DAX").put("rowCount", count)
                    .put("tableFound", true);
            if (secondPage) payload.putNull("nextPage");
            else payload.put("nextPage", "/inf/indizes/detail/werte/standard.html?ISIN=DE0008469008&OFFSET=25");
            ArrayNode rows = payload.putArray("rows");
            for (int i = offset; i < Math.min(count, offset + limit); i++) {
                int number = first + i + 1;
                String isin = String.format("DE%010d", number);
                ObjectNode row = rows.addObject();
                ArrayNode cells = row.putArray("cells");
                cells.add("").add("Example Company " + number).add("42,00");
                row.putArray("links").addObject().put("text", "Example Company " + number)
                        .put("href", "https://www.comdirect.de/inf/aktien/" + isin)
                        .put("plugin", "{seoLink:{raw:{'ID_NOTATION':['" + (24000 + number) + "'],'ID_NOTATION_INDEX':['20735'],'INDEX_FILTER':['true']}}}");
            }
            return payload;
        }
    }

    @Test void collectsCatalogMembersAndChangesThroughThePythonPipeline(@TempDir Path directory) {
        ScriptedBrowser browser = new ScriptedBrowser();
        List<String> progress = new ArrayList<>();
        try (InformerCollector collector = new InformerCollector(directory.resolve("python"), () -> browser)) {
            IndexCatalog catalog = collector.collectCatalog((step, total, label, collected) -> progress.add(step + "/" + total + " " + label));
            assertEquals(5, catalog.indexes().size(), "four region indexes, one sector index, no future");
            MarketIndex dax = catalog.byIsin("DE0008469008").orElseThrow();
            assertEquals("DAX Performance-Index", dax.name());
            assertEquals(40, dax.constituentCount());
            assertEquals("20735", dax.notationId());
            assertEquals(List.of("Deutschland"), dax.regions());
            assertEquals(List.of("Banken"), catalog.byIsin("DE0009660183").orElseThrow().sectors());
            assertEquals(List.of("1/2 Deutschland", "2/2 Banken"), progress);
            assertTrue(browser.visited.get(1).contains("REGION=de") && browser.visited.get(1).contains("TYPE=region"));

            IndexComposition composition = collector.collectMembers(dax);
            assertEquals(IndexComposition.Status.COMPLETE, composition.status());
            assertEquals(40, composition.members().size(), "all 40 DAX members across both pages");
            assertEquals(40, composition.expectedCount());
            IndexMember first = composition.members().get(0);
            assertEquals("DE0000000001", first.isin());
            assertEquals("Example Company 1", first.name());
            assertEquals("24001", first.notationId());
            assertEquals("20735", first.notationIndexId());
            assertEquals("https://www.comdirect.de/inf/aktien/DE0000000001", first.sourceUrl());
            assertEquals(40, composition.members().stream().map(IndexMember::isin).distinct().count(), "no duplicates");
            assertTrue(browser.visited.stream().anyMatch(url -> url.contains("OFFSET=25")), "pagination link followed");

            List<IndexMember> fewer = new ArrayList<>(composition.members().subList(0, 39));
            fewer.add(new IndexMember("DE0000000099", "Newcomer AG", null, null, null));
            IndexComposition later = new IndexComposition(dax.isin(), dax.name(), Instant.now(), IndexComposition.Status.COMPLETE,
                    40, fewer, "Comdirect", null);
            IndexComposition.Change change = collector.compare(composition, later);
            assertEquals(List.of("DE0000000099"), change.added().stream().map(IndexMember::isin).toList());
            assertEquals(List.of("DE0000000040"), change.removed().stream().map(IndexMember::isin).toList());
            assertEquals(39, change.unchanged());

            IndexComposition partial = new IndexComposition(dax.isin(), dax.name(), Instant.now(), IndexComposition.Status.PARTIAL,
                    40, fewer, "Comdirect", null);
            IllegalStateException rejected = assertThrows(IllegalStateException.class, () -> collector.compare(composition, partial));
            assertTrue(rejected.getMessage().contains("COMPLETE"), "incomplete snapshots are never compared: " + rejected.getMessage());
        }
    }

    @Test void reportsAnUnexpectedPageAsErrorInsteadOfInventingMembers(@TempDir Path directory) {
        BrowserBridge hijacked = new BrowserBridge() {
            @Override public void navigate(String url) { }

            @Override public String evaluate(String expression) {
                return "{\"url\":\"https://www.comdirect.de/inf/indizes/werte/other-DE0007203275\",\"title\":\"x\",\"rowCount\":0,"
                        + "\"tableFound\":false,\"nextPage\":null,\"rows\":[]}";
            }
        };
        try (InformerCollector collector = new InformerCollector(directory.resolve("python"), () -> hijacked)) {
            MarketIndex dax = new MarketIndex("DE0008469008", "DAX", DAX_URL, "Deutschland", 40, "20735", List.of());
            IndexComposition composition = collector.collectMembers(dax);
            assertEquals(IndexComposition.Status.ERROR, composition.status());
            assertTrue(composition.members().isEmpty());
            assertNotNull(composition.error());
        }
    }

    /** The user closes the program while an index is being read from slow web pages. */
    @Test void closingDoesNotWaitForAPage(@TempDir Path directory) throws Exception {
        CountDownLatch reading = new CountDownLatch(1), answered = new CountDownLatch(1);
        BrowserBridge slow = new BrowserBridge() {
            @Override public void navigate(String url) {
                reading.countDown();
                try {
                    answered.await();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }

            @Override public String evaluate(String expression) {
                return "{}";
            }
        };
        InformerCollector collector = new InformerCollector(directory.resolve("python"), () -> slow);
        MarketIndex dax = new MarketIndex("DE0008469008", "DAX", DAX_URL, "Deutschland", 40, "20735", List.of());
        CompletableFuture<Object> collection = CompletableFuture.supplyAsync(() -> collector.collectMembers(dax)).handle((members, failure) -> members == null ? failure : members);
        assertTrue(reading.await(60, TimeUnit.SECONDS));
        try {
            assertTimeoutPreemptively(Duration.ofSeconds(5), collector::close);
            assertFalse(collection.isDone(), "the page had not answered yet");
        } finally {
            answered.countDown();
        }
        collection.get(30, TimeUnit.SECONDS);
        assertThrows(IllegalStateException.class, () -> collector.collectMembers(dax), "nothing new after closing");
    }

    @Test void progressInterfaceHasANoOpDefault() {
        IndexCatalogPort.Progress.NONE.report(1, 1, "x", 1);
    }
}
