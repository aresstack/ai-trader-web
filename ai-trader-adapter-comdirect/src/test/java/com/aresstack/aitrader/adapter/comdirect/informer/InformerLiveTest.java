package com.aresstack.aitrader.adapter.comdirect.informer;

import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.MarketIndex;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Live proof against the public Comdirect Informer: needs network access and an installed
 * Microsoft Edge for Playwright, so it only runs when AITRADER_LIVE_INFORMER=1. No login is
 * involved; the pages are public.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_LIVE_INFORMER", matches = "1")
class InformerLiveTest {
    private static final MarketIndex DAX = new MarketIndex("DE0008469008", "DAX Performance-Index",
            "https://www.comdirect.de/inf/indizes/werte/dax-index-DE0008469008", "Deutschland", 40, "20735", List.of());

    @Test void collectsAllFortyDaxMembersFromTheLiveInformer(@TempDir Path directory) {
        try (InformerCollector collector = new InformerCollector(directory.resolve("python"), PlaywrightBrowserBridge::new)) {
            long started = System.nanoTime();
            IndexComposition dax = collector.collectMembers(DAX);
            System.out.println("DAX members collected in " + (System.nanoTime() - started) / 1_000_000 + " ms: "
                    + dax.status() + ", " + dax.members().size() + " members, error=" + dax.error());
            assertEquals(IndexComposition.Status.COMPLETE, dax.status(), "error: " + dax.error());
            assertEquals(40, dax.members().size());
            assertEquals(40, dax.members().stream().map(IndexMember::isin).distinct().count());
            assertTrue(dax.members().stream().allMatch(member -> member.isin().matches("[A-Z]{2}[A-Z0-9]{10}")));
            assertTrue(dax.members().stream().allMatch(member -> member.notationId() != null), "ID_NOTATION observed for every member");
            assertTrue(dax.members().stream().anyMatch(member -> member.isin().equals("DE0007164600")), "SAP is a DAX member");
            dax.members().forEach(member -> System.out.println(member.isin() + "  " + member.name() + "  notation=" + member.notationId()
                    + "  index=" + member.notationIndexId()));
        }
    }

    @Test void collectsTheIndexCatalogAcrossRegionAndSectorFilters(@TempDir Path directory) {
        if (!"1".equals(System.getenv("AITRADER_LIVE_INFORMER_CATALOG"))) return;
        try (InformerCollector collector = new InformerCollector(directory.resolve("python"), PlaywrightBrowserBridge::new)) {
            long started = System.nanoTime();
            IndexCatalog catalog = collector.collectCatalog((step, total, label, collected) ->
                    System.out.println(step + "/" + total + " " + label + " -> " + collected));
            System.out.println("Catalog collected in " + (System.nanoTime() - started) / 1_000_000 + " ms: "
                    + catalog.indexes().size() + " indexes");
            assertTrue(catalog.indexes().size() >= 5);
            assertTrue(catalog.byIsin("DE0008469008").isPresent(), "DAX is part of the catalog");
        }
    }
}
