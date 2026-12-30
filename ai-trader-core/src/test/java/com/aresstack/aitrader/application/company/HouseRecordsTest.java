package com.aresstack.aitrader.application.company;

import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.port.SecurityInfoPort;
import com.aresstack.aitrader.application.port.SecurityInfoStore;
import com.aresstack.aitrader.application.sources.NotCovered;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.AnalystReport;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.HouseComparison;
import com.aresstack.aitrader.domain.HouseRecord;
import com.aresstack.aitrader.domain.OtherCall;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Invented houses, shares and rates. */
class HouseRecordsTest {
    private static final String ISIN = "DE0000000001";
    private static final LocalDate DAY = LocalDate.of(2026, 12, 14);

    private final Kept store = new Kept();
    private final Pages pages = new Pages();
    private final Ticking clock = new Ticking();
    private final List<Runnable> background = new ArrayList<>();
    private final SecurityInformation information = information();
    private final AtomicInteger changes = new AtomicInteger();

    private SecurityInformation information() {
        return new SecurityInformation(pages, store, () -> Duration.ofDays(7), background::add, clock);
    }

    private void work() {
        while (!background.isEmpty()) background.remove(0).run();
    }

    @Test void oneReportAndTheComparisonAnswerForAllHouses() {
        pages.comparison = new HouseComparison(List.of(record("Demo Bank", "61.2", 80), record("DEMO CAPITAL MARKETS", "40", 12)), "So zählt der Anbieter.");
        information.houses().onChange(changes::incrementAndGet);
        information.houses().look(rated(call("Demo Research", 3), call("Demo Bank", 1), call("Demo Capital Markets", 2)));
        assertTrue(information.houses().of("Demo Bank").isEmpty(), "nobody waits for it");
        work();
        assertEquals(List.of("report Demo Research", "comparison"), pages.asked, "the newest call leads to the comparison, and nobody is left to ask for");
        assertEquals(new BigDecimal("61.2"), information.houses().of("Demo Bank").orElseThrow().hitRate());
        assertEquals(12, information.houses().of("Demo Capital Markets").orElseThrow().forecasts());
        assertEquals("So zählt der Anbieter.", information.houses().explanation());
        assertEquals(2, changes.get(), "once for the report, once for the comparison");

        information.houses().look(rated(call("Demo Bank", 5)));
        assertTrue(background.isEmpty(), "known houses cost nothing");
        SecurityInformation next = information();
        assertEquals(80, next.houses().of("Demo Bank").orElseThrow().forecasts(), "known after a restart, too");
        clock.now = clock.now.plus(Duration.ofDays(8));
        next.houses().look(rated(call("Demo Bank", 5)));
        assertEquals(1, background.size(), "after a week it is read anew");
        assertEquals(new BigDecimal("61.2"), next.houses().of("Demo Bank").orElseThrow().hitRate(), "and the old one stands until then");
    }

    @Test void withoutAComparisonEveryHouseCostsOnePage() {
        information.houses().look(rated(call("Demo Bank", 1), call("Demo Bank", 4), call("Demo Research", 2), call("", 6), unlinked("Demo Haus")));
        work();
        assertEquals(List.of("report Demo Bank", "comparison", "report Demo Research"), pages.asked, "the newest call of each house that has a page");
        assertEquals("", information.houses().explanation());
        assertEquals(DAY.plusDays(4), store.reports(ISIN).get(0).date(), "what was read is kept for whoever opens it");
    }

    @Test void whatIsLookedAtNowGoesFirst() {
        information.houses().look(rated(call("Demo Bank", 1), call("Demo Research", 2)));
        information.houses().look(new AnalystOpinions("DE0000000002", "", Instant.EPOCH, "", "", DataAvailability.AVAILABLE, true, null, List.of(call("Demo Haus", 1)), null));
        assertEquals(1, background.size(), "one after the other");
        work();
        assertEquals("report Demo Haus", pages.asked.get(0));
        assertEquals(4, pages.asked.size(), "three houses and the comparison");
    }

    @Test void aFailureStopsUntilTheNextLoginOrForAnHour() {
        pages.failure = new IllegalStateException("Dafür musst du bei comdirect angemeldet sein.");
        information.houses().look(rated(call("Demo Bank", 1), call("Demo Research", 2)));
        work();
        assertEquals(1, pages.asked.size(), "what stopped one page stops the next one, too");
        information.houses().look(rated(call("Demo Bank", 1)));
        assertTrue(background.isEmpty());
        pages.failure = null;
        clock.now = clock.now.plusSeconds(60);
        pages.login = clock.now;
        information.houses().look(rated(call("Demo Bank", 1)));
        work();
        assertTrue(information.houses().of("Demo Bank").isPresent());

        pages.failure = new IllegalStateException("Zeitüberschreitung");
        information.houses().look(rated(call("Demo Haus", 1)));
        work();
        pages.failure = null;
        clock.now = clock.now.plus(Duration.ofMinutes(61));
        information.houses().look(rated(call("Demo Haus", 1)));
        assertEquals(1, background.size());
    }

    @Test void aProviderWithoutRatesIsNotAskedForEver() {
        pages.silent = true;
        information.houses().look(rated(call("A Bank", 9), call("B Bank", 8), call("C Bank", 7), call("D Bank", 6)));
        work();
        assertEquals(3, pages.asked.stream().filter(page -> page.startsWith("report")).count());
        information.houses().look(rated(call("E Bank", 9)));
        assertTrue(background.isEmpty());
        assertTrue(information.houses().of("A Bank").isEmpty());
    }

    @Test void theBestHouseComesFirst() {
        information.houses().learn(record("Demo Bank", "61.20", 80));
        information.houses().learn(record("Demo Research", "61.2", 4));
        information.houses().learn(record("Demo Haus", "72", 3));
        List<AnalystRating> ranked = List.of(call("Unbekannt", 9), call("Demo Bank", 1), call("Demo Research", 2), call("Demo Haus", 0), call("Fremd", 10)).stream()
                .sorted(information.houses().ranking()).toList();
        assertEquals(List.of("Demo Haus", "Demo Research", "Demo Bank", "Fremd", "Unbekannt"), ranked.stream().map(AnalystRating::house).toList(),
                "by the rate, then by the day; how many forecasts there were moves nothing");
    }

    @Test void theComparisonKeepsTheCallsOfTheLastReport() {
        OtherCall other = new OtherCall(DAY, "Muster", "", null, null, "", "Demo Bank belässt Muster", "");
        information.houses().learn(new HouseRecord("Demo Bank", 80, new BigDecimal("61.2"), List.of(other), clock.now));
        information.houses().learn(record("Demo Bank", "62", 81));
        assertEquals(List.of(other), information.houses().of("DEMO BANK").orElseThrow().others());
        assertEquals(81, information.houses().of("Demo Bank").orElseThrow().forecasts());
        information.houses().learn(new HouseRecord("Demo Haus", null, null, List.of(), clock.now));
        assertTrue(information.houses().of("Demo Haus").isEmpty(), "nothing was learnt");
    }

    // ── Helpers ────────────────────────────────────────────────

    private HouseRecord record(String name, String rate, int forecasts) {
        return new HouseRecord(name, forecasts, new BigDecimal(rate), List.of(), clock.now);
    }

    private static AnalystRating call(String house, int day) {
        return new AnalystRating(house, DAY.plusDays(day), null, "Kaufen", null, null, "", house + " hebt Beispiel", null, null, null, null, "https://example.test/" + day);
    }

    private static AnalystRating unlinked(String house) {
        return new AnalystRating(house, DAY, null, "Kaufen", null, null, "", house + " hebt Beispiel");
    }

    private static AnalystOpinions rated(AnalystRating... ratings) {
        return new AnalystOpinions(ISIN, "Beispiel SE", Instant.EPOCH, "Seite", "", DataAvailability.AVAILABLE, true, null, List.of(ratings), null);
    }

    private static final class Ticking extends Clock {
        private Instant now = Instant.parse("2026-12-30T08:00:00Z");

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    private final class Pages implements SecurityInfoPort {
        private final List<String> asked = new ArrayList<>();
        private HouseComparison comparison = HouseComparison.NONE;
        private RuntimeException failure;
        private boolean silent;
        private Instant login;

        @Override public SecurityFundamentals collectFundamentals(String isin) { throw new UnsupportedOperationException(); }
        @Override public AnalystOpinions collectAnalysts(String isin) { throw new UnsupportedOperationException(); }

        @Override public AnalystReport collectReport(String isin, AnalystRating rating) {
            asked.add("report " + rating.house());
            if (failure != null) throw failure;
            if (rating.house().equals("C Bank")) throw new NotCovered("kein Bericht");
            HouseRecord house = silent ? HouseRecord.UNKNOWN : new HouseRecord("DEMO B..", 50, new BigDecimal("55"), List.of(), clock.now);
            return new AnalystReport(rating.note(), "Text", "", rating.house(), rating.date(), null, house, clock.now);
        }

        @Override public HouseComparison compareHouses(String isin, AnalystRating rating) {
            asked.add("comparison");
            return comparison;
        }

        @Override public Optional<Instant> authenticatedSince() { return Optional.ofNullable(login); }
    }

    private static final class Kept implements SecurityInfoStore {
        private final Map<String, List<AnalystReport>> reports = new HashMap<>();
        private HouseComparison houses = HouseComparison.NONE;

        @Override public Optional<SecurityFundamentals> latestFundamentals(String isin) { return Optional.empty(); }
        @Override public List<SecurityFundamentals> fundamentalsHistory(String isin) { return List.of(); }
        @Override public void appendFundamentals(SecurityFundamentals snapshot) { }
        @Override public Optional<AnalystOpinions> latestAnalysts(String isin) { return Optional.empty(); }
        @Override public List<AnalystOpinions> analystHistory(String isin) { return List.of(); }
        @Override public void appendAnalysts(AnalystOpinions snapshot) { }
        @Override public List<AnalystReport> reports(String isin) { return reports.getOrDefault(isin, List.of()); }
        @Override public void keepReport(String isin, AnalystReport report) { reports.computeIfAbsent(isin, key -> new ArrayList<>()).add(report); }
        @Override public HouseComparison houses() { return houses; }
        @Override public void keepHouses(HouseComparison now) { houses = now; }
    }
}
