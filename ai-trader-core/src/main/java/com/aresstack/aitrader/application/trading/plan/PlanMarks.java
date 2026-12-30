package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.trading.strategy.TypicalTrade;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Prices worth taking for a plan, read from the daily prices of a share: where it turned before, and how far
 * it usually moves. Entry, stop and target are filled in with the first of them, the others are offered by
 * name, so nobody has to think up a number.
 *
 * <p>The stop lies beyond the last low, but never closer than the share moves on ordinary days nor further than
 * the holding time justifies; the target at an earlier high worth the risk, else at a multiple of the risk.
 */
public final class PlanMarks {
    private static final int RANGE_DAYS = 14;
    /** Room left below a low, as a part of an ordinary day's movement. */
    private static final double ROOM = 0.25;
    /** Without an earlier high worth the risk the target is this many times the risk away. */
    private static final double FREE = 2.5;
    private static final String STRATEGY = "Wie bei dieser Strategie üblich";
    /** Two suggestions closer together than this are the same one. */
    private static final double SAME = 0.004;

    /**
     * @param name short, for a menu, e.g. "Unter dem Tief vom 12. Februar"
     * @param why  one sentence more for who wants to know
     */
    public record Mark(String name, BigDecimal price, String why) {
    }

    private final List<Candle> days;
    private final ZoneId zone;
    private final int swing;
    /** From so many ordinary days' movements on a low is far enough away to put the stop below it. */
    private final double near;
    /** Without such a low the stop is so many of them away, and never further than the most. */
    private final double least;
    private final double most;
    private final double range;
    /** How purchases of the strategy behind the plan usually went; null without one. */
    private final TypicalTrade usual;

    private PlanMarks(List<Candle> days, ZoneId zone, int holdingDays, TypicalTrade usual) {
        this.days = days;
        this.zone = zone;
        this.usual = usual;
        boolean brief = holdingDays <= 10, weeks = holdingDays <= 45;
        swing = brief ? 8 : weeks ? 20 : 45;
        near = brief ? 1 : weeks ? 1.5 : 2;
        least = brief ? 1 : weeks ? 2 : 3;
        most = brief ? 2 : weeks ? 3 : 4.5;
        range = range(days);
    }

    /**
     * @param finished    finished trading days, oldest first
     * @param zone        decides which day a candle belongs to
     * @param holdingDays trading days the position is to be held
     */
    public static PlanMarks of(List<Candle> finished, ZoneId zone, int holdingDays) {
        return of(finished, zone, holdingDays, null);
    }

    /** @param usual how purchases of the strategy the plan follows usually went: stop and target go by that then; {@code null} for none */
    public static PlanMarks of(List<Candle> finished, ZoneId zone, int holdingDays, TypicalTrade usual) {
        return new PlanMarks(List.copyOf(finished), zone, Math.max(1, holdingDays), usual);
    }

    /** How far the price moves on an ordinary day; zero while the history is too short. */
    public double usualDay() {
        return range;
    }

    // ---- entry ----

    /** The present price first, then where one could wait for it. */
    public List<Mark> entries(BigDecimal price) {
        List<Mark> found = new ArrayList<>();
        found.add(new Mark("Jetziger Kurs", price, "Sofort kaufen, zum Kurs von jetzt."));
        double now = price.doubleValue();
        if (range > 0) {
            add(found, "Einen üblichen Tag tiefer", now - range, "So weit bewegt sich die Aktie an einem gewöhnlichen Tag. Oft kommt der Kurs noch einmal dorthin.");
            int low = lowest(Math.min(swing, days.size()));
            if (low(low) < now) add(found, "Am Tief vom " + day(low), low(low), "Dort haben zuletzt wieder Käufer zugegriffen.");
            average(found, now, 50, false);
            average(found, now, 200, false);
            int high = highest(Math.min(swing, days.size()));
            if (high(high) > now) {
                add(found, "Über dem Hoch vom " + day(high), high(high), "Erst kaufen, wenn der Kurs sein letztes Hoch überschreitet und damit Stärke zeigt.");
            }
        }
        return distinct(found);
    }

    // ---- stop ----

    /** The one that is filled in. */
    public Mark stop(BigDecimal entry) {
        return strategyStop(entry).orElseGet(() -> courseStop(entry));
    }

    /** As far away as winners of the strategy were in the red on their way, and never within what an ordinary day moves. */
    private Optional<Mark> strategyStop(BigDecimal entry) {
        if (usual == null) return Optional.empty();
        double at = entry.doubleValue(), distance = Math.max(usual.dip() * at + ROOM * range, near * range);
        if (!(distance > 0) || distance >= at * 0.5) return Optional.empty();
        return Optional.of(new Mark(STRATEGY, price(at - distance), "Vier von fünf Käufen dieser Strategie, die hier aufgingen, lagen unterwegs nie so weit zurück."));
    }

    private Mark courseStop(BigDecimal entry) {
        double at = entry.doubleValue();
        if (!(range > 0) || days.size() < swing) return percent(at, 0.95, "5 % unter dem Einstieg");
        int low = lowest(swing);
        double distance = at - (low(low) - ROOM * range);
        if (distance >= near * range && distance <= most * range && at - distance > 0) return below(low);
        distance = Math.max(least * range, Math.min(most * range, distance));
        if (distance >= at * 0.9) return percent(at, 0.95, "5 % unter dem Einstieg");
        return new Mark("Außerhalb der üblichen Schwankung", price(at - distance),
                "Weit genug weg, dass gewöhnliche Tage den Stopp nicht auslösen: Die Aktie bewegt sich am Tag um etwa " + percent(range / at) + ".");
    }

    /** The nearest first. */
    public List<Mark> stops(BigDecimal entry) {
        double at = entry.doubleValue();
        List<Mark> found = new ArrayList<>();
        strategyStop(entry).ifPresent(found::add);
        found.add(courseStop(entry));
        if (range > 0) {
            for (int span : new int[] {8, 20, 60, 120}) {
                if (days.size() < span) break;
                int low = lowest(span);
                if (low(low) - ROOM * range < at) found.add(below(low));
            }
            average(found, at, 200, true);
        }
        found.add(percent(at, 0.95, "5 % unter dem Einstieg"));
        found.add(percent(at, 0.90, "10 % unter dem Einstieg"));
        found.removeIf(mark -> mark.price().signum() <= 0 || mark.price().compareTo(entry) >= 0);
        List<Mark> few = distinct(found);
        few.sort(Comparator.comparing(Mark::price).reversed());
        return few;
    }

    private Mark below(int low) {
        return new Mark("Unter dem Tief vom " + day(low), price(low(low) - ROOM * range),
                "Fällt die Aktie unter ihr letztes Tief, war die Idee wahrscheinlich falsch. Etwas Abstand ist schon dabei.");
    }

    // ---- target ----

    /** The one that is filled in. */
    public Mark target(BigDecimal entry, BigDecimal stop) {
        return strategyTarget(entry).orElseGet(() -> courseTarget(entry, stop));
    }

    /** What a winner of the strategy usually brought. */
    private Optional<Mark> strategyTarget(BigDecimal entry) {
        if (usual == null || !(usual.rise() > 0)) return Optional.empty();
        return Optional.of(new Mark(STRATEGY, price(entry.doubleValue() * (1 + usual.rise())), "Jeder zweite Kauf dieser Strategie, der hier aufging, brachte mindestens so viel."));
    }

    private Mark courseTarget(BigDecimal entry, BigDecimal stop) {
        double at = entry.doubleValue(), distance = at - stop.doubleValue();
        for (int span : new int[] {40, 120, 250}) {
            if (days.size() < span) break;
            int high = highest(span);
            double ratio = (high(high) - at) / distance;
            if (ratio >= 2 && ratio <= 4) return at(high);
        }
        return new Mark("Zweieinhalbmal so viel Gewinn wie Verlust", price(at + FREE * distance),
                "Kein früheres Hoch liegt passend. Bei diesem Ziel genügt es, wenn weniger als jeder dritte Kauf aufgeht.");
    }

    /** The nearest first. */
    public List<Mark> targets(BigDecimal entry, BigDecimal stop) {
        double at = entry.doubleValue(), distance = at - stop.doubleValue();
        List<Mark> found = new ArrayList<>();
        strategyTarget(entry).ifPresent(found::add);
        found.add(courseTarget(entry, stop));
        for (int span : new int[] {20, 40, 120, 250}) {
            if (days.size() < span) break;
            int high = highest(span);
            if (high(high) > at) found.add(at(high));
        }
        found.add(new Mark("Doppelt so viel Gewinn wie Verlust", price(at + 2 * distance), "Damit genügt es, wenn gut jeder dritte Kauf aufgeht."));
        found.add(new Mark("Dreimal so viel Gewinn wie Verlust", price(at + 3 * distance), "Damit genügt es, wenn gut jeder vierte Kauf aufgeht."));
        found.add(percent(at, 1.10, "10 % über dem Einstieg"));
        found.add(percent(at, 1.20, "20 % über dem Einstieg"));
        found.removeIf(mark -> mark.price().compareTo(entry) <= 0);
        List<Mark> few = distinct(found);
        few.sort(Comparator.comparing(Mark::price));
        return few;
    }

    private Mark at(int high) {
        return new Mark("Hoch vom " + day(high), price(high(high)), "So hoch stand die Aktie zuletzt. Dort verkaufen viele, die damals gekauft haben.");
    }

    // ---- reading the course ----

    private void average(List<Mark> found, double limit, int span, boolean room) {
        if (days.size() < span) return;
        double sum = 0;
        for (int i = days.size() - span; i < days.size(); i++) sum += days.get(i).close().doubleValue();
        double average = sum / span, mark = room ? average - ROOM * range : average;
        // Further away than this nobody waits for it.
        if (average >= limit || average < limit * 0.85) return;
        add(found, room ? "Unter dem Schnitt der letzten " + span + " Tage" : "Am Schnitt der letzten " + span + " Tage", mark,
                "Viele achten auf diesen Durchschnitt. " + (room ? "Darunter gilt der Aufwärtstrend als beendet." : "Dort hat die Aktie in Aufwärtstrends oft wieder gedreht."));
    }

    private static void add(List<Mark> found, String name, double price, String why) {
        if (price > 0) found.add(new Mark(name, price(price), why));
    }

    private static Mark percent(double entry, double part, String name) {
        return new Mark(name, price(entry * part), "Ein runder Wert, ohne Blick auf den Verlauf.");
    }

    /** Without those that say the same as an earlier one. */
    private static List<Mark> distinct(List<Mark> all) {
        List<Mark> few = new ArrayList<>();
        for (Mark mark : all) {
            if (few.stream().noneMatch(other -> Math.abs(other.price().doubleValue() / mark.price().doubleValue() - 1) < SAME)) few.add(mark);
        }
        return few;
    }

    private int lowest(int span) {
        int found = days.size() - span;
        for (int i = found + 1; i < days.size(); i++) if (low(i) <= low(found)) found = i;
        return found;
    }

    private int highest(int span) {
        int found = days.size() - span;
        for (int i = found + 1; i < days.size(); i++) if (high(i) >= high(found)) found = i;
        return found;
    }

    private double low(int index) {
        return days.get(index).low().doubleValue();
    }

    private double high(int index) {
        return days.get(index).high().doubleValue();
    }

    private static double range(List<Candle> days) {
        if (days.size() <= RANGE_DAYS) return 0;
        double sum = 0;
        for (int i = days.size() - RANGE_DAYS; i < days.size(); i++) {
            Candle day = days.get(i);
            double before = days.get(i - 1).close().doubleValue();
            sum += Math.max(day.high().doubleValue(), before) - Math.min(day.low().doubleValue(), before);
        }
        return sum / RANGE_DAYS;
    }

    private String day(int index) {
        LocalDate day = LocalDate.ofInstant(days.get(index).time(), zone), last = LocalDate.ofInstant(days.get(days.size() - 1).time(), zone);
        return DateTimeFormatter.ofPattern(day.getYear() == last.getYear() ? "d. MMMM" : "d. MMMM yyyy", Locale.GERMANY).format(day);
    }

    /** In the usual number of decimals. */
    static BigDecimal price(double value) {
        return BigDecimal.valueOf(value).setScale(Math.abs(value) < 1 ? 4 : 2, RoundingMode.HALF_UP);
    }

    private static String percent(double part) {
        return String.format(Locale.GERMANY, "%.1f %%", part * 100);
    }
}
