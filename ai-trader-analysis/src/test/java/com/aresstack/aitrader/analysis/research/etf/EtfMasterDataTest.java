package com.aresstack.aitrader.analysis.research.etf;

import com.aresstack.aitrader.application.research.etf.EtfMasterDataPort;
import com.aresstack.aitrader.application.research.etf.EtfRawRow;
import com.aresstack.aitrader.application.research.etf.EtfSearchPort;
import com.aresstack.aitrader.domain.research.etf.EtfFilter;
import com.aresstack.aitrader.domain.research.etf.EtfMasterFacts;
import com.aresstack.aitrader.domain.research.etf.EtfMatch;
import com.aresstack.aitrader.domain.research.etf.EtfProduct;
import com.aresstack.aitrader.domain.research.etf.EtfProfile;
import com.aresstack.aitrader.domain.research.etf.EtfScreening;
import com.aresstack.aitrader.domain.trading.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static com.aresstack.aitrader.analysis.research.etf.EtfTestSupport.NOW;
import static com.aresstack.aitrader.analysis.research.etf.EtfTestSupport.WORLD_ACC;
import static com.aresstack.aitrader.analysis.research.etf.EtfTestSupport.WORLD_EX_USA;
import static com.aresstack.aitrader.analysis.research.etf.EtfTestSupport.product;
import static com.aresstack.aitrader.analysis.research.etf.EtfTestSupport.source;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Master data read by itself: it completes the hits, is kept, ages, and a failing source costs nothing else. */
class EtfMasterDataTest {
    private static final String STATED = "comdirect-Stammdaten";

    /** A clock the test moves. */
    private static final class Time extends Clock {
        Instant now = NOW;
        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    /** A master data source with made-up facts; it records what it was asked and can be switched off or made to fail. */
    private static final class Pages implements EtfMasterDataPort {
        final Map<String, EtfMasterFacts> pages = new LinkedHashMap<>();
        final List<List<String>> asked = new ArrayList<>();
        boolean available = true;
        RuntimeException failure;

        @Override public String name() { return STATED; }
        @Override public boolean available() { return available; }
        @Override public String note() { return available ? "" : "nicht angebunden"; }

        @Override public Batch read(List<String> isins) {
            asked.add(isins);
            if (failure != null) throw failure;
            Map<String, EtfMasterFacts> facts = new LinkedHashMap<>();
            for (String isin : isins) if (pages.containsKey(isin)) facts.put(isin, pages.get(isin));
            return new Batch(facts, Map.of());
        }
    }

    private static EtfMasterFacts facts(String isin, String charges, Instant at) {
        return new EtfMasterFacts(isin, "", "Demo Asset Management", "MSCI World Index", EtfProduct.Ucits.UNKNOWN, EtfProduct.Distribution.DISTRIBUTING,
                EtfProduct.Replication.PHYSICAL, new BigDecimal(charges), Money.of("71234500000", "USD"), "USD", "Irland", STATED,
                "https://example.invalid/" + isin, at, Map.of("Laufende Kosten", charges));
    }

    @Test void aStatedFactReplacesWhatTheNameSaidAndNamesItsSource() {
        Pages pages = new Pages();
        pages.pages.put(WORLD_ACC, facts(WORLD_ACC, "0.20", NOW));
        EtfMasterData master = new EtfMasterData(pages, new EtfNames(), Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofDays(7), List.of(), null);
        EtfProduct named = product(WORLD_ACC, "Demo Core MSCI World UCITS ETF USD (Acc)");
        assertEquals(named, master.apply(named), "nothing known yet");

        assertEquals(1, master.refresh(List.of(WORLD_ACC)).read());
        EtfProduct stated = master.apply(named);

        assertEquals(new BigDecimal("0.20"), stated.ongoingCharges());
        assertEquals(EtfProduct.Replication.PHYSICAL, stated.replication());
        assertEquals(EtfProduct.Distribution.DISTRIBUTING, stated.distribution(), "the stated use of income wins over the name's");
        assertEquals(STATED, stated.provenance().get("Ausschüttung"));
        assertEquals(STATED, stated.provenance().get("laufende Kosten"));
        assertEquals(EtfProduct.Ucits.YES, stated.ucits(), "what the page does not state stays as it was");
        assertEquals(EtfNames.FROM_NAME, stated.provenance().get("UCITS"));
        assertEquals("MSCI_WORLD", stated.index().family());
        assertEquals("Demo Asset Management", stated.provider());
        assertTrue(stated.sources().contains(STATED));
        assertEquals(named.name(), stated.name());
    }

    @Test void factsAreKeptReadAgainWhenTheyAgeAndAFailedReadingIsNotRepeatedAtOnce() {
        Time time = new Time();
        Pages pages = new Pages();
        pages.pages.put(WORLD_ACC, facts(WORLD_ACC, "0.20", NOW));
        AtomicReference<Collection<EtfMasterFacts>> saved = new AtomicReference<>(List.of());
        EtfMasterData master = new EtfMasterData(pages, new EtfNames(), time, Duration.ofDays(7), List.of(), saved::set);

        EtfMasterData.Outcome first = master.refresh(List.of(WORLD_ACC, WORLD_EX_USA, "", "kein-isin"));
        assertEquals(1, first.read());
        assertEquals(List.of(WORLD_EX_USA), List.copyOf(first.failed().keySet()));
        assertEquals(List.of(List.of(WORLD_ACC, WORLD_EX_USA)), pages.asked, "only real ISINs are asked");
        assertEquals(1, saved.get().size());

        assertTrue(master.due(List.of(WORLD_ACC, WORLD_EX_USA)).isEmpty(), "fresh facts and a recent miss are not asked again");
        time.now = NOW.plus(Duration.ofHours(2));
        assertEquals(List.of(WORLD_EX_USA), master.due(List.of(WORLD_ACC, WORLD_EX_USA)));
        time.now = NOW.plus(Duration.ofDays(8));
        assertEquals(List.of(WORLD_ACC, WORLD_EX_USA), master.due(List.of(WORLD_ACC, WORLD_EX_USA)));

        // The next session starts with what was kept and asks for nothing that is still fresh.
        Pages later = new Pages();
        EtfMasterData restarted = new EtfMasterData(later, new EtfNames(), Clock.fixed(NOW.plus(Duration.ofDays(1)), ZoneOffset.UTC),
                Duration.ofDays(7), saved.get(), null);
        assertEquals(new BigDecimal("0.20"), restarted.known(WORLD_ACC).orElseThrow().ongoingCharges());
        assertTrue(restarted.due(List.of(WORLD_ACC)).isEmpty());

        // Aged facts stay in use when the source fails.
        pages.failure = new IllegalStateException("Seite nicht erreichbar");
        EtfMasterData.Outcome failed = master.refresh(List.of(WORLD_ACC));
        assertEquals(0, failed.read());
        assertEquals("Seite nicht erreichbar", failed.failed().get(WORLD_ACC));
        assertEquals(new BigDecimal("0.20"), master.known(WORLD_ACC).orElseThrow().ongoingCharges());
    }

    private static EtfProfile cheapWorld() {
        return EtfProfile.msciWorld().withFilter(EtfFilter.any().withUcits(EtfProduct.Ucits.YES).withMaxOngoingCharges(new BigDecimal("0.25")));
    }

    @Test void theScreeningIsCompletedByItselfAndJudgedAgainWithTheStatedValues() {
        Pages pages = new Pages();
        pages.pages.put(WORLD_ACC, facts(WORLD_ACC, "0.20", NOW));
        pages.pages.put("DEMO00000037", facts("DEMO00000037", "0.45", NOW));
        EtfMasterData master = new EtfMasterData(pages, new EtfNames(), Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofDays(7), List.of(), null);
        EtfScreener screener = new EtfScreener(List.of(source("comdirect", profile -> List.of(
                product(WORLD_ACC, "Demo Core MSCI World UCITS ETF USD (Acc)"), product("DEMO00000037", "Demo MSCI World UCITS ETF USD (Dist)")))),
                null, Clock.fixed(NOW, ZoneOffset.UTC), master);

        EtfScreening first = screener.run(cheapWorld());
        assertEquals(2, first.rows(EtfMatch.Grade.UNVERIFIED).size(), "without stated charges nothing is a direct hit");
        assertTrue(screener.incomplete(first));

        EtfScreening completed = screener.complete(first);

        assertEquals(EtfMatch.Grade.DIRECT, completed.rows().get(0).match().grade());
        assertEquals(EtfMatch.Grade.ALTERNATIVE, completed.rows().get(1).match().grade(), "0.45 % is above the profile's limit");
        EtfScreening.SourceReport report = completed.sources().get(completed.sources().size() - 1);
        assertEquals(STATED, report.source());
        assertEquals(EtfScreening.SourceStatus.CURRENT, report.status());
        assertEquals(2, report.hits());
        assertFalse(screener.incomplete(completed));

        // The next run has the values at once, without reading again.
        EtfScreening next = screener.run(cheapWorld());
        assertEquals(EtfMatch.Grade.DIRECT, next.rows().get(0).match().grade());
        assertEquals(1, pages.asked.size());
    }

    @Test void aFailingOrMissingMasterDataSourceLeavesTheHitsAsTheyWere() {
        Pages pages = new Pages();
        pages.failure = new IllegalStateException("Zeitüberschreitung");
        EtfMasterData master = new EtfMasterData(pages, new EtfNames(), Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofDays(7), List.of(), null);
        EtfScreener screener = new EtfScreener(List.of(source("comdirect", profile -> List.of(product(WORLD_ACC, "Demo Core MSCI World UCITS ETF USD (Acc)")))),
                null, Clock.fixed(NOW, ZoneOffset.UTC), master);
        EtfScreening first = screener.run(EtfProfile.msciWorld());

        EtfScreening completed = screener.complete(first);

        assertEquals(first.rows(), completed.rows());
        EtfScreening.SourceReport report = completed.sources().get(completed.sources().size() - 1);
        assertEquals(EtfScreening.SourceStatus.FAILED, report.status());
        assertTrue(report.note().contains("Zeitüberschreitung"), report.note());
        assertEquals(EtfMatch.Grade.DIRECT, completed.rows().get(0).match().grade(), "the other functions keep working");

        pages.available = false;
        assertFalse(screener.incomplete(first), "a source that is not connected is not asked");
        EtfScreener plain = new EtfScreener(List.of(source("comdirect", profile -> List.of())), null, Clock.fixed(NOW, ZoneOffset.UTC));
        assertFalse(plain.incomplete(first));
        assertEquals(first, plain.complete(first));
    }

    @Test void theProvidersSearchIsASourceOfItsOwnAndOneFailingTextDoesNotStopTheOthers() {
        EtfSearchPort search = new EtfSearchPort() {
            @Override public String name() { return "comdirect-ETF-Suche"; }
            @Override public List<EtfRawRow> find(String text) {
                if (text.equals("World")) throw new IllegalStateException("Die Trefferliste wurde auf der Seite nicht erkannt.");
                return List.of(new EtfRawRow(WORLD_ACC, "DEMO01", "", "Demo Core MSCI World UCITS ETF USD (Acc)", "", new BigDecimal("0.20"), null, null, Map.of()),
                        new EtfRawRow("DEMO00000128", "", "", "Demo World AG", "", null, null, null, Map.of()));
            }
        };
        SearchedEtfSource source = new SearchedEtfSource(search, new EtfNames(), Clock.fixed(NOW, ZoneOffset.UTC));

        var result = source.search(new EtfProfile("p", "P", "MSCI_WORLD", List.of(), List.of("MSCI World", "World"), "", null));

        assertEquals(1, result.products().size());
        assertEquals(new BigDecimal("0.20"), result.products().get(0).ongoingCharges());
        assertEquals("comdirect-ETF-Suche", result.products().get(0).provenance().get("laufende Kosten"));
        assertEquals(1, result.dropped(), "a share is no ETF");
        assertTrue(result.note().contains("„World“"));

        // Every text failing is the failure of this source, and of this source alone.
        EtfScreener screener = new EtfScreener(List.of(source("comdirect", profile -> List.of(product(WORLD_ACC, "Demo Core MSCI World UCITS ETF USD (Acc)"))),
                source), null, Clock.fixed(NOW, ZoneOffset.UTC));
        EtfScreening screening = screener.run(new EtfProfile("p", "P", "MSCI_WORLD", List.of(), List.of("World"), "", null));
        assertEquals(1, screening.rows().size());
        assertEquals(EtfScreening.SourceStatus.FAILED, screening.sources().get(1).status());
    }

    @Test void aBenchmarkKeepsWhatNamesAnotherIndexAndLosesOnlyItsVariantWords() {
        assertEquals("MSCI World", EtfMasterData.indexName("MSCI World Index (USD) Net Total Return"));
        assertEquals("MSCI World ex USA", EtfMasterData.indexName("MSCI World (ex USA) Index"));
        EtfNames names = new EtfNames();
        assertFalse(names.index(EtfMasterData.indexName("MSCI World (ex USA) Index")).sameIndex("MSCI_WORLD", List.of()),
                "the stated ex USA index must not pass for the plain MSCI World");
        assertTrue(names.index(EtfMasterData.indexName("MSCI World Index (NR)")).sameIndex("MSCI_WORLD", List.of()));
    }
}
