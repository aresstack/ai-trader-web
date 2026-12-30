package com.aresstack.aitrader.analysis.research.etf;

import com.aresstack.aitrader.analysis.TestRates;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.research.etf.EtfFilter;
import com.aresstack.aitrader.domain.research.etf.EtfIndexIdentity;
import com.aresstack.aitrader.domain.research.etf.EtfMatch;
import com.aresstack.aitrader.domain.research.etf.EtfProduct;
import com.aresstack.aitrader.domain.research.etf.EtfProfile;
import com.aresstack.aitrader.domain.research.etf.EtfScreening;
import com.aresstack.aitrader.domain.trading.Money;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;

import static com.aresstack.aitrader.analysis.research.etf.EtfTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

/** T09: only the wanted index is a direct hit, and a UCITS ETF found at the broker alone stays selectable. */
class EtfIndexMatchTest {
    private final EtfNames names = new EtfNames();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test void indexFamiliesAndTheirVariantsAreKeptApart() {
        assertTrue(names.index("Demo Core MSCI World UCITS ETF USD (Acc)").sameIndex("MSCI_WORLD", List.of()));
        EtfIndexIdentity exUsa = names.index("Demo MSCI World ex USA UCITS ETF 1C");
        assertEquals("MSCI_WORLD", exUsa.family());
        assertEquals(List.of("ex USA"), exUsa.modifiers());
        assertFalse(exUsa.sameIndex("MSCI_WORLD", List.of()), "ex USA is another index");
        assertTrue(exUsa.sameIndex("MSCI_WORLD", List.of("EX usa")), "a profile may ask for the variant itself");
        assertEquals("MSCI_ACWI", names.index("Demo MSCI ACWI UCITS ETF").family());
        assertEquals("MSCI_ACWI", names.index("Demo MSCI All Country World UCITS ETF").family());
        assertEquals("FTSE_ALL_WORLD", names.index("Demo FTSE All-World UCITS ETF (USD) Distributing").family());
        assertEquals(List.of("Small Cap"), names.index("Demo MSCI World Small Cap UCITS ETF").modifiers());
        assertEquals(List.of("SRI"), names.index("Demo MSCI World SRI UCITS ETF EUR (Dist)").modifiers());
        assertEquals(List.of("ex USA"), names.index("Demo MSCI ACWI ex U.S. ETF").modifiers());
        assertEquals(List.of(), names.index("Demo MSCI World EUR Hedged UCITS ETF (Acc)").modifiers(), "hedging is a share class, not another index family member");
        assertFalse(names.index("Demo MSCI Worldwide Leaders UCITS ETF").known(), "family names match whole words only");
        assertFalse(names.index("Demo Global Equity UCITS ETF").known());
    }

    @Test void shareClassIsReadFromTheName() {
        EtfProduct acc = product(WORLD_ACC, "Demo Core MSCI World UCITS ETF USD (Acc)");
        assertEquals(EtfProduct.Ucits.YES, acc.ucits());
        assertEquals(EtfProduct.Distribution.ACCUMULATING, acc.distribution());
        assertEquals(EtfProduct.Hedging.UNHEDGED, acc.hedging());
        assertEquals("USD", acc.fundCurrency());
        assertEquals(EtfProduct.Leverage.NONE, acc.leverage());

        EtfProduct hedged = product("DEMO00000037", "Demo MSCI World EUR Hedged UCITS ETF (Dist)");
        assertEquals(EtfProduct.Hedging.HEDGED, hedged.hedging());
        assertEquals("EUR", hedged.hedgeCurrency());
        assertEquals(EtfProduct.Distribution.DISTRIBUTING, hedged.distribution());

        EtfProduct numbered = product("DEMO00000045", "Demo MSCI World Swap UCITS ETF 1C");
        assertEquals(EtfProduct.Distribution.ACCUMULATING, numbered.distribution());
        assertEquals(EtfProduct.Replication.SYNTHETIC, numbered.replication());

        assertEquals(EtfProduct.Leverage.LEVERAGED, product("DEMO00000052", "Demo MSCI World 2x Leveraged UCITS ETF").leverage());
        assertEquals(EtfProduct.Leverage.INVERSE, product("DEMO00000060", "Demo S&P 500 Daily Inverse UCITS ETF").leverage());
        assertEquals(EtfProduct.Leverage.NONE, product("DEMO00000078", "Demo Ultra-Short Term Bond UCITS ETF").leverage());
        assertEquals(EtfProduct.Ucits.NO, new EtfNames().read("US0000000001", "", "DWLD", "Demo MSCI World ETF", "Test").ucits());
        assertEquals(EtfProduct.Distribution.UNKNOWN, product("DEMO00000086", "Demo MSCI World UCITS ETF").distribution(), "unstated stays unknown");
    }

    @Test void onlyTheWantedIndexIsADirectHit() {
        EtfProfile profile = EtfProfile.msciWorld();
        assertEquals(EtfMatch.Grade.DIRECT, EtfMatcher.match(product(WORLD_ACC, "Demo Core MSCI World UCITS ETF USD (Acc)"), profile).grade());

        EtfMatch exUsa = EtfMatcher.match(product(WORLD_EX_USA, "Demo MSCI World ex USA UCITS ETF 1C"), profile);
        assertEquals(EtfMatch.Grade.ALTERNATIVE, exUsa.grade());
        assertTrue(exUsa.explanation().contains("MSCI World ex USA"), exUsa.explanation());

        assertEquals(EtfMatch.Grade.ALTERNATIVE, EtfMatcher.match(product("DEMO00000094", "Demo MSCI ACWI UCITS ETF USD (Acc)"), profile).grade());
        assertEquals(EtfMatch.Grade.ALTERNATIVE, EtfMatcher.match(product("DEMO00000102", "Demo FTSE All-World UCITS ETF USD (Acc)"), profile).grade());
        assertEquals(EtfMatch.Grade.ALTERNATIVE, EtfMatcher.match(product("DEMO00000052", "Demo MSCI World 2x Leveraged UCITS ETF"), profile).grade());

        EtfMatch us = EtfMatcher.match(new EtfNames().read("US0000000001", "", "DWLD", "Demo MSCI World ETF", "Test"), profile);
        assertEquals(EtfMatch.Grade.ALTERNATIVE, us.grade(), "a US fund is never swapped in for a UCITS ETF");
        assertTrue(us.explanation().contains("kein UCITS"));

        EtfMatch unknownIndex = EtfMatcher.match(product("DEMO00000110", "DEMO-MSCI WLD U.ETF DLA"), profile);
        assertEquals(EtfMatch.Grade.UNVERIFIED, unknownIndex.grade(), "an unreadable index is neither a hit nor rejected");

        EtfProfile accumulating = profile.withFilter(profile.filter().withDistribution(EtfProduct.Distribution.ACCUMULATING));
        assertEquals(EtfMatch.Grade.UNVERIFIED, EtfMatcher.match(product("DEMO00000086", "Demo MSCI World UCITS ETF"), accumulating).grade());
        assertEquals(EtfMatch.Grade.ALTERNATIVE, EtfMatcher.match(product("DEMO00000037", "Demo MSCI World UCITS ETF (Dist)"), accumulating).grade());

        EtfProfile cheap = profile.withFilter(profile.filter().withMaxOngoingCharges(new java.math.BigDecimal("0.20")));
        assertEquals(EtfMatch.Grade.UNVERIFIED, EtfMatcher.match(product(WORLD_ACC, "Demo Core MSCI World UCITS ETF USD (Acc)"), cheap).grade(),
                "ongoing charges no source states stay open");
    }

    @Test void aFundVolumeInDollarsIsComparedWithAMinimumInEuros() {
        EtfProfile large = EtfProfile.msciWorld().withFilter(EtfProfile.msciWorld().filter().withMinFundVolume(Money.eur("500000000")));
        var rates = TestRates.constant(clock, "USD", 1.25);
        EtfProduct small = sized("600000000");
        EtfProduct big = sized("700000000");

        assertEquals(EtfMatch.Grade.ALTERNATIVE, EtfMatcher.match(small, large, rates).grade(), "600 million dollars are 480 million euros");
        assertEquals(EtfMatch.Grade.DIRECT, EtfMatcher.match(big, large, rates).grade());
        assertEquals(List.of("Fondsvolumen in USD"), EtfMatcher.match(big, large).reasons(), "without a rate the volume stays open");
    }

    private static EtfProduct sized(String dollars) {
        EtfProduct p = product(WORLD_ACC, "Demo Core MSCI World UCITS ETF USD (Acc)");
        return new EtfProduct(p.isin(), p.wkn(), p.ticker(), p.name(), p.provider(), p.index(), p.ucits(), p.distribution(), p.hedging(), p.hedgeCurrency(),
                p.replication(), p.leverage(), p.fundCurrency(), p.ongoingCharges(), Money.of(dollars, "USD"), p.averageVolume(), p.instrument(),
                p.sources(), p.provenance());
    }

    @Test void aUcitsEtfFoundOnlyAtTheBrokerStaysSelectable() {
        Instrument world = instrument("DEMO-1", WORLD_ACC, "DEMO01", "Demo Core MSCI World UCITS ETF USD (Acc)");
        Instrument exUsa = instrument("DEMO-2", WORLD_EX_USA, "DEMO02", "Demo MSCI World ex USA UCITS ETF 1C");
        Instrument share = new Instrument("DEMO-3", "Demo World AG", "ETR", "EUR", "DEMO00000128", "DEMO03", java.math.BigDecimal.ONE, List.of("ETR"), "", "Aktie");
        InstrumentSearchPort broker = query -> query.equals("MSCI World") ? List.of(world, exUsa, share) : List.of();
        var external = source("Extern", profile -> List.of(new EtfNames().read("US0000000001", "", "DWLD", "Demo MSCI World ETF", "Extern")));
        EtfScreener screener = new EtfScreener(List.of(external, new BrokerEtfSource("comdirect", broker, names, clock)), broker, clock);

        EtfScreening screening = screener.run(EtfProfile.msciWorld());

        List<EtfScreening.Row> direct = screening.rows(EtfMatch.Grade.DIRECT);
        assertEquals(1, direct.size());
        assertEquals(WORLD_ACC, direct.get(0).product().isin());
        assertEquals(EtfScreening.Tradability.FOUND, direct.get(0).tradability());
        assertEquals("DEMO-1", direct.get(0).product().instrument().orElseThrow().id(), "selectable with the broker's instrument");
        assertEquals(java.util.Set.of("comdirect"), direct.get(0).product().sources());

        EtfScreening.Row variant = screening.row(WORLD_EX_USA).orElseThrow();
        assertEquals(EtfMatch.Grade.ALTERNATIVE, variant.match().grade(), "MSCI World ex USA does not pass as MSCI World");
        EtfScreening.Row us = screening.row("US0000000001").orElseThrow();
        assertEquals(EtfMatch.Grade.ALTERNATIVE, us.match().grade());
        assertEquals(EtfScreening.Tradability.NOT_FOUND, us.tradability());
        assertEquals(3, screening.rows().size(), "the share is no ETF and left out");
    }

    @Test void theSameShareClassFromTwoSourcesIsOneRowWithBothValues() {
        Instrument world = instrument("DEMO-1", WORLD_ACC, "DEMO01", "Demo Core MSCI World UCITS ETF USD (Acc)");
        InstrumentSearchPort broker = query -> List.of(world);
        EtfProduct detailed = new EtfProduct(WORLD_ACC, "", "", "Demo Core MSCI World", "", names.index("MSCI World"), null, null, null, "",
                EtfProduct.Replication.PHYSICAL, EtfProduct.Leverage.NONE, "", new java.math.BigDecimal("0.20"), null, null, null,
                java.util.Set.of("Tabelle"), java.util.Map.of("laufende Kosten", "Tabelle"));
        EtfScreener screener = new EtfScreener(List.of(new BrokerEtfSource("comdirect", broker, names, clock), source("Tabelle", profile -> List.of(detailed))), broker, clock);

        EtfProfile cheap = EtfProfile.msciWorld().withFilter(EtfFilter.any().withUcits(EtfProduct.Ucits.YES).withMaxOngoingCharges(new java.math.BigDecimal("0.20")));
        EtfScreening screening = screener.run(cheap);

        assertEquals(1, screening.rows().size());
        EtfProduct merged = screening.rows().get(0).product();
        assertEquals(new java.math.BigDecimal("0.20"), merged.ongoingCharges());
        assertEquals(EtfProduct.Distribution.ACCUMULATING, merged.distribution());
        assertEquals(java.util.Set.of("comdirect", "Tabelle"), merged.sources());
        assertEquals(EtfMatch.Grade.DIRECT, screening.rows().get(0).match().grade());
    }
}
