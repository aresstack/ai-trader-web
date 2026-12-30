package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.application.trading.plan.PlanMarks.Mark;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.trading.strategy.TypicalTrade;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What is filled in as entry, stop and target before the user has said anything. */
class PlanMarksTest {
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final Instant FIRST = ZonedDateTime.of(2025, 9, 1, 0, 0, 0, 0, ZONE).toInstant();

    /** One day per price, each two up and two down around it. */
    private static List<Candle> days(double... closes) {
        List<Candle> days = new ArrayList<>();
        for (int i = 0; i < closes.length; i++) {
            days.add(new Candle(FIRST.atZone(ZONE).plus(i, ChronoUnit.DAYS).toInstant(), BigDecimal.valueOf(closes[i]), BigDecimal.valueOf(closes[i] + 2),
                    BigDecimal.valueOf(closes[i] - 2), BigDecimal.valueOf(closes[i]), 1000));
        }
        return days;
    }

    private static double[] flat(int count, double price) {
        double[] closes = new double[count];
        java.util.Arrays.fill(closes, price);
        return closes;
    }

    private static BigDecimal of(String price) {
        return new BigDecimal(price);
    }

    @Test void theStopLiesALittleBelowTheLastLow() {
        double[] closes = flat(60, 100);
        closes[52] = 94;
        PlanMarks marks = PlanMarks.of(days(closes), ZONE, 20);
        // Usual day about 4.9 (the dip itself makes it wider), so the low at 92 is a good two of them away.
        Mark stop = marks.stop(of("100"));
        assertEquals("Unter dem Tief vom 23. Oktober", stop.name());
        assertTrue(stop.price().doubleValue() < 92 && stop.price().doubleValue() > 90, stop.toString());
    }

    @Test void aStopWithinOrdinaryDaysIsPutOutsideThem() {
        // Nothing but ordinary days of four: the last low is only half such a day away.
        PlanMarks marks = PlanMarks.of(days(flat(60, 100)), ZONE, 20);
        assertEquals(4, marks.usualDay(), 1e-9);
        Mark stop = marks.stop(of("100"));
        assertEquals("Außerhalb der üblichen Schwankung", stop.name());
        assertEquals(of("92.00"), stop.price());
        assertTrue(stop.why().contains("4,0 %"), stop.why());
        // Held for days only, it may be closer; for months it has to be further away.
        assertEquals(of("96.00"), PlanMarks.of(days(flat(60, 100)), ZONE, 5).stop(of("100")).price());
        assertEquals(of("88.00"), PlanMarks.of(days(flat(60, 100)), ZONE, 90).stop(of("100")).price());
    }

    @Test void theTargetIsAnEarlierHighWorthTheRiskOrAMultipleOfIt() {
        double[] closes = flat(60, 100);
        closes[40] = 116;
        PlanMarks marks = PlanMarks.of(days(closes), ZONE, 20);
        Mark target = marks.target(of("100"), of("94"));
        assertEquals("Hoch vom 11. Oktober", target.name());
        assertEquals(of("118.00"), target.price());
        // With a stop far away that high is not worth the risk.
        assertEquals(of("125.00"), marks.target(of("100"), of("90")).price());
    }

    @Test void aPlanThatFollowsAStrategyGoesByHowItsPurchasesUsuallyWent() {
        List<Candle> quiet = days(flat(60, 100));
        // Winners were up to seven percent in the red on their way and brought eleven.
        PlanMarks marks = PlanMarks.of(quiet, ZONE, 20, new TypicalTrade(9, 14, 0.11, 0.07));
        assertEquals(of("92.00"), marks.stop(of("100")).price(), "a quarter of an ordinary day is added");
        assertEquals("Wie bei dieser Strategie üblich", marks.stop(of("100")).name());
        assertEquals(of("111.00"), marks.target(of("100"), of("92")).price());
        assertEquals("Wie bei dieser Strategie üblich", marks.target(of("100"), of("92")).name());
        assertTrue(marks.targets(of("100"), of("92")).stream().anyMatch(mark -> mark.name().equals("Zweieinhalbmal so viel Gewinn wie Verlust")), "the others are still offered");

        // Winners that went up at once are no reason for a stop within ordinary days.
        assertEquals(of("94.00"), PlanMarks.of(quiet, ZONE, 20, new TypicalTrade(9, 14, 0.11, 0.002)).stop(of("100")).price());
        // A strategy that lets its purchases fall by half has no stop to offer.
        assertEquals("Außerhalb der üblichen Schwankung", PlanMarks.of(quiet, ZONE, 20, new TypicalTrade(9, 14, 0.11, 0.6)).stop(of("100")).name());
    }

    @Test void everyListIsInOrderAndOnTheRightSideWithoutTwins() {
        double[] closes = new double[260];
        for (int i = 0; i < closes.length; i++) closes[i] = 80 + i * 0.1 + 6 * Math.sin(i / 9.0);
        PlanMarks marks = PlanMarks.of(days(closes), ZONE, 20);
        BigDecimal price = BigDecimal.valueOf(closes[259]).setScale(2, java.math.RoundingMode.HALF_UP);
        List<Mark> entries = marks.entries(price), stops = marks.stops(price);
        BigDecimal stop = marks.stop(price).price();
        List<Mark> targets = marks.targets(price, stop);
        assertEquals("Jetziger Kurs", entries.get(0).name());
        assertTrue(stops.stream().allMatch(mark -> mark.price().compareTo(price) < 0), stops.toString());
        assertTrue(targets.stream().allMatch(mark -> mark.price().compareTo(price) > 0), targets.toString());
        assertEquals(stops.stream().sorted(Comparator.comparing(Mark::price).reversed()).toList(), stops);
        assertEquals(targets.stream().sorted(Comparator.comparing(Mark::price)).toList(), targets);
        assertTrue(stops.stream().anyMatch(mark -> mark.price().equals(stop)), "the one that is filled in is among them");
        for (List<Mark> list : List.of(entries, stops, targets)) {
            assertTrue(list.size() >= 3, list.toString());
            assertEquals(list.size(), list.stream().map(Mark::price).distinct().count());
            assertTrue(list.stream().noneMatch(mark -> mark.why().isBlank()));
        }
    }

    @Test void aShareWithoutAPastStillGetsRoundValues() {
        PlanMarks marks = PlanMarks.of(days(50, 51), ZONE, 20);
        assertEquals(0, marks.usualDay());
        assertEquals(List.of("Jetziger Kurs"), marks.entries(of("50")).stream().map(Mark::name).toList());
        assertEquals(of("47.50"), marks.stop(of("50")).price());
        assertEquals(of("56.25"), marks.target(of("50"), of("47.50")).price());
        assertEquals(2, marks.stops(of("50")).size());
        assertEquals(of("0.4750"), marks.stop(of("0.5")).price(), "prices of cents keep four decimals");
    }
}
