package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.application.briefing.CompanyDirectory;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.MarketIndex;
import com.aresstack.aitrader.domain.world.LeadIndex;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which index stands for a share's market and which for its industry. */
class ComparisonPartnersTest {
    private static final Instant AT = Instant.parse("2026-03-04T18:00:00Z");
    private static final String SP500 = "US6488151084", CHIP = "US0000000010", BANK = "US0000000069", GERMAN = "DE0000000077";
    private static final List<LeadIndex> LEADS = List.of(new LeadIndex("DE", "DAX", "DE0008469008", ""));

    @Test void theOwnCountrysNarrowestIndustryIndexComesFirst() {
        MarketMap map = map(
                index(SP500, "S&P 500", "USA", "", CHIP, BANK, "US0000000028", "US0000000036", "US0000000044"),
                index("XX0000000001", "Demo World Chips", "Welt", "Halbleiter", CHIP, GERMAN, "JP0000000001", "FR0000000001"),
                index("XX0000000002", "Demo US Technology", "USA", "Technologie", CHIP, "US0000000028", "US0000000036", "US0000000044", "US0000000051"),
                index("XX0000000003", "Demo US Semiconductors", "USA", "Halbleiter", CHIP, "US0000000028", "US0000000036", "US0000000044"),
                index("XX0000000004", "Demo Three", "USA", "Halbleiter", CHIP, "US0000000028", "US0000000036"));
        ComparisonPartners partners = ComparisonPartners.of(CHIP.toLowerCase(), map, CompanyDirectory.none(), LEADS);
        assertEquals("S&P 500", partners.market().name());
        assertEquals(List.of("Demo US Semiconductors", "Demo US Technology", "Demo World Chips"),
                partners.sectors().stream().map(ComparisonPartners.Partner::index).toList(), "drei Titel sind keine Branche");
        assertEquals("Halbleiter", partners.sectors().getFirst().name());
        assertTrue(ComparisonPartners.of(BANK, map, CompanyDirectory.none(), LEADS).sectors().isEmpty());
    }

    @Test void aShareNobodyCollectedStillHasTheIndexOfItsCountry() {
        ComparisonPartners partners = ComparisonPartners.of(GERMAN, MarketMap.empty(), CompanyDirectory.none(), LEADS);
        assertEquals("DAX", partners.market().name());
        assertTrue(partners.sectors().isEmpty());
        assertNull(ComparisonPartners.of("DE0008469008", MarketMap.empty(), CompanyDirectory.none(), LEADS).market(), "der DAX neben dem DAX sagt nichts");
        assertNull(ComparisonPartners.of("", MarketMap.empty(), CompanyDirectory.none(), LEADS).market());
        assertNull(ComparisonPartners.of(null, MarketMap.empty(), CompanyDirectory.none(), LEADS).market());
    }

    private record Row(MarketIndex index, IndexComposition composition) {
    }

    private static MarketMap map(Row... rows) {
        List<MarketIndex> indexes = new ArrayList<>();
        Map<String, IndexComposition> compositions = new HashMap<>();
        for (Row row : rows) {
            indexes.add(row.index());
            compositions.put(row.index().isin(), row.composition());
        }
        return MarketMap.of(new IndexCatalog(AT, "Demo", "", indexes), isin -> Optional.ofNullable(compositions.get(isin)));
    }

    private static Row index(String isin, String name, String region, String sector, String... members) {
        List<MarketIndex.IndexFilter> filters = sector.isEmpty() ? List.of() : List.of(new MarketIndex.IndexFilter("sector", sector, sector));
        List<IndexMember> list = new ArrayList<>();
        for (String member : members) list.add(new IndexMember(member, "Demo " + member, null, null, null));
        return new Row(new MarketIndex(isin, name, "", region, null, null, filters),
                new IndexComposition(isin, name, AT, IndexComposition.Status.COMPLETE, list.size(), list, "Demo", null));
    }
}
