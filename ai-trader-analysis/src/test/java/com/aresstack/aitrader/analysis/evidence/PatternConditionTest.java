package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceIds;
import com.aresstack.aitrader.application.evidence.EvidenceStatus;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertField;
import com.aresstack.aitrader.domain.alerts.AlertKind;
import com.aresstack.aitrader.domain.alerts.AlertMemory;
import com.aresstack.aitrader.domain.alerts.AlertNeed;
import com.aresstack.aitrader.domain.alerts.Finding;
import com.aresstack.aitrader.domain.alerts.Happening;
import com.aresstack.aitrader.domain.alerts.Situation;
import com.aresstack.aitrader.domain.alerts.Spot;
import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.evidence.SignalDay;
import com.aresstack.aitrader.domain.evidence.Verdict;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PatternConditionTest {
    private static final Instrument SHARE = new Instrument("DEMO1", "Demo Industrie AG", "", "EUR", "DE000DEMO001", "DEMO01", BigDecimal.ONE,
            List.of(), "", "Aktie");
    private static final Instrument WARRANT = new Instrument("DEMO2", "Demo Call", "", "EUR", "DE000DEMO002", "DEMO02", BigDecimal.ONE,
            List.of(), "", "Optionsschein");
    private static final double[] HAMMER = {100, 100.6, 97, 100.5};
    /** A fall to 90, a rebound to 96, a second low and a rise beyond the rebound. */
    private static final double[] DOUBLE_BOTTOM = {6, 110, 20, 90, 8, 96, 8, 89.5, 14, 102};

    @Test void tellsOfAPatternOnTheDayItIsComplete() {
        Watch watch = new Watch("buy", Evidence.none());
        assertEquals(List.of(), watch.see(falling()));
        assertEquals(List.of("zeigt ein Kaufmuster: Hammer"), watch.see(with(falling(), HAMMER)));
        assertEquals(List.of(), watch.see(with(falling(), HAMMER)), "one look later nothing is new");
        assertEquals(List.of(), watch.see(with(falling(), HAMMER, new double[] {100.5, 101, 99.9, 100.2})), "a day later it is old");
    }

    @Test void whatWasThereWhenTheAlarmWasSetIsNoNews() {
        Watch watch = new Watch("hammer", Evidence.none());
        assertEquals(List.of(), watch.see(with(falling(), HAMMER)));
        assertEquals(List.of(), watch.see(with(falling(), HAMMER, new double[] {100.5, 101, 99.9, 100.2})));
    }

    @Test void aDayThatIsStillRunningDoesNotCount() {
        Watch watch = new Watch("hammer", Evidence.none());
        assertEquals(List.of(), watch.see(falling()));
        assertEquals(List.of(), watch.see(with(falling(), HAMMER), true), "it can still become another candle");
        assertEquals(List.of("zeigt ein Kaufmuster: Hammer"), watch.see(with(falling(), HAMMER)));
    }

    @Test void aFormationCountsWhenACloseConfirmsIt() {
        List<Candle> days = path(105, DOUBLE_BOTTOM);
        Map<Integer, String> told = new Watch("double-bottom", Evidence.none()).follow(days);
        assertEquals(List.of("zeigt ein Kaufmuster: Doppelboden"), List.copyOf(told.values()), "once, not again on every further day");
        int day = told.keySet().iterator().next();
        assertTrue(days.get(day).close().doubleValue() > 96, "beyond the rebound between the two lows");
        assertTrue(days.get(day - 1).close().doubleValue() < 96.2, "on the first day that is so");
    }

    @Test void everyBuyingPatternAlsoReportsFormations() {
        Map<Integer, String> buys = new Watch("buy", Evidence.none()).follow(path(105, DOUBLE_BOTTOM));
        assertTrue(buys.values().stream().anyMatch(text -> text.contains("Doppelboden")), buys.toString());
        assertTrue(buys.values().stream().noneMatch(text -> text.contains("Verkauf")), buys.toString());
        Map<Integer, String> sells = new Watch("sell", Evidence.none()).follow(path(105, DOUBLE_BOTTOM));
        assertFalse(sells.toString().contains("Doppelboden"), sells.toString());
    }

    @Test void whatWasMissedComesInOneMessage() {
        List<Candle> days = path(105, DOUBLE_BOTTOM);
        TreeMap<Integer, String> daily = new Watch("buy", Evidence.none()).follow(days);
        Watch away = new Watch("buy", Evidence.none());
        away.see(days.subList(0, 30));
        List<String> told = away.see(days);
        assertEquals(1, told.size());
        daily.headMap(30).clear();
        for (String text : daily.values()) {
            for (String name : text.substring(text.indexOf(": ") + 2).split(", | und ")) assertTrue(told.getFirst().contains(name), told + " without " + name);
        }
    }

    @Test void saysHowOftenThePatternWasRight() {
        Watch watch = new Watch("buy", new Measured(EvidenceIds.pattern("hammer"), 214, Verdict.NO_DIFFERENCE));
        watch.see(falling());
        watch.see(with(falling(), HAMMER));
        assertEquals("Nach 10 Tagen in 54 % höher (sonst 52 %), 214 Fälle", watch.last.detail());
        assertEquals(new BigDecimal("100.5"), watch.last.price());

        Watch early = new Watch("buy", new Measured(EvidenceIds.pattern("hammer"), 7, Verdict.TOO_FEW));
        early.see(falling());
        early.see(with(falling(), HAMMER));
        assertEquals("", early.last.detail(), "seven cases say nothing");
    }

    @Test void whatIsChosenIsWhatIsKept() {
        AlertKind kind = new PatternCondition.Kind(Evidence::none);
        AlertField field = kind.fields().getFirst();
        assertEquals(2 + PatternKind.values().length, field.choices().size());
        assertEquals("buy", field.preset());
        for (AlertField.Choice choice : field.choices()) {
            assertEquals(Map.of("pattern", choice.value()), kind.read(Map.of("pattern", choice.value())).settings());
        }
        assertEquals("Demo Industrie AG Kaufmuster im Tageschart", alert(kind.read(Map.of())).line());
        assertEquals("Demo Industrie AG Doppelboden im Tageschart", alert(kind.read(Map.of("pattern", "double-bottom"))).line());
        assertEquals(java.util.Set.of(AlertNeed.PRICE, AlertNeed.bars(AggregationPeriod.ONE_DAY, 400)), kind.read(Map.of()).needs());
    }

    @Test void anAdvisorMaySayTheName() {
        AlertKind kind = new PatternCondition.Kind(Evidence::none);
        assertEquals("hammer", kind.read(Map.of("pattern", "Hammer")).settings().get("pattern"), "not the inverted one");
        assertEquals("double-bottom", kind.read(Map.of("pattern", "double bottom")).settings().get("pattern"));
        assertEquals("head-and-shoulders", kind.read(Map.of("pattern", "Kopf-Schulter")).settings().get("pattern"));
        assertEquals("sell", kind.read(Map.of("pattern", "Verkaufsmuster")).settings().get("pattern"));
        assertEquals("Dieses Muster gibt es nicht: Einhorn",
                assertThrows(IllegalArgumentException.class, () -> kind.read(Map.of("pattern", "Einhorn"))).getMessage());
    }

    @Test void aProductHasNoPatternsOfItsOwn() {
        AlertKind kind = new PatternCondition.Kind(Evidence::none);
        assertEquals(Optional.empty(), kind.unavailable(SHARE));
        assertEquals(Optional.of("nur beim Basiswert"), kind.unavailable(WARRANT));
    }

    @Test void fourHundredDaysShowWhatTheWholeHistoryShows() {
        List<Candle> days = new InventedMarket(5, com.aresstack.aitrader.domain.evidence.Situation.Market.GERMANY, 1400, 0).share(3).candles();
        Map<Integer, String> all = new Watch("buy", Evidence.none(), Integer.MAX_VALUE).follow(days, 1000);
        Map<Integer, String> some = new Watch("buy", Evidence.none(), 400).follow(days, 1000);
        assertTrue(all.size() > 10, all.toString());
        assertEquals(all, some);
    }

    /** Asks the condition as the program does and keeps what it remembers. */
    private static final class Watch {
        private final int loaded;
        private Alert alert;
        private Finding.Hit last;

        Watch(String wanted, Evidence evidence) {
            this(wanted, evidence, 400);
        }

        Watch(String wanted, Evidence evidence, int loaded) {
            this.alert = alert(new PatternCondition(wanted, () -> evidence));
            this.loaded = loaded;
        }

        List<String> see(List<Candle> days) {
            return see(days, false);
        }

        List<String> see(List<Candle> days, boolean running) {
            Finding finding = alert.condition().check(new Look(alert, days.subList(Math.max(0, days.size() - loaded), days.size()), running));
            alert = alert.with(finding.memory());
            finding.hit().ifPresent(hit -> last = hit);
            return finding.hit().map(Finding.Hit::sentence).stream().toList();
        }

        /** Every close of the days in turn; what was told on which. */
        TreeMap<Integer, String> follow(List<Candle> days) {
            return follow(days, 1);
        }

        TreeMap<Integer, String> follow(List<Candle> days, int from) {
            TreeMap<Integer, String> told = new TreeMap<>();
            for (int day = from; day <= days.size(); day++) {
                int today = day - 1;
                see(days.subList(0, day)).forEach(text -> told.put(today, text));
            }
            return told;
        }
    }

    private record Look(Alert alert, List<Candle> days, boolean running) implements Situation {
        @Override public Instant time() {
            return days.getLast().time();
        }

        @Override public ZoneId zone() {
            return ZoneOffset.UTC;
        }

        @Override public Optional<Spot> price() {
            return Optional.of(Spot.of(days.getLast().close(), time()));
        }

        @Override public List<Candle> bars(AggregationPeriod period) {
            return period == AggregationPeriod.ONE_DAY ? days : List.of();
        }

        @Override public boolean running(AggregationPeriod period) {
            return running;
        }

        @Override public List<Happening> happened() {
            return List.of();
        }
    }

    /** One measured signal, the same for every share. */
    private record Measured(String signal, int cases, Verdict verdict) implements Evidence {
        @Override public List<EvidenceSubject> subjects() {
            return List.of(new EvidenceSubject(signal, EvidenceFamily.CANDLE_PATTERN, "Hammer", Expectation.HIGHER, ""));
        }

        @Override public Optional<EvidenceReport> report(String subjectId, com.aresstack.aitrader.domain.evidence.Situation situation) {
            if (!subjectId.equals(signal)) return Optional.empty();
            Outcome outcome = new Outcome(10, cases, cases, 0.7, 0.6, 54, 0.6, 52, -0.4, 0.6, 0.6, cases / 3, 0.1, verdict);
            return Optional.of(new EvidenceReport(subjects().getFirst(), situation, 38, LocalDate.of(2017, 3, 1), LocalDate.of(2023, 1, 2),
                    LocalDate.of(2026, 3, 2), 0.5, List.of(outcome)));
        }

        @Override public com.aresstack.aitrader.domain.evidence.Situation situation(String isin) {
            return com.aresstack.aitrader.domain.evidence.Situation.ANY;
        }

        @Override public List<SignalDay> signals(String isin, int tradingDays) {
            return List.of();
        }

        @Override public List<SignalDay> signals(com.aresstack.aitrader.domain.evidence.Situation.Market market, int tradingDays) {
            return List.of();
        }

        @Override public EvidenceStatus status() {
            return EvidenceStatus.NOTHING;
        }

        @Override public Subscription observe(Runnable changed) {
            return () -> { };
        }
    }

    private static Alert alert(com.aresstack.aitrader.domain.alerts.AlertCondition condition) {
        return new Alert("a", SHARE, null, condition, "", "", "", true, null, true, false, Instant.EPOCH, null, AlertMemory.EMPTY, null, null);
    }

    /** Fourteen ordinary days that lose a point each and end at 100. */
    private static List<Candle> falling() {
        List<double[]> days = new ArrayList<>();
        for (int day = 0; day < 14; day++) days.add(new double[] {114 - day, 114.2 - day, 112.8 - day, 113 - day});
        return candles(days);
    }

    private static List<Candle> with(List<Candle> days, double[]... further) {
        List<Candle> all = new ArrayList<>(days);
        for (double[] day : further) all.add(candle(all.size(), day));
        return all;
    }

    /** Straight legs of (days, price they lead to). */
    private static List<Candle> path(double start, double... legs) {
        List<double[]> days = new ArrayList<>();
        double price = start;
        for (int leg = 0; leg + 1 < legs.length; leg += 2) {
            double from = price;
            for (int day = 1; day <= (int) legs[leg]; day++) {
                double close = from + (legs[leg + 1] - from) * day / legs[leg];
                days.add(new double[] {price, Math.max(price, close) + 0.1, Math.min(price, close) - 0.1, close});
                price = close;
            }
        }
        return candles(days);
    }

    private static List<Candle> candles(List<double[]> days) {
        List<Candle> candles = new ArrayList<>();
        for (double[] day : days) candles.add(candle(candles.size(), day));
        return candles;
    }

    private static Candle candle(int number, double[] day) {
        Instant time = LocalDate.of(2025, 1, 6).plusDays(number).atStartOfDay(ZoneOffset.UTC).toInstant();
        return new Candle(time, BigDecimal.valueOf(day[0]), BigDecimal.valueOf(day[1]), BigDecimal.valueOf(day[2]), BigDecimal.valueOf(day[3]), 1000);
    }
}
