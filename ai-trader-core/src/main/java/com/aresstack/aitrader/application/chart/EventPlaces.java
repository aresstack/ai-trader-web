package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.chart.ChartEvents.Shown;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/**
 * At which candle of a chart an event stands, and what the price made of it.
 *
 * <p>It is the first candle that could answer: the one during which the event became known or, where nobody traded at
 * that moment, the next one. What was published after the close stands at the beginning of the next day. What no price has
 * answered yet stands at the last candle, and what has not happened yet is left out.
 */
public final class EventPlaces {
    /** So long after an event a move within a day counts as the answer to it. */
    private static final Duration ANSWER = Duration.ofMinutes(30);
    /** A move of so many usual ones stands out. */
    private static final double FAR = 3;
    /** Below this, in percent, no move is worth a word, however quiet the paper is. */
    private static final double FAR_WITHIN_A_DAY = 0.2, FAR_IN_A_DAY = 1;

    /**
     * What the price did after an event.
     *
     * @param far far more than the paper usually moves in that time
     * @param text e.g. "+1,8 % in der halben Stunde danach, weit mehr als üblich"
     */
    public record Answer(double percent, boolean far, String text) {
    }

    /**
     * Events that would lie on top of each other share one mark.
     *
     * @param candle where the mark stands: the candle of its lead
     * @param lead   the most telling one, which gives the mark its letter
     * @param strong whether one of them usually moves the price, or did
     * @param events all of them, earliest first
     */
    public record Mark(int candle, Shown lead, boolean strong, List<Shown> events) {
        public Mark {
            events = List.copyOf(events);
        }
    }

    private final List<Candle> candles;
    private final AggregationPeriod period;
    private final VenueHours hours;
    private final ZoneId zone;
    /** When each candle ends, in milliseconds. */
    private final long[] ends;
    private double usual = -1;

    private EventPlaces(List<Candle> candles, AggregationPeriod period, VenueHours hours, ZoneId zone) {
        this.candles = Objects.requireNonNull(candles, "candles");
        this.period = Objects.requireNonNull(period, "period");
        this.hours = Objects.requireNonNull(hours, "hours");
        this.zone = Objects.requireNonNull(zone, "zone");
        ends = new long[candles.size()];
        long length = period.length().toMillis();
        for (int i = 0; i < ends.length; i++) {
            Instant time = candles.get(i).time();
            ends[i] = daily() ? hours.endOf(dateHere(time)).toEpochMilli() : time.toEpochMilli() + length;
        }
    }

    /**
     * @param period the length the candles really have
     * @param zone   the zone whose date a daily candle carries
     */
    public static EventPlaces of(List<Candle> candles, AggregationPeriod period, VenueHours hours, ZoneId zone) {
        return new EventPlaces(candles, period, hours, zone);
    }

    private boolean daily() {
        return period == AggregationPeriod.ONE_DAY;
    }

    private LocalDate dateHere(Instant time) {
        return time.atZone(zone).toLocalDate();
    }

    /**
     * From when on an event belongs into this chart: the end of the trading day before the first candle, because what
     * happened since then its first price answers. A chart of seconds begins in the middle of a day and with its first candle.
     */
    public static Instant from(List<Candle> candles, AggregationPeriod period, VenueHours hours, ZoneId zone) {
        Instant first = candles.getFirst().time();
        if (period == AggregationPeriod.ONE_SECOND) return first;
        LocalDate day = period == AggregationPeriod.ONE_DAY ? first.atZone(zone).toLocalDate() : hours.dateOf(first);
        return hours.endOf(hours.before(day));
    }

    /** The candle an event stands at; -1 when it lies before the chart or ahead of now. */
    public int candleOf(Instant at, Instant now) {
        if (ends.length == 0 || at.isAfter(now) || at.isBefore(from(candles, period, hours, zone))) return -1;
        return Math.min(answering(at), ends.length - 1);
    }

    /** The first candle that ends after this moment; the number of candles when none does. */
    private int answering(Instant at) {
        int found = Arrays.binarySearch(ends, at.toEpochMilli());
        return found >= 0 ? found + 1 : -found - 1;
    }

    // ── What the price made of it ───────────────────────────────

    /**
     * How far the price moved after an event; empty while no price has answered it, and where the chart does not hold the
     * price before it.
     *
     * @param before the last price before the first candle; null when it is not known
     */
    public Optional<Answer> answer(Instant at, BigDecimal before, Instant now) {
        int first = answering(at);
        if (first >= ends.length || at.isAfter(now)) return Optional.empty();
        BigDecimal start = first > 0 ? candles.get(first - 1).close() : before != null ? before
                : at.isBefore(candles.getFirst().time()) ? null : candles.getFirst().open();
        if (start == null || start.signum() == 0) return Optional.empty();
        int last = daily() ? first : lastOf(first, at);
        double percent = percent(start, candles.get(last).close());
        boolean far = Math.abs(percent) >= Math.max(daily() ? FAR_IN_A_DAY : FAR_WITHIN_A_DAY, FAR * usual());
        return Optional.of(new Answer(percent, far, BriefingText.signed(percent) + " " + when(first, last, at, now) + (far ? ", weit mehr als üblich" : "")));
    }

    /**
     * What has become of the price since then, for the user's own purchases and sales; they move no price. Empty at the
     * last candle.
     */
    public Optional<Answer> since(Instant at, Instant now) {
        int there = candleOf(at, now);
        if (there < 0 || there == candles.size() - 1) return Optional.empty();
        double percent = percent(candles.get(there).close(), candles.getLast().close());
        return Optional.of(new Answer(percent, false, BriefingText.signed(percent) + " seitdem"));
    }

    /** The last candle of the half hour after an event that belongs to the same trading day. */
    private int lastOf(int first, Instant at) {
        Instant begin = candles.get(first).time().isAfter(at) ? candles.get(first).time() : at;
        Instant end = begin.plus(ANSWER);
        LocalDate day = hours.dateOf(candles.get(first).time());
        int last = first;
        while (last + 1 < candles.size() && candles.get(last + 1).time().isBefore(end) && hours.dateOf(candles.get(last + 1).time()).equals(day)) last++;
        return last;
    }

    private String when(int first, int last, Instant at, Instant now) {
        Instant start = candles.get(first).time();
        boolean newest = last == candles.size() - 1;
        // Published after the close, on a weekend: the box beside the mouse names that day, but another one answered.
        boolean nextDay = (daily() ? dateHere(start) : hours.dateOf(start)).isAfter(dateHere(at));
        if (daily()) return newest && !hours.over(dateHere(candles.get(last).time()), now) ? "seitdem" : nextDay ? "am nächsten Handelstag" : "an diesem Tag";
        Instant begin = start.isAfter(at) ? start : at;
        if (newest && Duration.between(begin, now).compareTo(ANSWER) < 0) return "seitdem";
        String time = period.length().compareTo(ANSWER) > 0 ? "Stunde" : "halben Stunde";
        return nextDay ? "in der ersten " + time + " des nächsten Handelstags" : "in der " + time + " danach";
    }

    /** The middle one of the moves over the same time in the whole chart, in percent. */
    private double usual() {
        if (usual >= 0) return usual;
        int span = daily() ? 1 : Math.max(1, (int) (ANSWER.toMillis() / period.length().toMillis()));
        double[] moves = new double[Math.max(0, (candles.size() - 1) / span)];
        for (int i = 0; i < moves.length; i++) moves[i] = Math.abs(percent(candles.get(i * span).close(), candles.get((i + 1) * span).close()));
        Arrays.sort(moves);
        usual = moves.length == 0 ? 0 : moves[moves.length / 2];
        return usual;
    }

    private static double percent(BigDecimal from, BigDecimal to) {
        return from.signum() == 0 ? 0 : (to.doubleValue() / from.doubleValue() - 1) * 100;
    }

    // ── Marks ───────────────────────────────────────────────────

    /**
     * The marks for these events, from left to right. The most telling events stand exactly at their candle, the others
     * join the nearest mark that is closer than {@code apart} candles; so no mark ever covers another one, and which events
     * share one does not depend on the part of the chart that is on screen.
     *
     * @param before see {@link #answer}
     */
    public List<Mark> marks(List<Shown> events, BigDecimal before, Instant now, int apart) {
        record Placed(int candle, boolean strong, Shown shown) {
        }
        List<Placed> placed = new ArrayList<>();
        for (Shown shown : events) {
            Instant at = shown.event().at();
            int candle = candleOf(at, now);
            if (candle >= 0) placed.add(new Placed(candle, shown.event().strong() || answer(at, before, now).map(Answer::far).orElse(false), shown));
        }
        placed.sort(Comparator.comparing((Placed event) -> !event.strong()).thenComparing(event -> event.shown().event().kind())
                .thenComparing(event -> event.shown().event().at(), Comparator.reverseOrder()));
        TreeMap<Integer, List<Placed>> marks = new TreeMap<>();
        for (Placed event : placed) {
            Map.Entry<Integer, List<Placed>> left = marks.floorEntry(event.candle());
            Map.Entry<Integer, List<Placed>> right = marks.ceilingEntry(event.candle());
            int toLeft = left == null ? Integer.MAX_VALUE : event.candle() - left.getKey();
            int toRight = right == null ? Integer.MAX_VALUE : right.getKey() - event.candle();
            if (Math.min(toLeft, toRight) >= Math.max(1, apart)) marks.put(event.candle(), new ArrayList<>(List.of(event)));
            else (toLeft <= toRight ? left : right).getValue().add(event);
        }
        List<Mark> result = new ArrayList<>();
        marks.forEach((candle, there) -> result.add(new Mark(candle, there.getFirst().shown(), there.getFirst().strong(),
                there.stream().map(Placed::shown).sorted(Comparator.comparing(shown -> shown.event().at())).toList())));
        return result;
    }
}
