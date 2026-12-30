package com.aresstack.aitrader.analysis.alerts;

import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.alerts.AlertField;
import com.aresstack.aitrader.domain.alerts.AlertKind;
import com.aresstack.aitrader.domain.alerts.AlertNeed;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IndicatorAlertsTest {
    private static final AlertKind AVERAGE = new AverageCondition.Kind(Evidence::none), RSI = new RsiCondition.Kind(Evidence::none), SIGNAL = new SignalCondition.Kind(Evidence::none);

    private static double[] flat(int days, double price) {
        double[] closes = new double[days];
        Arrays.fill(closes, price);
        return closes;
    }

    // ── the price and its average ──────────────────────────────

    @Test void goesOffWhereThePriceMeetsItsAverage() {
        Watched watched = new Watched(AVERAGE.read(Map.of("side", "below", "average", "sma-20")), 110.0).before(flat(30, 100));
        assertEquals(List.of(), watched.price(110));
        // Nineteen days at 100 and the running one at 110.
        assertEquals("100.50", watched.mark());
        assertEquals("noch 8,6 %", watched.way());
        assertEquals("unter SMA 20 im Tageschart", watched.alert.text());
        assertEquals(List.of(), watched.price(100.2));
        assertEquals(List.of("ist unter den 20-Tage-Durchschnitt gefallen"), watched.price(99.9));
        assertEquals("unter SMA 20 (100,00 €)", watched.last.headline());
        assertEquals(-1, watched.alert.condition().went(watched.alert));
    }

    @Test void aPriceThatSwingsAroundItsAverageIsToldOnceInACandle() {
        Watched watched = new Watched(AVERAGE.read(Map.of("side", "above", "average", "sma-20")), 90.0).before(flat(30, 100));
        watched.price(95);
        assertEquals(1, watched.price(101).size());
        assertEquals(List.of(), watched.price(98));
        assertEquals(List.of(), watched.price(102), "the same day");
        watched.close();
        assertEquals(List.of(), watched.price(97));
        assertEquals(List.of("ist über den 20-Tage-Durchschnitt gestiegen"), watched.price(103), "the next day it counts again");
    }

    @Test void whoeverIsBeyondAlreadyHasToComeBackFirst() {
        Watched watched = new Watched(AVERAGE.read(Map.of("side", "above", "average", "sma-20")), 110.0).before(flat(30, 100));
        assertEquals(List.of(), watched.price(110));
        assertEquals("schon darüber", watched.way());
        assertEquals("Der Kurs steht schon darüber. Es zählt, sobald er von unten wiederkommt.", watched.alert.condition().already(watched.now()));
        assertEquals(List.of(), watched.price(98));
        assertEquals(1, watched.price(101).size());
    }

    @Test void fromEitherSideOnlyTheTouchCounts() {
        Watched watched = new Watched(AVERAGE.read(Map.of("side", "reached", "average", "sma-20")), 105.0).before(flat(30, 100));
        watched.price(105);
        assertEquals(List.of("hat den 20-Tage-Durchschnitt erreicht"), watched.price(100));
        assertEquals(-1, watched.alert.condition().went(watched.alert));
    }

    @Test void atTheCloseOnlyTheCloseCounts() {
        Watched watched = new Watched(AVERAGE.read(Map.of("side", "above", "average", "sma-20", "when", "close"))).before(flat(30, 100));
        assertEquals("über SMA 20 im Tageschart zum Tagesschluss", watched.alert.text());
        watched.look();
        assertEquals(List.of(), watched.day(95));
        assertEquals(List.of(), watched.price(104), "during the day it is still open");
        assertEquals(List.of(), watched.price(97));
        assertEquals(List.of(), watched.close());
        assertEquals(List.of(), watched.price(103));
        assertEquals(List.of("hat über den 20-Tage-Durchschnitt geschlossen"), watched.close());
        assertEquals("schließt über SMA 20 (99,75 €)", watched.last.headline());
        assertEquals(List.of(), watched.day(104), "it is above now, that is no crossing");
    }

    @Test void anAverageOfHoursIsCalledSo() {
        Watched watched = new Watched(AVERAGE.read(Map.of("side", "above", "average", "ema 50", "bars", "1h")), 90.0, AggregationPeriod.ONE_HOUR).before(flat(200, 100));
        assertEquals("über EMA 50 im Stundenchart", watched.alert.text());
        watched.price(95);
        assertEquals(List.of("ist über den exponentiellen 50-Stunden-Durchschnitt gestiegen"), watched.price(101));
    }

    @Test void tooFewCandlesAreSaid() {
        Watched watched = new Watched(AVERAGE.read(Map.of("average", "sma-200")), 90.0).before(flat(50, 100));
        assertEquals("Kursverlauf zu kurz", watched.alert.condition().missing(watched.now()));
        assertEquals("", watched.mark());
        assertEquals(List.of(), watched.price(120));
    }

    @Test void longAveragesNeedDays() {
        assertEquals("Für 200 Kerzen reicht der Kursverlauf nur im Tageschart.",
                assertThrows(IllegalArgumentException.class, () -> AVERAGE.read(Map.of("average", "sma-200", "bars", "hour"))).getMessage());
        assertEquals(Optional.of("zu kurz für SMA 200"), AVERAGE.impossible(Map.of("average", "sma-200", "bars", "hour"), "bars"));
        assertEquals(Optional.of("nur im Tageschart"), AVERAGE.impossible(Map.of("average", "sma-200", "bars", "hour"), "average"));
        assertEquals(Optional.empty(), AVERAGE.impossible(Map.of("average", "sma-50", "bars", "hour"), "average"));
    }

    @Test void everyChoiceIsKeptAsItIs() {
        for (AlertKind kind : List.of(AVERAGE, RSI, SIGNAL)) {
            for (AlertField field : kind.fields()) {
                for (AlertField.Choice choice : field.choices()) {
                    Map<String, String> settings = new HashMap<>(kind == AVERAGE ? Map.of("average", "sma-50") : Map.of());
                    settings.put(field.name(), choice.value());
                    assertEquals(choice.value(), kind.read(settings).settings().getOrDefault(field.name(), field.preset()), kind.id() + " " + field.name());
                }
            }
        }
        assertEquals("sma-200", AVERAGE.read(Map.of("average", "200")).settings().get("average"));
        assertEquals("ema-50", AVERAGE.read(Map.of("average", "EMA50")).settings().get("average"));
        assertThrows(IllegalArgumentException.class, () -> AVERAGE.read(Map.of("average", "Mond")));
    }

    // ── the relative strength index ────────────────────────────

    private static double rsi(Watched watched) {
        return Readings.last(IndicatorSpec.of(IndicatorType.RSI), watched.now().bars(AggregationPeriod.ONE_DAY));
    }

    private static double[] wave(int days) {
        double[] closes = new double[days];
        for (int i = 0; i < days; i++) closes[i] = 100 + 4 * Math.sin(i / 3.0) + (i % 2 == 0 ? 0.6 : -0.6);
        return closes;
    }

    @Test void namesThePriceAtWhichTheIndexGetsThere() {
        for (String level : List.of("70", "80", "60")) {
            Watched watched = new Watched(RSI.read(Map.of("side", "above", "level", level))).before(wave(80));
            watched.price(100);
            double mark = Double.parseDouble(watched.mark());
            watched.price(mark);
            assertEquals(Double.parseDouble(level), rsi(watched), 0.25, "at " + mark);
            assertTrue(rsi(watched) >= Double.parseDouble(level), "at the very cent it is reached");
        }
        for (String level : List.of("30", "20", "40")) {
            Watched watched = new Watched(RSI.read(Map.of("side", "below", "level", level))).before(wave(80));
            watched.price(100);
            double mark = Double.parseDouble(watched.mark());
            watched.price(mark);
            assertEquals(Double.parseDouble(level), rsi(watched), 0.25, "at " + mark);
            assertTrue(rsi(watched) <= Double.parseDouble(level), "at the very cent it is reached");
        }
    }

    @Test void theIndexGoesOffAtItsLevelAndNotAgainWhileItTrembles() {
        Watched watched = new Watched(RSI.read(Map.of())).before(wave(80));
        assertEquals("RSI unter 30 im Tageschart", watched.alert.text());
        watched.price(100);
        assertTrue(watched.way().matches("RSI \\d\\d"), watched.way());
        double mark = Double.parseDouble(watched.mark());
        assertEquals(List.of(), watched.price(mark + 0.2));
        assertEquals(List.of("ist im RSI unter 30 gefallen"), watched.price(mark));
        assertTrue(watched.last.detail().startsWith("RSI 30") || watched.last.detail().startsWith("RSI 29,9"), watched.last.detail());
        watched.close();
        assertEquals(List.of(), watched.price(mark + 0.1));
        assertEquals(List.of(), watched.price(mark - 0.4), "a point more or less is nothing new");
    }

    @Test void aLevelThatCannotBeIsSaid() {
        assertEquals("Der RSI liegt zwischen 0 und 100.", assertThrows(IllegalArgumentException.class, () -> RSI.read(Map.of("level", "120"))).getMessage());
        assertEquals("70", RSI.read(Map.of("side", "above")).settings().get("level"));
        assertEquals("70", RSI.fields().get(1).presets().get("side=above"));
        assertEquals("7", RSI.read(Map.of("period", "7")).settings().get("period"));
    }

    @Test void aPriceThatOnlyRisesHasAnIndexToo() {
        double[] rising = new double[60];
        for (int i = 0; i < rising.length; i++) rising[i] = 100 + i;
        Watched watched = new Watched(RSI.read(Map.of("side", "below", "level", "70"))).before(rising);
        watched.price(159);
        double mark = Double.parseDouble(watched.mark());
        watched.price(mark);
        assertEquals(70, rsi(watched), 0.3);
        Watched never = new Watched(RSI.read(Map.of())).before(flat(60, 100));
        never.price(100);
        assertEquals("", never.mark(), "without any move there is no price to name");
    }

    // ── signals ────────────────────────────────────────────────

    @Test void aSignalShowsAtTheCloseAndOnlyOnce() {
        Watched watched = new Watched(SIGNAL.read(Map.of("signal", "macd/up"))).before(wave(80));
        assertEquals("MACD steigt über seine Signallinie im Tageschart", watched.alert.text());
        watched.look();
        int told = 0;
        for (int i = 0; i < 40; i++) {
            double close = 100 + 4 * Math.sin((80 + i) / 3.0);
            assertEquals(List.of(), watched.price(close), "never before the close");
            List<String> now = watched.close();
            told += now.size();
            if (!now.isEmpty()) assertEquals("zeigt ein Kaufsignal: MACD steigt über seine Signallinie", now.getFirst());
        }
        assertEquals(2, told, "a wave of nineteen days crosses upwards twice in forty");
        assertEquals(1, watched.alert.condition().went(watched.alert));
    }

    @Test void theGoldenCrossNeedsDaysAndIsFoundByName() {
        assertEquals("sma-50-200/up", SIGNAL.read(Map.of("signal", "Goldenes Kreuz")).settings().get("signal"));
        assertEquals(Optional.of("nur im Tageschart"), SIGNAL.impossible(Map.of("signal", "sma-50-200/up", "bars", "hour"), "signal"));
        assertEquals(Set.of(AlertNeed.PRICE, AlertNeed.bars(AggregationPeriod.ONE_DAY, 300)), SIGNAL.read(Map.of("signal", "sma-50-200/up")).needs());
        Watched watched = new Watched(SIGNAL.read(Map.of("signal", "sma-50-200/up"))).before(flat(150, 100));
        double[] falling = new double[100];
        for (int i = 0; i < falling.length; i++) falling[i] = 100 - i * 0.2;
        watched.before(falling);
        watched.look();
        int day = 0;
        while (watched.day(82 + day * 0.8).isEmpty() && day < 200) day++;
        assertTrue(day > 10 && day < 100, "after " + day + " days");
        assertEquals("Goldenes Kreuz: 50-Tage-Durchschnitt steigt über den 200-Tage-Durchschnitt", watched.last.headline());
        assertEquals("Goldenes Kreuz im Tageschart", watched.alert.text());
    }

    @Test void theChoicesLeaveOutWhatHasItsOwnKind() {
        List<String> names = SIGNAL.fields().getFirst().choices().stream().map(AlertField.Choice::label).toList();
        assertEquals(20, names.size(), names.toString());
        assertTrue(names.stream().noneMatch(name -> name.startsWith("RSI") || name.contains("20-Tage")), names.toString());
        assertTrue(names.indexOf("Goldenes Kreuz") < names.indexOf("Todeskreuz"));
    }

    @Test void howLongALookTakes() {
        Watched watched = new Watched(AVERAGE.read(Map.of("average", "ema-200")), 100.0).before(wave(700));
        Watched index = new Watched(RSI.read(Map.of())).before(wave(700));
        for (int i = 0; i < 300; i++) {
            watched.price(100 + i % 7);
            index.price(100 + i % 7);
            index.mark();
        }
        long began = System.nanoTime();
        for (int i = 0; i < 100; i++) watched.price(100 + i % 7);
        long average = (System.nanoTime() - began) / 100_000;
        began = System.nanoTime();
        for (int i = 0; i < 100; i++) index.price(100 + i % 7);
        long value = (System.nanoTime() - began) / 100_000;
        began = System.nanoTime();
        for (int i = 0; i < 100; i++) index.mark();
        long mark = (System.nanoTime() - began) / 100_000;
        System.out.println("EMA 200: " + average + " µs, RSI: " + value + " µs, price of the RSI: " + mark + " µs");
        assertTrue(average < 20_000 && value < 20_000 && mark < 40_000);
    }
}
