package com.aresstack.aitrader.adapter.finviz.screener;

import com.aresstack.aitrader.adapter.finviz.shared.FinvizAccess;
import com.aresstack.aitrader.adapter.finviz.shared.FinvizHttp;
import com.aresstack.aitrader.application.research.screener.ScreenerPort;
import com.aresstack.aitrader.application.research.screener.InMemoryScreenerStore;
import com.aresstack.aitrader.application.research.screener.Screeners;
import com.aresstack.aitrader.domain.research.screener.EarningsDate;
import com.aresstack.aitrader.domain.research.screener.EarningsDate.Phase;
import com.aresstack.aitrader.domain.research.screener.ScreenerProfile;
import com.aresstack.aitrader.domain.research.screener.ScreenerRow;
import com.aresstack.aitrader.domain.research.screener.ScreenerRun;
import com.aresstack.aitrader.domain.research.screener.ScreenerTable;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Synthetic tables only: symbols, figures and dates are invented. */
class FinvizScreenerTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2031-03-10T21:30:00Z"), ZoneOffset.UTC);
    private static final String HEADER = "No.\tTicker\tMarket Cap\tDividend\tROE\tDebt/Eq\tOper M\tEarnings\tPrice\tChange\tVolume";
    private static final String FOUR_ROWS = "#1 / 4 Total\n" + HEADER + "\n"
            + "1\tAAAT\t38.25B\t4.51%\t21.69%\t1.25\t44.48%\tMar 12/b\t107.46\t-2.14%\t3,104,220\n"
            + "2\tBBBT\t19.17B\t4.39%\t22.16%\t1.27\t4.38%\tFeb 20/a\t91.88\t-4.21%\t5,220,100\n"
            + "3\tCCCT\t46.29B\t2.85%\t3.10%\t1.43\t16.55%\tSep 08/b\t32.62\t-2.10%\t9,871,002\n"
            + "4\tDDDT\t14.70B\t2.66%\t24.91%\t4.21\t30.74%\t-\t105.07\t-6.50%\t4,410,950\n";

    private final List<URI> requests = new ArrayList<>();
    private FinvizAccess access = FinvizAccess.none();
    private FinvizHttp.Response answer = new FinvizHttp.Response(200, "");
    private final FinvizScreener finviz = new FinvizScreener(() -> access, address -> {
        requests.add(address);
        return answer;
    }, CLOCK);
    private final InMemoryScreenerStore store = new InMemoryScreenerStore();
    private final Screeners screeners = new Screeners(finviz, store, CLOCK);

    private ScreenerProfile pullback() {
        return screeners.profile(FinvizScreener.PULLBACK_ID).orElseThrow();
    }

    /** S6-01: the original link yields exactly five filters, the Financial view and the earnings order. */
    @Test void originalLinkBecomesTheFirstProfile() {
        ScreenerProfile profile = finviz.profileFromLink("p", "Test",
                "https://finviz.com/screener/stocks?f=idx_sp500%2Cta_sma200_pa%2Cta_rsi_os40%2Cta_change_d2%2Csh_avgvol_o2000&ft=1&preset=s000000000&v=161&o=-earningsdate");
        assertEquals(List.of("idx_sp500", "ta_sma200_pa", "ta_rsi_os40", "ta_change_d2", "sh_avgvol_o2000"), profile.filters());
        assertEquals("161", profile.view());
        assertEquals("-earningsdate", profile.order());
        ScreenerPort.Description description = finviz.describe(profile);
        assertEquals(List.of("S&P 500", "Kurs über SMA 200", "RSI (14) unter 40", "Tagesverlust über 2 %",
                "Durchschnittliches Tagesvolumen über 2 Mio. Aktien (3 Monate)"), description.filters());
        assertEquals("Financial", description.view());
        assertEquals("Earnings Date absteigend", description.order());
        assertEquals("S&P 500", description.universe());
        String link = finviz.link(profile);
        assertFalse(link.contains("preset"), "the personal preset is not needed to restore the screener");
        assertEquals(profile.filters(), finviz.profileFromLink("q", "Wieder", link).filters());
        assertEquals(profile.filters(), pullback().filters(), "the preset profile is the same screener");
        assertEquals("S&P 500 · Rücksetzer", pullback().name());
    }

    @Test void linksWithEscapedAmpersandsAndForeignLinksAreHandled() {
        ScreenerProfile profile = finviz.profileFromLink("p", "Test",
                "https://finviz.com/screener/stocks?f=idx_sp500%2Cta_rsi_os30\\&v=161\\&o=-earningsdate");
        assertEquals("161", profile.view());
        assertThrows(IllegalArgumentException.class, () -> finviz.profileFromLink("p", "x", "https://example.org/screener?f=a"));
        assertThrows(IllegalArgumentException.class, () -> finviz.profileFromLink("p", "x", "https://finviz.com/quote?t=AAAT"));
    }

    /** S6-02: a second profile with RSI below 30 is stored next to the first and both come back. */
    @Test void secondProfileIsStoredIndependently() {
        ScreenerProfile first = pullback();
        List<String> filters = new ArrayList<>(first.filters());
        filters.set(filters.indexOf("ta_rsi_os40"), "ta_rsi_os30");
        ScreenerProfile second = screeners.createFrom(first, "S&P 500 · RSI unter 30", filters);

        Screeners reloaded = new Screeners(finviz, store, CLOCK);
        assertEquals(2, reloaded.profiles().size());
        assertTrue(reloaded.profile(first.id()).orElseThrow().filters().contains("ta_rsi_os40"));
        assertTrue(reloaded.profile(second.id()).orElseThrow().filters().contains("ta_rsi_os30"));
        assertTrue(finviz.describe(reloaded.profile(second.id()).get()).filters().contains("RSI (14) unter 30"));
        reloaded.delete(first.id());
        assertEquals(List.of(second.id()), new Screeners(finviz, store, CLOCK).profiles().stream().map(ScreenerProfile::id).toList());
    }

    /** S6-03: four rows without RSI or SMA columns stay four hits in source order. */
    @Test void rowsWithoutFilterColumnsAreAllTakenOverInSourceOrder() {
        Screeners.Outcome outcome = screeners.importTable(pullback(), FOUR_ROWS, false);
        assertTrue(outcome.accepted(), outcome.message());
        ScreenerRun run = outcome.current().orElseThrow();
        assertEquals(List.of("AAAT", "BBBT", "CCCT", "DDDT"), run.rows().stream().map(ScreenerRow::symbol).toList());
        assertEquals(List.of(1, 2, 3, 4), run.rows().stream().map(ScreenerRow::rank).toList());
        assertEquals(ScreenerTable.Access.MANUAL, run.mode());
        assertEquals("-6.50%", run.rows().get(3).cells().get("Change"));
        assertFalse(run.columns().contains("RSI"));
    }

    /** S6-05 at the source: dates without a year. */
    @Test void earningsCellsKeepTheirTextAndNeverGetAGuessedYear() {
        ScreenerRun run = screeners.importTable(pullback(), FOUR_ROWS, false).current().orElseThrow();
        EarningsDate coming = run.rows().get(0).earnings();
        assertEquals(LocalDate.of(2031, 3, 12), coming.date());
        assertEquals(Phase.BEFORE_OPEN, coming.phase());
        assertEquals("Mar 12/b", coming.raw());
        EarningsDate past = run.rows().get(1).earnings();
        assertEquals(LocalDate.of(2031, 2, 20), past.date());
        assertEquals(Phase.AFTER_CLOSE, past.phase());
        assertEquals(EarningsDate.Status.PAST, past.status(LocalDate.of(2031, 3, 10)));
        EarningsDate unclear = run.rows().get(2).earnings();
        assertNull(unclear.date(), "half a year away in both directions");
        assertTrue(unclear.yearUnclear());
        assertEquals(Phase.BEFORE_OPEN, unclear.phase());
        EarningsDate none = run.rows().get(3).earnings();
        assertFalse(none.known());
        assertFalse(none.yearUnclear());
    }

    @Test void yearChangeIsResolvedWhenOneCandidateIsClearlyClosest() {
        LocalDate lateDecember = LocalDate.of(2030, 12, 22);
        assertEquals(LocalDate.of(2031, 1, 14), FinvizEarnings.parse("Jan 14/a", lateDecember).date());
        assertEquals(LocalDate.of(2030, 11, 24), FinvizEarnings.parse("Nov 24/b", lateDecember).date());
        assertNull(FinvizEarnings.parse("Jun 30", lateDecember).date());
        assertEquals(LocalDate.of(2030, 12, 22), FinvizEarnings.parse("12/22/2030 8:30:00 AM", lateDecember).date());
        assertEquals(Phase.BEFORE_OPEN, FinvizEarnings.parse("12/22/2030 8:30:00 AM", lateDecember).phase());
        assertEquals(Phase.AFTER_CLOSE, FinvizEarnings.parse("12/22/2030 4:30:00 PM", lateDecember).phase());
        assertEquals(Phase.UNKNOWN, FinvizEarnings.parse("12/22/2030", lateDecember).phase());
        assertFalse(FinvizEarnings.parse("irgendwas", lateDecember).known());
    }

    /** S6-07: a stated hit count with an empty table is a read error; confirmed zero hits empty the list. */
    @Test void announcedHitsWithoutRowsAreAReadErrorButConfirmedZeroIsValid() {
        assertTrue(screeners.importTable(pullback(), FOUR_ROWS, false).accepted());

        Screeners.Outcome broken = screeners.importTable(pullback(), "#1 / 4 Total\n" + HEADER + "\n", false);
        assertFalse(broken.accepted());
        assertTrue(broken.message().contains("Lesefehler"), broken.message());
        assertEquals(4, broken.current().orElseThrow().rows().size(), "the last valid run stays");
        assertEquals(4, screeners.latest(pullback().id()).orElseThrow().rows().size());

        Screeners.Outcome headerOnly = screeners.importTable(pullback(), HEADER + "\n", false);
        assertFalse(headerOnly.accepted(), "no rows and no statement about the total");

        Screeners.Outcome zero = screeners.importTable(pullback(), "#0 / 0 Total\n" + HEADER + "\n", false);
        assertTrue(zero.accepted(), zero.message());
        assertTrue(screeners.latest(pullback().id()).orElseThrow().rows().isEmpty());

        assertTrue(screeners.importTable(pullback(), FOUR_ROWS, false).accepted());
        assertTrue(screeners.importTable(pullback(), "", true).accepted(), "the user confirms zero hits");
        assertTrue(screeners.latest(pullback().id()).orElseThrow().rows().isEmpty());
        assertEquals(4, store.runs().size(), "every accepted run is kept");
    }

    /** S6-09: a missing second page never replaces the complete result. */
    @Test void missingPageDoesNotReplaceTheCompleteResult() {
        assertTrue(screeners.importTable(pullback(), FOUR_ROWS, false).accepted());
        String firstPageOnly = "#1 / 6 Total\n" + HEADER + "\n"
                + "1\tEEET\t1B\t-\t-\t-\t-\t-\t10.00\t-2.50%\t2,500,000\n"
                + "2\tFFFT\t1B\t-\t-\t-\t-\t-\t11.00\t-2.60%\t2,600,000\n";
        Screeners.Outcome partial = screeners.importTable(pullback(), firstPageOnly, false);
        assertFalse(partial.accepted());
        assertTrue(partial.message().startsWith("2 von 6 übernommen"), partial.message());
        assertEquals("AAAT", screeners.latest(pullback().id()).orElseThrow().rows().get(0).symbol());

        String gap = HEADER + "\n1\tEEET\t1B\t-\t-\t-\t-\t-\t10.00\t-2.50%\t2,500,000\n"
                + HEADER + "\n41\tGGGT\t1B\t-\t-\t-\t-\t-\t12.00\t-2.70%\t2,700,000\n";
        Screeners.Outcome skipped = screeners.importTable(pullback(), gap, false);
        assertFalse(skipped.accepted(), "rows 2 to 40 are missing");
        assertTrue(skipped.message().contains("Unvollständig"), skipped.message());
    }

    @Test void pagesAreMergedAndRepeatedListingsKeepTheirFirstRank() {
        String pages = "#1 / 3 Total\n" + HEADER + "\n"
                + "1\tEEET\t1B\t-\t-\t-\t-\t-\t10.00\t-2.50%\t2,500,000\n"
                + "2\tFFFT\t1B\t-\t-\t-\t-\t-\t11.00\t-2.60%\t2,600,000\n"
                + HEADER + "\n"
                + "3\tGGGT\t1B\t-\t-\t-\t-\t-\t12.00\t-2.70%\t2,700,000\n"
                + "4\tEEET\t1B\t-\t-\t-\t-\t-\t10.00\t-2.50%\t2,500,000\n";
        Screeners.Outcome outcome = screeners.importTable(pullback(), pages, false);
        assertTrue(outcome.accepted(), outcome.message());
        assertEquals(List.of("EEET", "FFFT", "GGGT"), outcome.current().orElseThrow().rows().stream().map(ScreenerRow::symbol).toList());
    }

    @Test void overlappingPagesAreCompleteAndAnExportWithAGapIsNot() {
        String overlap = HEADER + "\n1\tEEET\t1B\t-\t-\t-\t-\t-\t10.00\t-2.50%\t2,500,000\n"
                + "2\tFFFT\t1B\t-\t-\t-\t-\t-\t11.00\t-2.60%\t2,600,000\n"
                + HEADER + "\n2\tFFFT\t1B\t-\t-\t-\t-\t-\t11.00\t-2.60%\t2,600,000\n"
                + "3\tGGGT\t1B\t-\t-\t-\t-\t-\t12.00\t-2.70%\t2,700,000\n";
        Screeners.Outcome joined = screeners.importTable(pullback(), overlap, false);
        assertTrue(joined.accepted(), joined.message());
        assertEquals(3, joined.current().orElseThrow().rows().size());

        access = new FinvizAccess("", "synthetic-token");
        answer = new FinvizHttp.Response(200, "\"No.\",\"Ticker\",\"Earnings Date\"\n1,\"EEET\",\"\"\n3,\"GGGT\",\"\"\n");
        Screeners.Outcome gap = screeners.refresh(pullback());
        assertFalse(gap.accepted(), "row 2 is missing in the export");
        assertEquals(3, screeners.latest(pullback().id()).orElseThrow().rows().size());
    }

    @Test void tableWithoutEarningsColumnIsReportedOnce() {
        Screeners.Outcome outcome = screeners.importTable(pullback(), "Ticker\tCompany\tPrice\nEEET\tEpsilon Corp\t10.00\nFFFT\tPhi Inc\t11.00\n", false);
        assertTrue(outcome.accepted(), outcome.message());
        assertEquals(1, outcome.current().orElseThrow().notes().size());
        assertTrue(outcome.message().contains("keine Earnings-Spalte"));
        assertEquals("Epsilon Corp", outcome.current().get().rows().get(0).company());
        assertFalse(outcome.current().get().rows().get(0).earnings().known());
    }

    @Test void textWithoutAHeaderLineIsRejected() {
        Screeners.Outcome outcome = screeners.importTable(pullback(), "EEET 10.00\nFFFT 11.00", false);
        assertFalse(outcome.accepted());
        assertTrue(outcome.message().contains("Kopfzeile"), outcome.message());
    }

    /** S6-10: one run is one request to the screener export, nothing else. */
    @Test void directRunOnlyRequestsTheScreenerExport() {
        assertFalse(finviz.directAccess());
        Screeners.Outcome without = screeners.refresh(pullback());
        assertFalse(without.accepted());
        assertTrue(requests.isEmpty(), "without the member export nothing is requested at all");

        access = new FinvizAccess("", "synthetic-token");
        answer = new FinvizHttp.Response(200, "\"No.\",\"Ticker\",\"Company\",\"Market Cap\",\"Earnings Date\",\"Price\"\n"
                + "1,\"EEET\",\"Epsilon, Inc.\",1000.5,\"3/12/2031 8:30:00 AM\",10.00\n"
                + "2,\"FFFT\",\"Phi Corp\",2000,\"3/14/2031 4:30:00 PM\",11.00\n");
        Screeners.Outcome outcome = screeners.refresh(pullback());
        assertTrue(outcome.accepted(), outcome.message());
        ScreenerRun run = outcome.current().orElseThrow();
        assertEquals(ScreenerTable.Access.DIRECT, run.mode());
        assertEquals("Epsilon, Inc.", run.rows().get(0).company());
        assertEquals(Phase.AFTER_CLOSE, run.rows().get(1).earnings().phase());

        assertEquals(1, requests.size());
        URI request = requests.get(0);
        assertEquals("elite.finviz.com", request.getHost());
        assertEquals("/export.ashx", request.getPath());
        String query = request.getQuery();
        assertTrue(query.contains("f=idx_sp500,ta_sma200_pa,ta_rsi_os40,ta_change_d2,sh_avgvol_o2000"), query);
        assertTrue(query.contains("v=161") && query.contains("o=-earningsdate"), query);
        for (String forbidden : List.of("quote", "t=", "option", "chart")) assertFalse(request.toString().contains(forbidden), forbidden);
    }

    @Test void directFailuresKeepTheLastValidRun() {
        assertTrue(screeners.importTable(pullback(), FOUR_ROWS, false).accepted());
        access = new FinvizAccess("", "synthetic-token");
        answer = new FinvizHttp.Response(429, "");
        Screeners.Outcome limited = screeners.refresh(pullback());
        assertFalse(limited.accepted());
        assertTrue(limited.message().contains("zu viele Anfragen"));
        answer = new FinvizHttp.Response(200, "<html><body>Login</body></html>");
        assertFalse(screeners.refresh(pullback()).accepted());
        assertEquals(4, screeners.latest(pullback().id()).orElseThrow().rows().size());

        answer = new FinvizHttp.Response(200, "\"No.\",\"Ticker\",\"Earnings Date\"\n");
        Screeners.Outcome empty = screeners.refresh(pullback());
        assertTrue(empty.accepted(), "the export answered with a header and no rows: confirmed zero hits");
        assertTrue(empty.current().orElseThrow().rows().isEmpty());
    }

    @Test void tokenNeverShowsInTheAccessDescription() {
        assertFalse(new FinvizAccess("", "synthetic-token").toString().contains("synthetic-token"));
    }

    /** An accepted run hands its earnings dates on: dated ones with phase, unclear years as raw text, dashes not at all. */
    @Test void acceptedRunsReportTheirEarningsDates() {
        List<com.aresstack.aitrader.domain.events.MarketEvent> seen = new ArrayList<>();
        screeners.onAccepted((profile, run) -> seen.addAll(com.aresstack.aitrader.application.research.screener.ScreenerEvents
                .of(screeners, profile, run, com.aresstack.aitrader.adapter.finviz.shared.FinvizNumbers::parse)));
        assertTrue(screeners.importTable(pullback(), FOUR_ROWS, false).accepted());
        assertEquals(List.of("AAAT", "BBBT", "CCCT"), seen.stream().map(event -> event.subject().symbol()).toList());
        com.aresstack.aitrader.domain.events.MarketEvent first = seen.get(0);
        assertEquals(LocalDate.of(2031, 3, 12), first.timing().date());
        assertEquals(com.aresstack.aitrader.domain.events.MarketPhase.BEFORE_OPEN, first.timing().phase());
        assertEquals("Mar 12/b", first.timing().rawText());
        assertEquals(0, new java.math.BigDecimal("38250000000").compareTo(first.subject().marketCap()));
        assertEquals("Finviz", first.source().name());
        assertFalse(first.source().url().contains("preset"));
        assertNull(seen.get(2).timing().date(), "a date whose year is unclear is passed on as raw text only");
        assertEquals("Sep 08/b", seen.get(2).timing().rawText());
        assertEquals(java.util.Set.of("AAAT", "BBBT", "CCCT", "DDDT"),
                com.aresstack.aitrader.application.research.screener.ScreenerEvents.currentSymbols(screeners));
        seen.clear();
        assertFalse(screeners.importTable(pullback(), "#1 / 9 Total\n" + HEADER + "\n", false).accepted());
        assertTrue(seen.isEmpty(), "a rejected run reports nothing");
    }

    /** The list shows the calendar's view of the same events: next report, past report, raw wording, ex-dividend day. */
    @Test void hitListReadsReportDatesAndExDividendDaysFromTheSharedCalendar() {
        var calendar = new com.aresstack.aitrader.application.events.EventCalendar(CLOCK);
        screeners.onAccepted((profile, run) -> calendar.record(com.aresstack.aitrader.application.research.screener.ScreenerEvents
                .of(screeners, profile, run, com.aresstack.aitrader.adapter.finviz.shared.FinvizNumbers::parse)));
        assertTrue(screeners.importTable(pullback(), FOUR_ROWS, false).accepted());
        var source = com.aresstack.aitrader.domain.events.EventSource.of("Testkalender", CLOCK.instant());
        calendar.record(List.of(com.aresstack.aitrader.domain.events.MarketEvent.of(com.aresstack.aitrader.domain.events.EventKind.EX_DIVIDEND,
                com.aresstack.aitrader.domain.events.EventSubject.ofSymbol("AAAT"),
                com.aresstack.aitrader.domain.events.EventTiming.us(LocalDate.of(2031, 3, 14), com.aresstack.aitrader.domain.events.MarketPhase.UNKNOWN),
                com.aresstack.aitrader.domain.events.EventStatus.CONFIRMED, source)));
        Instant now = CLOCK.instant();
        var next = com.aresstack.aitrader.application.research.screener.ScreenerEvents.fromCalendar(calendar, "AAAT", "", "Mar 12/b", now).orElseThrow();
        assertEquals(LocalDate.of(2031, 3, 12), next.date());
        assertEquals(Phase.BEFORE_OPEN, next.phase());
        assertTrue(next.nextReport());
        assertEquals("Finviz", next.dateSource());
        var past = com.aresstack.aitrader.application.research.screener.ScreenerEvents.fromCalendar(calendar, "BBBT", "", "Feb 20/a", now).orElseThrow();
        assertEquals(EarningsDate.Status.PAST, past.status());
        assertFalse(past.nextReport(), "a past date is never the next report");
        var unclear = com.aresstack.aitrader.application.research.screener.ScreenerEvents.fromCalendar(calendar, "CCCT", "", "Sep 08/b", now).orElseThrow();
        assertNull(unclear.date());
        assertEquals("Sep 08/b", unclear.raw());
        assertTrue(com.aresstack.aitrader.application.research.screener.ScreenerEvents.fromCalendar(calendar, "DDDT", "", "-", now).isEmpty());
        assertEquals("Ex-Dividende 14.03.2031 (Testkalender)",
                com.aresstack.aitrader.application.research.screener.ScreenerEvents.exDividend(calendar, "AAAT", "", "", now));
        assertEquals("", com.aresstack.aitrader.application.research.screener.ScreenerEvents.exDividend(calendar, "BBBT", "", "", now));
    }

    /** A hit whose drop happened on its ex-day says so, also when the list is read the morning after. */
    @Test void aPullbackOnTheExDayIsNamed() {
        // 21:30 UTC is 17:30 in New York: the figures are those of March 10. Before the next open they still are.
        assertEquals(LocalDate.of(2031, 3, 10), com.aresstack.aitrader.application.research.screener.ScreenerEvents.tradingDayOf(CLOCK.instant()));
        assertEquals(LocalDate.of(2031, 3, 10), com.aresstack.aitrader.application.research.screener.ScreenerEvents
                .tradingDayOf(Instant.parse("2031-03-11T07:00:00Z")));
        // A run on Monday morning before the open belongs to Friday.
        assertEquals(LocalDate.of(2031, 3, 7), com.aresstack.aitrader.application.research.screener.ScreenerEvents
                .tradingDayOf(Instant.parse("2031-03-10T08:00:00Z")));

        var calendar = new com.aresstack.aitrader.application.events.EventCalendar(CLOCK);
        var source = com.aresstack.aitrader.domain.events.EventSource.of("Testkalender", CLOCK.instant());
        calendar.record(List.of(com.aresstack.aitrader.domain.events.MarketEvent.of(com.aresstack.aitrader.domain.events.EventKind.EX_DIVIDEND,
                com.aresstack.aitrader.domain.events.EventSubject.ofSymbol("AAAT"),
                com.aresstack.aitrader.domain.events.EventTiming.us(LocalDate.of(2031, 3, 10), com.aresstack.aitrader.domain.events.MarketPhase.UNKNOWN),
                com.aresstack.aitrader.domain.events.EventStatus.CONFIRMED, source)
                .withDetails(new com.aresstack.aitrader.domain.events.EventDetails.Dividend(new java.math.BigDecimal("0.520"), "USD"))));
        Instant nextMorning = Instant.parse("2031-03-11T07:00:00Z");
        assertEquals("Rücksetzer am Ex-Tag 10.03.2031, Dividende 0,52 USD (Testkalender)",
                com.aresstack.aitrader.application.research.screener.ScreenerEvents.exDividend(calendar, "AAAT", "", "", nextMorning, CLOCK.instant()));
        // Without the run's time only days ahead are named, as before.
        assertEquals("", com.aresstack.aitrader.application.research.screener.ScreenerEvents.exDividend(calendar, "AAAT", "", "", nextMorning, null));
        assertEquals("", com.aresstack.aitrader.application.research.screener.ScreenerEvents.exDividend(calendar, "BBBT", "", "", nextMorning, CLOCK.instant()));
    }

    /** Sector comparison and market map mark the rows of the run accepted last. */
    @Test void theRunAcceptedLastIsOfferedAsHits() {
        var hits = com.aresstack.aitrader.application.research.screener.ScreenerEvents.hits(screeners);
        assertTrue(hits.symbols().isEmpty());
        assertEquals("", hits.profile());
        ScreenerProfile profile = pullback();
        assertTrue(screeners.importTable(profile, FOUR_ROWS, false).accepted());
        assertEquals(java.util.Set.of("AAAT", "BBBT", "CCCT", "DDDT"), hits.symbols());
        assertEquals(profile.name(), hits.profile());
        assertTrue(hits.contains("aaat"));
        // A rejected run leaves the marks of the last valid one.
        assertFalse(screeners.importTable(profile, "#1 / 9 Total\n" + HEADER + "\n", false).accepted());
        assertEquals(4, hits.symbols().size());
    }
}
