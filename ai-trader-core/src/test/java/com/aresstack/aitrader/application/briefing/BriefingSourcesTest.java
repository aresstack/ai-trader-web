package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EarningsRecord;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.PastReport;
import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.application.events.UpcomingEvents;
import com.aresstack.aitrader.application.news.InventedNews;
import com.aresstack.aitrader.application.news.SecurityNews;
import com.aresstack.aitrader.application.news.SymbolLookup;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.application.port.SecurityInfoPort;
import com.aresstack.aitrader.application.port.SecurityInfoStore;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.MarketPhase;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The services of the application joined to one page, with an invented market behind them. */
class BriefingSourcesTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-03-04T19:30:00Z"), ZoneOffset.UTC);
    private final Market market = new Market();
    private final ResearchServices services = new ResearchServices();
    private final List<String> collected = new ArrayList<>();
    private final Map<String, SecurityFundamentals> stored = new HashMap<>();
    private final InventedNews news = new InventedNews();
    private final SecurityInformation information = new SecurityInformation(port(), store(), () -> Duration.ofDays(1));
    private final StockBriefings briefings = new StockBriefings(CLOCK, () -> Market.MAP, Runnable::run);
    private BriefingFacts facts;
    private Subject subject;

    private void connect() {
        MarketOverview overview = new MarketOverview(query -> List.of(), instrument -> List.of(Market.listing(instrument.isin(), "FX", "USD")),
                (listing, request) -> new HistoricalDataSnapshot(listing, request.period(), List.of(candle("2026-03-02T23:00:00Z", "1.10"), candle("2026-03-03T23:00:00Z", "1.12")), null, null),
                null, () -> List.of());
        services.provide(DailyHistory.class, market);
        services.provide(EventCalendar.class, new EventCalendar(CLOCK));
        services.provide(SymbolLookup.class, instrument -> instrument.isin().startsWith("US") ? new SymbolMatch("DMO", true, "") : SymbolMatch.none(""));
        services.provide(SecurityNews.class, news);
        new BriefingSources(CLOCK, overview, information, () -> Market.MAP, Market.DIRECTORY, List.of(), services, product -> null).connect(briefings);
    }

    private void look(Instrument instrument) {
        briefings.watch(Subject.of(instrument, null, Market.MAP), (changed, known) -> {
            subject = changed;
            facts = known;
        });
    }

    private static Candle candle(String time, String close) {
        BigDecimal value = new BigDecimal(close);
        return new Candle(Instant.parse(time), value, value, value, value, 0);
    }

    private static DailySeries prices(String isin, String name, double percent) {
        return Market.series(isin, name, "USD", Market.quiet(40, 100, percent));
    }

    @Test void aSharesPageIsFilledFromAllServices() {
        market.source.put("us|" + Market.CHIP, prices(Market.CHIP, "Demo Chip Corp", -4));
        market.source.put("us|" + Market.CHIP_B, prices(Market.CHIP_B, "Beta Silicon", -3));
        market.source.put("us|" + Market.IRISH_CHIP, prices(Market.IRISH_CHIP, "Emerald Devices", -2));
        market.source.put("de|" + Market.GERMAN_CHIP, prices(Market.GERMAN_CHIP, "Demo Halbleiter AG", -1));
        market.source.put("index|" + Market.SP500, prices(Market.SP500, "S&P 500", -0.5));
        news.entries = List.of(InventedNews.entry("n1", CLOCK.instant().minusSeconds(3600), "Demo Chip senkt die Prognose", "Demo Agentur", "I-" + Market.CHIP),
                InventedNews.entry("n2", CLOCK.instant().minusSeconds(60), "Etwas über eine andere Firma", "Demo Agentur", "I-ANDERE"));
        connect();
        look(Market.share(Market.CHIP, "Demo Chip Corp"));
        assertFalse(facts.loading());
        assertEquals(40, facts.value(BriefingFacts.PRICES).orElseThrow().bars().size());
        assertEquals("S&P 500", facts.value(BriefingFacts.MARKET).orElseThrow().name());
        BriefingFacts.Neighbourhood around = facts.value(BriefingFacts.PEERS).orElseThrow();
        assertEquals("Halbleiter", around.industry());
        assertEquals(5, around.neighbours().size());
        assertNotNull(around.neighbours().stream().filter(peer -> peer.isin().equals(Market.IRISH_CHIP)).findFirst().orElseThrow().series(), "in New York gelesen, obwohl die ISIN irisch ist");
        assertTrue(market.asked.contains("de|" + Market.GERMAN_CHIP));
        assertTrue(collected.containsAll(List.of(Market.CHIP, Market.CHIP_B)), "auch die Vergleichsfirmen bekommen ihre Zahlen");
        assertEquals(List.of("Demo Chip senkt die Prognose"), facts.value(BriefingFacts.NEWS).orElseThrow().stream().map(NewsRanking.Ranked::headline).toList());
        assertEquals(List.of("FULL Demo Chip Corp"), news.asked, "wer die Seite ansieht, bekommt alles, was es gibt");
        StockBriefing page = StockBriefing.of(subject, facts, null, CLOCK.instant());
        assertEquals("Halbleiter", page.explanations().getFirst().sector());
        assertEquals("Demo Chip senkt die Prognose", page.explanations().getFirst().reason());
        // A second look asks nobody twice for the figures of the other companies.
        int before = collected.size();
        briefings.refresh(subject);
        assertTrue(collected.size() <= before + 1, collected.toString());
    }

    @Test void headlinesTheProgramHasAreThereWhenNoSourceAnswers() {
        news.reached = false;
        news.entries = List.of(InventedNews.entry("n0", CLOCK.instant().minusSeconds(90_000), "Von gestern", "Demo", Market.CHIP));
        connect();
        look(Market.share(Market.CHIP, "Demo Chip Corp"));
        assertEquals("Von gestern", facts.value(BriefingFacts.NEWS).orElseThrow().getFirst().headline());
        assertEquals("", facts.fact(BriefingFacts.NEWS).problem());
        look(Market.share(Market.CHIP_B, "Beta Silicon"));
        assertEquals("Nachrichten sind gerade nicht erreichbar.", facts.fact(BriefingFacts.NEWS).problem(), "an empty list would say that nothing happened");
    }

    @Test void aHeadlineThatComesInReachesTheOpenPage() {
        connect();
        look(Market.share(Market.CHIP, "Demo Chip Corp"));
        assertEquals(List.of(), facts.value(BriefingFacts.NEWS).orElse(List.of()));
        news.told(InventedNews.entry("n1", CLOCK.instant().minusSeconds(5), "Demo Chip übernimmt Konkurrenten", "Demo", Market.CHIP));
        assertEquals("Demo Chip übernimmt Konkurrenten", facts.value(BriefingFacts.NEWS).orElseThrow().getFirst().headline());
        assertEquals(1, news.asked.size(), "a source is not asked again for it: " + news.asked);
    }

    /** The ideas go through dozens of shares; the sources with a small allowance are for the one the user looks at. */
    @Test void aPageNobodyLooksAtAsksOnlyTheSourcesWithoutALimit() {
        connect();
        briefings.complete(Subject.of(Market.share(Market.CHIP, "Demo Chip Corp"), null, Market.MAP), Duration.ofSeconds(1));
        assertEquals(List.of("FREE Demo Chip Corp"), news.asked);
    }

    @Test void whatAnotherWindowReadsReachesThePage() {
        connect();
        look(Market.share(Market.CHIP, "Demo Chip Corp"));
        Instant first = facts.value(BriefingFacts.COMPANY).orElseThrow().getFirst().collectedAt();
        information.refreshFundamentals(Market.CHIP);
        assertTrue(facts.value(BriefingFacts.COMPANY).orElseThrow().getFirst().collectedAt().isAfter(first));
    }

    @Test void theCalendarKnowsTheFormerReportsAndTheNextOne() {
        PastReport november = new PastReport(LocalDate.of(2025, 11, 6), MarketPhase.AFTER_CLOSE, "", null, ReportReactions.Surprise.BETTER, OptionalDouble.of(4), null, false, "");
        PastReport february = new PastReport(LocalDate.of(2026, 2, 5), MarketPhase.AFTER_CLOSE, "", null, ReportReactions.Surprise.WORSE, OptionalDouble.of(-9), null, false, "");
        CalendarEntry next = Samples.entry(EventKind.EARNINGS_RELEASE, LocalDate.of(2026, 5, 7), MarketPhase.UNKNOWN, EventStatus.ESTIMATED, null);
        List<EarningsRecord> known = new ArrayList<>();
        List<Runnable> listeners = new ArrayList<>();
        services.provide(UpcomingEvents.class, new UpcomingEvents() {
            @Override public List<UpcomingEvent> between(Instrument instrument, LocalDate from, LocalDate to) { return List.of(); }
            @Override public Optional<UpcomingEvent> nextReport(Instrument instrument) {
                return Optional.of(new UpcomingEvent(UpcomingEvent.Type.REPORT, next.timing().date(), null, true, "", "", null, Optional.of(next)));
            }
            @Override public boolean reportsKnown(Instrument instrument, LocalDate to) { return true; }
            @Override public List<UpcomingEvent> market(LocalDate from, LocalDate to) { return List.of(); }
            @Override public Optional<EarningsRecord> history(Instrument instrument) { return known.stream().findFirst(); }
            @Override public Optional<EarningsRecord> readHistory(Instrument instrument) {
                assertEquals(Market.CHIP, instrument.isin());
                known.add(record(november));
                return history(instrument);
            }
            @Override public AutoCloseable onChange(Runnable listener) {
                listeners.add(listener);
                return () -> { };
            }
        });
        connect();
        look(Market.share(Market.CHIP, "Demo Chip Corp"));
        assertEquals(List.of(november), facts.value(BriefingFacts.REPORTS).orElseThrow().reports());
        assertEquals("voraussichtlich um den 7. Mai", StockBriefing.of(subject, facts, null, CLOCK.instant()).dates().dates().getFirst().when(LocalDate.of(2026, 3, 4)));
        // The calendar has read a new report in the meantime, for whatever window.
        known.set(0, record(february, november));
        listeners.forEach(Runnable::run);
        assertEquals(List.of(february, november), facts.value(BriefingFacts.REPORTS).orElseThrow().reports());
    }

    @Test void whatGoesOnInTheWorldComesFromWhoeverFollowsIt() {
        WorldAround world = new WorldAround("Gegenwind durch einen Vorgang", "Übliche Zusammenhänge.", List.of(new WorldAround.Event("zoelle", "Zölle auf Halbleiter",
                "Zölle kommen", "↘ Gegenwind", "belegt", "Die Einfuhr wird teurer.", "")), List.of());
        List<String> asked = new ArrayList<>();
        connect();
        look(Market.share(Market.CHIP, "Demo Chip Corp"));
        assertFalse(facts.fact(BriefingFacts.WORLD).known(), "without anybody who follows the world the page is there all the same");
        services.provide(WorldAround.Source.class, new WorldAround.Source() {
            @Override public Optional<WorldAround> known(Instrument company) { return Optional.empty(); }
            @Override public Optional<WorldAround> read(Instrument company) {
                asked.add(company.isin());
                return Optional.of(world);
            }
        });
        briefings.refresh(subject);
        assertEquals(world, facts.value(BriefingFacts.WORLD).orElseThrow());
        assertEquals(List.of(Market.CHIP), asked);
        String told = BriefingDigest.text(StockBriefing.of(subject, facts, null, CLOCK.instant()), "");
        assertTrue(told.contains("Weltlage: Gegenwind durch einen Vorgang") && told.contains("- Zölle auf Halbleiter [zoelle] (Zölle kommen): ↘ Gegenwind, belegt. Die Einfuhr wird teurer."), told);
    }

    private static EarningsRecord record(PastReport... reports) {
        return new EarningsRecord(EventSubject.company("DMO", Market.CHIP, "Demo Chip Corp"), List.of(reports), "", CLOCK.instant());
    }

    @Test void anIndexReadsItsMembers() {
        for (var member : Market.MAP.index(Market.SP500).orElseThrow().members().orElseThrow().members()) {
            market.source.put("us|" + member.isin(), prices(member.isin(), member.name(), 1));
            market.disk.put("us|" + member.isin(), prices(member.isin(), member.name(), 1));
        }
        connect();
        look(new Instrument("SPX", "S&P 500", "", "PKT", Market.SP500, "", BigDecimal.ONE, List.of(), "", "Index", ""));
        assertEquals("6 von 6 im Plus", facts.value(BriefingFacts.MEMBERS).orElseThrow().breadth());
        assertTrue(market.asked.contains("index|" + Market.SP500));
        assertTrue(facts.value(BriefingFacts.PEERS).isEmpty() && facts.value(BriefingFacts.COMPANY).isEmpty(), "ein Index hat weder Bilanz noch Nachbarn");
        assertTrue(facts.fact(BriefingFacts.CALENDAR).known());
    }

    @Test void aSecurityWithoutAnIsinIsReadAtItsListing() {
        connect();
        look(new Instrument("EURUSD", "Euro / Dollar", "", "USD", "", "", BigDecimal.ONE, List.of(), "", "Devisen", ""));
        DailySeries series = facts.value(BriefingFacts.PRICES).orElseThrow();
        assertEquals(List.of("1.10", "1.12"), series.bars().stream().map(bar -> bar.close().toPlainString()).toList());
        assertEquals(java.time.LocalDate.of(2026, 3, 4), series.bars().getLast().session(), "der Broker datiert Tageskerzen auf Mitternacht in Berlin");
        assertNull(facts.fact(BriefingFacts.PEERS).value());
    }

    // ── Stand-ins ─────────────────────────────────────────────

    private SecurityInfoPort port() {
        return new SecurityInfoPort() {
            private long number;

            @Override public SecurityFundamentals collectFundamentals(String isin) {
                collected.add(isin);
                return new SecurityFundamentals(isin, "", "Demo", Instant.now().plusSeconds(++number), "Demo", "", DataAvailability.AVAILABLE, false, null,
                        List.of(Samples.years("Ergebnis je Aktie", "USD", 1, 2, 3)), List.of(), null);
            }

            @Override public AnalystOpinions collectAnalysts(String isin) {
                return new AnalystOpinions(isin, "Demo", Instant.now(), "Demo", "", DataAvailability.LOGIN_REQUIRED, false, null, List.of(), null);
            }
        };
    }

    private SecurityInfoStore store() {
        return new SecurityInfoStore() {
            private AnalystOpinions opinions;

            @Override public Optional<SecurityFundamentals> latestFundamentals(String isin) { return Optional.ofNullable(stored.get(isin)); }
            @Override public List<SecurityFundamentals> fundamentalsHistory(String isin) { return latestFundamentals(isin).stream().toList(); }
            @Override public void appendFundamentals(SecurityFundamentals snapshot) { stored.put(snapshot.isin(), snapshot); }
            @Override public Optional<AnalystOpinions> latestAnalysts(String isin) { return Optional.ofNullable(opinions); }
            @Override public List<AnalystOpinions> analystHistory(String isin) { return List.of(); }
            @Override public void appendAnalysts(AnalystOpinions snapshot) { opinions = snapshot; }
        };
    }
}
