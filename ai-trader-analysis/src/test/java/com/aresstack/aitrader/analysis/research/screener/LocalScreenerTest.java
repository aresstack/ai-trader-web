package com.aresstack.aitrader.analysis.research.screener;

import com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import com.aresstack.aitrader.application.research.screener.InMemoryScreenerStore;
import com.aresstack.aitrader.application.research.screener.ScreenerPort.ScreenerException;
import com.aresstack.aitrader.application.research.screener.Screeners;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketIndex;
import com.aresstack.aitrader.domain.research.screener.ScreenerProfile;
import com.aresstack.aitrader.domain.research.screener.ScreenerRow;
import com.aresstack.aitrader.domain.research.screener.ScreenerRun;
import com.aresstack.aitrader.domain.research.screener.ScreenerTable;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The five filters of the pullback screener computed from daily bars, with an invented index of
 * invented companies. Every series is built so that the reason for its verdict is plain.
 */
class LocalScreenerTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2031-03-10T21:30:00Z"), ZoneOffset.UTC);
    private static final LocalDate LAST = LocalDate.of(2031, 3, 10);
    private static final String INDEX_ISIN = "XX0000000001";

    private final Map<String, DailySeries> series = new LinkedHashMap<>();
    private final List<IndexMember> members = new ArrayList<>();
    private final List<String> asked = new ArrayList<>();
    private Integer expected;
    private boolean online = true;
    private RuntimeException failure;

    private final DailyHistory history = (isin, name, market, sessions) -> {
        asked.add(isin);
        if (failure != null) throw failure;
        return Optional.ofNullable(series.get(isin));
    };
    private final IndexUniverses universes = new IndexUniverses(
            () -> new IndexCatalog(CLOCK.instant(), "Test", "", List.of(new MarketIndex(INDEX_ISIN, "S&P 500 INDEX,RTH", "", null, null, null, List.of()))),
            isin -> Optional.of(new IndexComposition(isin, "S&P 500 INDEX,RTH", CLOCK.instant(), IndexComposition.Status.COMPLETE, expected,
                    members, "Test", null)));
    private final LocalScreener screener = new LocalScreener(universes, history, () -> online, new Ta4jIndicatorEngine());
    private final ScreenerProfile pullback = screener.presets().get(0);

    // --------------------------------------------------------------------------------- series

    /** Weekdays up to and including {@link #LAST}, oldest first. */
    private static List<LocalDate> sessions(int count, LocalDate last) {
        List<LocalDate> days = new ArrayList<>();
        for (LocalDate day = last; days.size() < count; day = day.minusDays(1)) {
            if (day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY) days.add(0, day);
        }
        return days;
    }

    /**
     * A steady rise with small swings, then {@code fallingDays} days of one percent loss each and
     * a last day with {@code lastChange} percent.
     */
    private static List<DailyBar> bars(int count, LocalDate last, int fallingDays, double lastChange, long volume) {
        List<LocalDate> days = sessions(count, last);
        List<DailyBar> bars = new ArrayList<>();
        double close = 100;
        for (int i = 0; i < count; i++) {
            double before = close;
            if (i == count - 1) close = before * (1 + lastChange / 100);
            else if (i >= count - 1 - fallingDays) close = before * 0.99;
            else if (i > 0) close = before * (i % 3 == 0 ? 0.995 : 1.006);
            BigDecimal price = BigDecimal.valueOf(close).setScale(4, RoundingMode.HALF_UP);
            BigDecimal high = BigDecimal.valueOf(Math.max(before, close) * 1.004).setScale(4, RoundingMode.HALF_UP);
            BigDecimal low = BigDecimal.valueOf(Math.min(before, close) * 0.996).setScale(4, RoundingMode.HALF_UP);
            bars.add(new DailyBar(days.get(i), BigDecimal.valueOf(before).setScale(4, RoundingMode.HALF_UP), high, low, price,
                    volume < 0 ? null : BigDecimal.valueOf(volume)));
        }
        return bars;
    }

    private void member(String isin, String name, String symbol, boolean home, List<DailyBar> bars) {
        members.add(new IndexMember(isin, name, null, null, ""));
        if (bars == null) return;
        Listing listing = home ? new Listing(new ListingId(isin + "@NYSE"), "i-" + isin, "NYSE", "NYSE", "USD", BigDecimal.ONE)
                : new Listing(new ListingId(isin + "@TGT"), "i-" + isin, "TGT", "Tradegate", "EUR", BigDecimal.ONE);
        series.put(isin, new DailySeries(isin, "i-" + isin, symbol, name, "", listing, home, LAST.minusDays(400), bars, CLOCK.instant()));
    }

    /** Six members that can be judged, of which two are pullbacks in an uptrend. */
    private void standardIndex() {
        member("US0000000A11", "Alphatest Corp", "AAAT", true, bars(280, LAST, 9, -3.0, 3_000_000));
        member("US0000000B22", "Betatest Inc", "", true, bars(280, LAST, 9, -5.5, 4_000_000));
        member("US0000000C33", "Gammatest Ltd", "CCCT", true, bars(280, LAST, 0, 0.8, 3_000_000));
        member("US0000000D44", "Deltatest Co", "DDDT", true, bars(280, LAST, 9, -3.0, 500_000));
        member("US0000000E55", "Epsilontest SA", "EEET", true, bars(280, LAST, 9, -1.2, 3_000_000));
        member("US0000000F66", "Zetatest AG", "FFFT", true, bars(280, LAST, 1, -2.5, 3_000_000));
    }

    // ---------------------------------------------------------------------------------- tests

    @Test void theOwnProfileCarriesTheFiveFiltersOfThePullbackScreener() {
        assertEquals(List.of("idx_sp500", "ta_sma200_pa", "ta_rsi_os40", "ta_change_d2", "sh_avgvol_o2000"), pullback.filters());
        assertEquals("local", pullback.provider());
        var description = screener.describe(pullback);
        assertEquals(List.of("S&P 500", "Kurs über SMA 200", "RSI (14) unter 40", "Tagesverlust über 2 %",
                "Durchschnittliches Tagesvolumen über 2 Mio. Aktien (3 Monate)"), description.filters());
        assertEquals("S&P 500", description.universe());
        assertFalse(screener.hasPage());
        assertTrue(screener.directAccess());
    }

    @Test void onlyMembersThatMeetAllFiveFiltersAreHits() {
        standardIndex();
        ScreenerTable table = screener.fetch(pullback);
        // Gamma rose, Delta trades too little, Epsilon lost less than two percent,
        // Zeta fell on one day only, so its RSI is still above 40.
        assertEquals(List.of("XX", "AAAT"), table.rows().stream().map(row -> row.symbol().equals("US0000000B22") ? "XX" : row.symbol()).toList(),
                "largest loss first; a member without a broker symbol is listed under its ISIN");
        assertEquals(List.of("Betatest Inc", "Alphatest Corp"), table.rows().stream().map(ScreenerRow::company).toList());
        assertEquals(ScreenerTable.Access.COMPUTED, table.mode());
        assertEquals(2, table.reportedTotal());
        assertTrue(table.pagesComplete());
        assertEquals("Tagesschluss 10.03.2031 (US-Börsen)", table.dataAsOf());
        assertTrue(table.notes().isEmpty(), table.notes().toString());

        ScreenerRow alpha = table.rows().get(1);
        assertEquals("−3,00 %", alpha.cells().get(LocalScreener.CHANGE));
        assertEquals("3,00 Mio.", alpha.cells().get(LocalScreener.AVERAGE_VOLUME));
        assertEquals("US0000000A11", alpha.cells().get(LocalScreener.ISIN));
        assertEquals("USD", alpha.cells().get(LocalScreener.CURRENCY));
        assertEquals("NYSE", alpha.cells().get(LocalScreener.VENUE));
        assertEquals("10.03.2031", alpha.cells().get(LocalScreener.SESSION));
        StockMetrics metrics = StockMetrics.of(series.get("US0000000A11"), new Ta4jIndicatorEngine());
        assertTrue(metrics.rsi() < 40 && metrics.distance(metrics.sma200()) > 0, "RSI " + metrics.rsi());
        assertTrue(table.columns().containsAll(LocalScreener.SHOWN));
        assertEquals(6, asked.size(), "one history per member, nothing else is read");
    }

    @Test void theRsiMatchesWildersCalculation() {
        List<DailyBar> bars = bars(280, LAST, 9, -3.0, 3_000_000);
        member("US0000000A11", "Alphatest Corp", "AAAT", true, bars);
        double gain = 0;
        double loss = 0;
        for (int i = 1; i < bars.size(); i++) {
            double change = bars.get(i).close().doubleValue() - bars.get(i - 1).close().doubleValue();
            if (i <= 14) {
                gain += Math.max(change, 0) / 14;
                loss += Math.max(-change, 0) / 14;
            } else {
                gain = (gain * 13 + Math.max(change, 0)) / 14;
                loss = (loss * 13 + Math.max(-change, 0)) / 14;
            }
        }
        double wilder = 100 - 100 / (1 + gain / loss);
        StockMetrics metrics = StockMetrics.of(series.get("US0000000A11"), new Ta4jIndicatorEngine());
        assertEquals(wilder, metrics.rsi(), 0.5, "the engine's RSI is Wilder's, as the Finviz screener uses it");
        double sum = 0;
        for (DailyBar bar : bars.subList(bars.size() - 200, bars.size())) sum += bar.close().doubleValue();
        assertEquals(sum / 200, metrics.sma200(), 1e-6);
        assertEquals(-3.0, metrics.change(), 1e-3);
        assertEquals(3_000_000, metrics.averageVolume(), 1e-6);
        assertEquals(1.0, metrics.relativeVolume(), 1e-9);
        assertTrue(metrics.lossInAtr() > 1, "a three percent loss is more than one usual daily range: " + metrics.lossInAtr());
        assertTrue(metrics.sma200Trend() > 0);
    }

    @Test void anotherThresholdIsAnotherProfileWithoutNewCode() {
        standardIndex();
        ScreenerProfile strict = pullback.copy("strict", "RSI unter 5").withFilters(
                List.of("idx_sp500", "ta_sma200_pa", "ta_rsi_os5", "ta_change_d2", "sh_avgvol_o2000"));
        assertTrue(screener.fetch(strict).rows().isEmpty());
        ScreenerProfile loose = pullback.copy("loose", "Verlust über 1 %").withFilters(
                List.of("idx_sp500", "ta_sma200_pa", "ta_rsi_os40", "ta_change_d1", "sh_avgvol_o2000"));
        assertEquals(List.of("Betatest Inc", "Alphatest Corp", "Epsilontest SA"), screener.fetch(loose).rows().stream().map(ScreenerRow::company).toList());
        ScreenerProfile thin = pullback.copy("thin", "auch kleine Umsätze").withFilters(
                List.of("idx_sp500", "ta_sma200_pa", "ta_rsi_os40", "ta_change_d2", "sh_avgvol_o400", "x_sma200_up", "x_atrloss_o1"));
        assertEquals(3, screener.fetch(thin).rows().size());
        ScreenerProfile byRsi = new ScreenerProfile("rsi", "nach RSI", "local", pullback.filters(), "", "rsi");
        assertEquals(List.of("Betatest Inc", "Alphatest Corp"), screener.fetch(byRsi).rows().stream().map(ScreenerRow::company).toList());
    }

    @Test void membersThatCannotBeJudgedAreNamedAndNeverPassedSilently() {
        standardIndex();
        // Pullbacks all three, but: listed too briefly for a 200-day average, only a German
        // venue (its volume says nothing about New York), and no bars at all.
        member("US0000000G77", "Neutest Corp", "GGGT", true, bars(60, LAST, 9, -3.0, 3_000_000));
        member("US0000000H88", "Ferntest Inc", "HHHT", false, bars(280, LAST, 9, -3.0, 900));
        member("US0000000J99", "Ohnekurs Ltd", "JJJT", true, null);
        // A member whose bars end weeks ago (suspended): its figures are not of this day.
        member("US0000000K10", "Alttest Co", "KKKT", true, bars(280, LAST.minusDays(30), 9, -3.0, 3_000_000));
        // Clearly out although its volume is a foreign venue's: it rose, so the volume no longer matters.
        member("US0000000L21", "Steigtest SE", "LLLT", false, bars(280, LAST, 0, 1.0, 900));
        // Enough further members that can be judged, so the run as a whole still counts.
        for (int i = 0; i < 9; i++) member("US00000010" + i + "0", "Ruhigtest " + i, "RT" + i, true, bars(280, LAST, 0, 0.5, 3_000_000));
        expected = 21;

        ScreenerTable table = screener.fetch(pullback);
        assertEquals(List.of("Betatest Inc", "Alphatest Corp"), table.rows().stream().map(ScreenerRow::company).toList());
        assertEquals(2, table.notes().size(), table.notes().toString());
        assertEquals("16 von 20 Mitgliedern bewertet; nicht bewertbar: Ohnekurs Ltd, Neutest Corp, Ferntest Inc, Alttest Co.", table.notes().get(0));
        assertEquals("Die gesammelte Indexliste ist unvollständig (20 von 21 Mitgliedern).", table.notes().get(1));
    }

    @Test void tooFewJudgeableMembersIsAFailedRunAndKeepsTheLastValidState() {
        standardIndex();
        Screeners screeners = new Screeners(List.of(screener), new InMemoryScreenerStore(), CLOCK);
        Screeners.Outcome first = screeners.refresh(pullback);
        assertTrue(first.accepted(), first.message());
        ScreenerRun valid = first.current().orElseThrow();
        assertEquals(2, valid.rows().size());
        assertEquals(ScreenerTable.Access.COMPUTED, valid.mode());

        // The broker now only offers German venues: the volume filter cannot be checked for anyone.
        List<String> isins = new ArrayList<>(series.keySet());
        for (String isin : isins) {
            DailySeries old = series.get(isin);
            // Only the candidates that are not already out for another reason stay open.
            series.put(isin, new DailySeries(isin, old.instrumentId(), old.symbol(), old.name(), "",
                    new Listing(new ListingId(isin + "@TGT"), old.instrumentId(), "TGT", "Tradegate", "EUR", BigDecimal.ONE), false,
                    old.since(), bars(280, LAST, 9, -3.0, 900), CLOCK.instant()));
        }
        Screeners.Outcome second = screeners.refresh(pullback);
        assertFalse(second.accepted());
        assertTrue(second.message().startsWith("Nur 0 von 6 Mitgliedern von S&P 500 ließen sich bewerten. Für 6 Mitglieder liefert die "
                + "Brokerverbindung keinen Handelsplatz in USD"), second.message());
        assertTrue(second.message().endsWith("Der letzte gültige Stand bleibt erhalten."), second.message());
        assertEquals(valid, second.current().orElseThrow());
        assertEquals(valid, screeners.latest(pullback.id()).orElseThrow());
    }

    @Test void withoutConnectionAndWithoutStoredBarsTheUserIsAskedToLogIn() {
        standardIndex();
        series.clear();
        online = false;
        ScreenerException refused = assertThrows(ScreenerException.class, () -> screener.fetch(pullback));
        assertEquals("Nur 0 von 6 Mitgliedern von S&P 500 ließen sich bewerten. Die Kurshistorien kommen über die Brokerverbindung. "
                + "Bitte zuerst anmelden.", refused.getMessage());
    }

    @Test void storedBarsAreEnoughWithoutConnectionAndTheRunSaysSo() {
        standardIndex();
        online = false;
        ScreenerTable table = screener.fetch(pullback);
        assertEquals(2, table.rows().size());
        assertEquals(List.of("Ohne Brokerverbindung aus gespeicherten Kursen berechnet."), table.notes());
    }

    @Test void aFailingSourceIsReportedWithItsReason() {
        standardIndex();
        failure = new IllegalStateException("Zeitüberschreitung");
        ScreenerException refused = assertThrows(ScreenerException.class, () -> screener.fetch(pullback));
        assertTrue(refused.getMessage().endsWith("Für 6 Mitglieder fehlen Kurse oder die Historie ist zu kurz (Zeitüberschreitung)."), refused.getMessage());
    }

    @Test void noHitsIsAValidEmptyResult() {
        member("US0000000C33", "Gammatest Ltd", "CCCT", true, bars(280, LAST, 0, 0.8, 3_000_000));
        member("US0000000E55", "Epsilontest SA", "EEET", true, bars(280, LAST, 9, -1.2, 3_000_000));
        Screeners screeners = new Screeners(List.of(screener), new InMemoryScreenerStore(), CLOCK);
        Screeners.Outcome outcome = screeners.refresh(pullback);
        assertTrue(outcome.accepted(), outcome.message());
        assertTrue(outcome.current().orElseThrow().rows().isEmpty());
    }

    @Test void filtersThatCannotBeComputedAreRefusedByName() {
        standardIndex();
        ScreenerProfile fundamental = pullback.copy("f", "mit KGV").withFilters(List.of("idx_sp500", "fa_pe_u15"));
        ScreenerException refused = assertThrows(ScreenerException.class, () -> screener.fetch(fundamental));
        assertTrue(refused.getMessage().startsWith("Der Filter fa_pe_u15 lässt sich aus Tageskursen nicht selbst berechnen."), refused.getMessage());
        assertTrue(asked.isEmpty(), "nothing is read for a profile that cannot be computed");
        assertEquals("fa_pe_u15 (nicht berechenbar)", screener.describe(fundamental).filters().get(1));

        ScreenerProfile noIndex = pullback.copy("n", "ohne Index").withFilters(List.of("ta_rsi_os40"));
        assertTrue(assertThrows(ScreenerException.class, () -> screener.fetch(noIndex)).getMessage().startsWith("Die eigene Berechnung braucht einen Indexfilter"));
        ScreenerProfile unknownIndex = pullback.copy("u", "Russell").withFilters(List.of("idx_rut", "ta_rsi_os40"));
        assertTrue(assertThrows(ScreenerException.class, () -> screener.fetch(unknownIndex)).getMessage().startsWith("Der Index rut ist für die eigene Berechnung nicht hinterlegt."));
        assertThrows(ScreenerException.class, () -> screener.read(pullback, "No.\tTicker\n1\tAAAT\n"));
        ScreenerProfile twoIndexes = pullback.copy("t", "zwei Indizes").withFilters(List.of("idx_sp500", "idx_dji", "ta_rsi_os40"));
        assertEquals("Das Profil nennt mehrere Indizes (idx_sp500, idx_dji). Die eigene Berechnung durchsucht genau einen Index.",
                assertThrows(ScreenerException.class, () -> screener.fetch(twoIndexes)).getMessage());
        assertTrue(asked.isEmpty());
    }

    @Test void aFinvizProfileIsTakenOverWithItsFiltersButWithoutItsViewAndLink() {
        ScreenerProfile finviz = new ScreenerProfile("fv", "S&P 500 · Rücksetzer", "finviz", LocalScreener.PULLBACK_FILTERS, "161", "-earningsdate");
        ScreenerProfile own = screener.adopt("own", "S&P 500 · Rücksetzer (eigene Berechnung)", finviz);
        assertEquals("local", own.provider());
        assertEquals(finviz.filters(), own.filters());
        assertEquals("", own.view());
        assertEquals(LocalScreener.SHOWN, own.extraColumns());
        assertEquals("", screener.link(own));
        // Report dates are not part of daily bars; the list starts with the largest loss instead.
        assertEquals("Tagesveränderung aufsteigend (größter Verlust zuerst)", screener.describe(own).order());
        ScreenerProfile fundamental = new ScreenerProfile("fv2", "KGV", "finviz", List.of("idx_sp500", "fa_pe_u15"), "161", "");
        assertThrows(IllegalArgumentException.class, () -> screener.adopt("x", "KGV lokal", fundamental));
    }

    @Test void theIndexMembersMustBeCollected() {
        ScreenerException refused = assertThrows(ScreenerException.class, () -> screener.fetch(pullback));
        assertEquals("Für S&P 500 sind noch keine Indexmitglieder gesammelt. Die Marktübersicht lädt sie von selbst nach.", refused.getMessage());
    }

    @Test void theDemoIndexBringsItsOwnProfileOnlyWhereItIsCollected() {
        assertEquals(List.of(LocalScreener.PULLBACK_ID), screener.presets().stream().map(ScreenerProfile::id).toList());
        IndexUniverses demo = new IndexUniverses(
                () -> new IndexCatalog(CLOCK.instant(), "Demo", "", List.of(new MarketIndex("XX0000000002", "Demo-Index 12", "", null, 1, null, List.of()))),
                isin -> Optional.of(new IndexComposition(isin, "Demo-Index 12", CLOCK.instant(), IndexComposition.Status.COMPLETE, 1,
                        List.of(new IndexMember("XX0000000A11", "Demo Chemie AG", null, null, "")), "Demo", null)));
        LocalScreener inDemo = new LocalScreener(demo, history, () -> true, new Ta4jIndicatorEngine());
        ScreenerProfile profile = inDemo.presets().get(0);
        assertEquals(LocalScreener.DEMO_PULLBACK_ID, profile.id());
        assertEquals(List.of("idx_demo", "ta_sma200_pa", "ta_rsi_os40", "ta_change_d2", "sh_avgvol_o2000"), profile.filters());
        assertEquals("Demo-Index 12", inDemo.describe(profile).universe());
        // The demo shares trade in euro at the demo's Xetra.
        Listing xetra = new Listing(new ListingId("d@XETRA"), "i-d", "XETRA", "Demo Xetra", "EUR", BigDecimal.ONE);
        series.put("XX0000000A11", new DailySeries("XX0000000A11", "i-d", "DEMO-C", "Demo Chemie AG", "", xetra, true, LAST.minusDays(400),
                bars(280, LAST, 9, -3.0, 3_000_000), CLOCK.instant()));
        ScreenerTable table = inDemo.fetch(profile);
        assertEquals(List.of("DEMO-C"), table.rows().stream().map(ScreenerRow::symbol).toList());
        assertEquals("Tagesschluss 10.03.2031 (Xetra)", table.dataAsOf());
    }

    @Test void theVolumeOfTheDayCountsWithoutAThreeMonthAverage() {
        // Listed for thirty days only: no three-month average, but the day's volume is there.
        member("US0000000G77", "Neutest Corp", "GGGT", true, bars(30, LAST, 3, -3.0, 6_000_000));
        StockMetrics metrics = StockMetrics.of(series.get("US0000000G77"), new Ta4jIndicatorEngine());
        assertTrue(Double.isNaN(metrics.averageVolume()) && Double.isNaN(metrics.relativeVolume()));
        assertEquals(6_000_000, metrics.volume(), 1e-6);
        ScreenerProfile busy = pullback.copy("b", "viel Umsatz heute").withFilters(List.of("idx_sp500", "sh_curvol_o5000", "ta_change_d2"));
        assertEquals(List.of("GGGT"), screener.fetch(busy).rows().stream().map(ScreenerRow::symbol).toList());
    }

    @Test void progressIsReportedPerMember() {
        standardIndex();
        List<LocalScreener.Progress> updates = new ArrayList<>();
        screener.onProgress(updates::add);
        screener.fetch(pullback);
        assertEquals(7, updates.size());
        assertEquals(new LocalScreener.Progress(0, 6, "Alphatest Corp"), updates.get(0));
        assertEquals(new LocalScreener.Progress(6, 6, ""), updates.get(6));
    }
}
