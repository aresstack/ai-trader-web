package com.aresstack.aitrader.application.pullback;

import com.aresstack.aitrader.application.news.InventedNews;
import com.aresstack.aitrader.application.news.SymbolLookup;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.application.pullback.CauseSource.Effort;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.news.NewsEntry;
import com.aresstack.aitrader.domain.news.NewsEvidence;
import com.aresstack.aitrader.domain.news.NewsLink;
import com.aresstack.aitrader.domain.news.NewsTimePrecision;
import com.aresstack.aitrader.domain.pullback.CauseReport;
import com.aresstack.aitrader.domain.pullback.PullbackStock;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the program's news say about the reason of a fall. Company, publishers and headlines are invented. */
class CauseSourcesTest {
    private static final Instant NOON = Instant.parse("2026-03-10T12:00:00Z"), FROM = NOON.minus(Duration.ofDays(1)), UNTIL = NOON.plus(Duration.ofHours(9));
    private static final PullbackStock STOCK = new PullbackStock("USDEMO000010", "Halden Micro Inc.", new Instrument("HALDEN", "Halden Micro Inc.", "HMI", "USD", "USDEMO000010", "", null, List.of()),
            new Listing(new ListingId("HALDEN.N"), "HALDEN", "NYSE", "Demo NYSE", "USD", null), "", "us");
    private final InventedNews news = new InventedNews();
    private SymbolMatch symbol = new SymbolMatch("HMI", true, "");

    private CauseSource.Answer ask(Effort effort) {
        SymbolLookup symbols = instrument -> symbol;
        return CauseSources.news(effort, () -> news, symbols).reports(STOCK, FROM, UNTIL);
    }

    private List<CauseReport> reports(Effort effort) {
        return ask(effort).candidates().stream().map(CauseCandidate::report).toList();
    }

    private static NewsEntry elsewhere(String id, Instant time, NewsTimePrecision precision, String title, boolean certain) {
        return new NewsEntry(new NewsHeadline("ext:" + id, time, title, "Demo Wire", List.of("HALDEN")),
                List.of(new NewsEvidence("wire", id, "Demo Wire", title, "https://demo.invalid/" + id, precision == NewsTimePrecision.EXACT ? time : null, null)),
                List.of(), null, null, List.of(NewsLink.company("USDEMO000010", certain)), "en", NOON, precision);
    }

    /** What is known costs nothing, a dozen stocks may be asked about, and the one the user looks at gets everything. */
    @Test void howMuchIsAskedFollowsTheEffort() {
        news.entries = List.of(InventedNews.entry("b1", NOON, "Halden Micro senkt Prognose", "Agentur", "HALDEN"));
        assertEquals(1, reports(Effort.NONE).size());
        assertEquals(List.of(), news.asked);
        assertEquals(1, reports(Effort.REQUEST).size());
        assertEquals(1, reports(Effort.SCARCE).size());
        assertEquals(List.of("FREE Halden Micro Inc.", "FULL Halden Micro Inc."), news.asked);
        assertEquals(List.of("Gelesene Nachrichten", "Nachrichten", "Nachrichtensuche"),
                List.of(Effort.values()).stream().map(effort -> CauseSources.news(effort, () -> null, SymbolLookup.none()).name()).toList());
        assertEquals(List.of(), CauseSources.news(Effort.REQUEST, () -> null, SymbolLookup.none()).reports(STOCK, FROM, UNTIL).candidates());
    }

    /** The broker's report is opened in the program, any other at its address; each report of a story counts by itself. */
    @Test void everyReportOfAStoryIsEvidence() {
        NewsEntry broker = InventedNews.entry("b1", NOON, "Halden Micro senkt Prognose", "Agentur", "HALDEN");
        news.entries = List.of(broker.with(null, List.of(elsewhere("cut", NOON.minusSeconds(600), NewsTimePrecision.EXACT, "Halden Micro cuts forecast", true))));
        List<CauseReport> found = reports(Effort.REQUEST);
        assertEquals(List.of("broker:b1", "news:ext:cut"), found.stream().map(CauseReport::id).toList());
        assertEquals(List.of("", "https://demo.invalid/cut"), found.stream().map(CauseReport::url).toList());
        assertEquals(List.of("Agentur", "Demo Wire"), found.stream().map(CauseReport::source).toList());
        assertEquals(NOON, found.getFirst().at());
        assertTrue(found.stream().allMatch(CauseReport::certain));
    }

    @Test void onlyWhatWasPublishedInTheTimeOfTheFallCounts() {
        news.entries = List.of(InventedNews.entry("late", UNTIL.plusSeconds(1), "Halden Micro senkt Prognose", "Agentur", "HALDEN"),
                elsewhere("day", Instant.parse("2026-03-10T05:00:00Z"), NewsTimePrecision.DAY, "Halden Micro sued", true),
                elsewhere("seen", NOON, NewsTimePrecision.OBSERVED, "Halden Micro in trouble", true));
        List<CauseReport> found = reports(Effort.REQUEST);
        assertEquals(List.of("news:ext:day"), found.stream().map(CauseReport::id).toList(), "what was only seen at some time explains nothing");
        assertNull(found.getFirst().at());
        assertEquals(LocalDate.of(2026, 3, 10), found.getFirst().day());
    }

    @Test void aNamesakeIsNotCertain() {
        news.entries = List.of(elsewhere("one", NOON, NewsTimePrecision.EXACT, "Chip maker files for bankruptcy", false),
                elsewhere("two", NOON, NewsTimePrecision.EXACT, "Halden Micro files for bankruptcy", false));
        assertEquals(List.of(false, true), reports(Effort.REQUEST).stream().map(CauseReport::certain).toList(), "the headline that names it is about it");
    }

    @Test void whyNothingWasFoundIsSaid() {
        news.silent = List.of("Drahtdienst: zu viele Abfragen (HTTP 429)");
        assertEquals(List.of("Drahtdienst: zu viele Abfragen (HTTP 429)"), ask(Effort.REQUEST).silent());
        news.reached = false;
        symbol = SymbolMatch.none("");
        assertEquals(List.of("Drahtdienst: zu viele Abfragen (HTTP 429)", "Nachrichten: gerade keine Quelle erreichbar",
                "US-Nachrichten: zu Halden Micro Inc. ist kein Börsenkürzel bekannt"), ask(Effort.REQUEST).silent());
        assertFalse(ask(Effort.SCARCE).silent().stream().anyMatch(reason -> reason.startsWith("US-Nachrichten")), "said once");
        assertEquals(List.of(), ask(Effort.NONE).silent(), "nobody was asked");
    }

    /** A large company has more reports on such a day than are kept. */
    @Test void theReportThatExplainsTheFallIsAmongThoseThatAreKept() {
        List<NewsEntry> many = new ArrayList<>();
        for (int i = 0; i < 100; i++) many.add(InventedNews.entry("p" + i, NOON.minusSeconds(i), "Halden Micro opens office " + i, "Agentur", "HALDEN"));
        many.add(InventedNews.entry("why", NOON.minusSeconds(200), "Halden Micro cuts full-year forecast", "Agentur", "HALDEN"));
        news.entries = many;
        List<CauseReport> kept = reports(Effort.REQUEST);
        assertEquals(CauseResearch.MOST, kept.size());
        assertEquals("broker:why", kept.getFirst().id());
    }
}
