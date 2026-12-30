package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.research.history.DailyBar;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.Period;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;

/**
 * What a price did over the usual spans of time, next to the index it is compared with, and where it stands against its
 * average of the last trading days. Worked out from daily prices, so every security has these figures, whatever a
 * provider shows about it. Dividends are not counted, as in a chart.
 *
 * @param moves    one per span, the shortest first; {@link Move#known()} says whether the prices reach back that far
 * @param averages one per number of trading days there are enough prices for
 */
public record PriceSpans(List<Move> moves, List<Average> averages) {
    /** The spans, with the trading days that the statistics count for each. */
    public enum Span {
        WEEK("1 Woche", 5, Period.ofWeeks(1)), MONTH("1 Monat", 20, Period.ofMonths(1)), QUARTER("3 Monate", 60, Period.ofMonths(3)),
        YEAR("1 Jahr", 250, Period.ofYears(1)), THREE_YEARS("3 Jahre", 750, Period.ofYears(3)), FIVE_YEARS("5 Jahre", 1_250, Period.ofYears(5));

        private final String label;
        private final int sessions;
        private final Period length;

        Span(String label, int sessions, Period length) {
            this.label = label;
            this.sessions = sessions;
            this.length = length;
        }

        public String label() {
            return label;
        }

        public int sessions() {
            return sessions;
        }
    }

    /**
     * @param since   the trading day whose close the change is measured from; null when the prices do not reach back that far
     * @param percent change since then; null likewise
     * @param index   change of the index over the same days; null without one
     * @param low     lowest price since then, with its day
     * @param high    highest price since then, with its day
     */
    public record Move(Span span, LocalDate since, Double percent, Double index, BigDecimal low, LocalDate lowOn, BigDecimal high, LocalDate highOn) {
        private static Move unknown(Span span) {
            return new Move(span, null, null, null, null, null, null, null);
        }

        public boolean known() {
            return percent != null;
        }

        /** By how many percentage points the security did better than the index; empty without one of the two. */
        public OptionalDouble lead() {
            return percent == null || index == null ? OptionalDouble.empty() : OptionalDouble.of(percent - index);
        }
    }

    /**
     * @param price   average close of the last trading days
     * @param percent how far today's price is above it, negative when below
     * @param volume  average number of traded pieces on the days that are over; null when the source names none
     */
    public record Average(int sessions, BigDecimal price, double percent, Double volume) {
    }

    /** Trading days of the averages, as usual in charts. */
    private static final int[] AVERAGES = {5, 30, 100, 250};
    /** Prices that begin only a few days after the start of a span still describe it; a holiday may lie in between. */
    private static final int TOLERANCE = 6;

    /**
     * @param bars  daily prices, oldest first
     * @param index daily prices of the index the security is compared with; empty without one
     * @param price the newest price; null takes the last close
     * @param today the running day at the home market
     */
    public static PriceSpans of(List<DailyBar> bars, List<DailyBar> index, BigDecimal price, LocalDate today) {
        if (bars.isEmpty()) return new PriceSpans(List.of(), List.of());
        BigDecimal now = price == null || price.signum() <= 0 ? bars.getLast().close() : price;
        List<Move> moves = new ArrayList<>();
        for (Span span : Span.values()) moves.add(move(span, bars, index, now));
        List<Average> averages = new ArrayList<>();
        for (int sessions : AVERAGES) if (bars.size() >= sessions) averages.add(average(sessions, bars, now, today));
        return new PriceSpans(List.copyOf(moves), List.copyOf(averages));
    }

    private static Move move(Span span, List<DailyBar> bars, List<DailyBar> index, BigDecimal now) {
        LocalDate end = bars.getLast().session(), start = end.minus(span.length);
        // A week is five trading days, whatever holiday lies in it; from a month on the calendar counts, back from the last trading day.
        int base = span == Span.WEEK ? bars.size() - 1 - span.sessions : on(bars, start);
        if (base < 0 && !bars.getFirst().session().isAfter(start.plusDays(TOLERANCE))) base = 0;
        if (base < 0 || base == bars.size() - 1) return Move.unknown(span);
        OptionalDouble percent = SessionMove.percent(bars.get(base).close(), now);
        if (percent.isEmpty()) return Move.unknown(span);
        // The low and the high belong to the days after the one the change is measured from.
        BigDecimal low = now, high = now;
        LocalDate lowOn = end, highOn = end;
        for (DailyBar bar : bars.subList(base + 1, bars.size())) {
            BigDecimal lowest = bar.low() == null ? bar.close() : bar.low(), highest = bar.high() == null ? bar.close() : bar.high();
            if (lowest.compareTo(low) < 0) {
                low = lowest;
                lowOn = bar.session();
            }
            if (highest.compareTo(high) > 0) {
                high = highest;
                highOn = bar.session();
            }
        }
        return new Move(span, bars.get(base).session(), percent.getAsDouble(), change(index, bars.get(base).session(), end), low, lowOn, high, highOn);
    }

    /** The change of the index between two days; null when it is not known for both. */
    private static Double change(List<DailyBar> index, LocalDate from, LocalDate to) {
        int first = on(index, from), last = on(index, to);
        if (first < 0 || last <= first || index.get(first).session().isBefore(from.minusDays(TOLERANCE)) || index.get(last).session().isBefore(to.minusDays(TOLERANCE))) return null;
        OptionalDouble percent = SessionMove.percent(index.get(first).close(), index.get(last).close());
        return percent.isPresent() ? percent.getAsDouble() : null;
    }

    /** Position of the last trading day up to a day; -1 when the prices begin later. */
    private static int on(List<DailyBar> bars, LocalDate day) {
        int low = 0, high = bars.size() - 1, found = -1;
        while (low <= high) {
            int middle = (low + high) >>> 1;
            if (bars.get(middle).session().isAfter(day)) high = middle - 1;
            else {
                found = middle;
                low = middle + 1;
            }
        }
        return found;
    }

    private static Average average(int sessions, List<DailyBar> bars, BigDecimal now, LocalDate today) {
        BigDecimal sum = BigDecimal.ZERO;
        for (DailyBar bar : bars.subList(bars.size() - sessions, bars.size())) sum = sum.add(bar.close());
        BigDecimal mean = sum.divide(BigDecimal.valueOf(sessions), 6, RoundingMode.HALF_UP);
        // On the running day only a part has been traded so far.
        List<DailyBar> over = bars.getLast().session().isBefore(today) ? bars : bars.subList(0, bars.size() - 1);
        OptionalDouble volume = over.size() < sessions ? OptionalDouble.empty() : over.subList(over.size() - sessions, over.size()).stream()
                .filter(bar -> bar.volume() != null && bar.volume().signum() > 0).mapToDouble(bar -> bar.volume().doubleValue()).average();
        return new Average(sessions, mean, SessionMove.percent(mean, now).orElse(0), volume.isPresent() ? volume.getAsDouble() : null);
    }

    public boolean isEmpty() {
        return moves.stream().noneMatch(Move::known);
    }

    /**
     * How the last year went, and whether the index did better, e.g. "In einem Jahr +18 %, der DAX schaffte +12 %". Of a
     * security that has been traded for less, the longest span there is; empty without any.
     *
     * @param index name of the index; empty without one
     */
    public String sentence(String index) {
        Move move = moves.stream().filter(one -> one.known() && one.span().sessions() <= Span.YEAR.sessions()).reduce((shorter, longer) -> longer).orElse(null);
        if (move == null) return "";
        String text = switch (move.span()) {
            case WEEK -> "In einer Woche ";
            case MONTH -> "In einem Monat ";
            case QUARTER -> "In drei Monaten ";
            default -> "In einem Jahr ";
        } + (Math.abs(move.percent()) < 0.05 ? "unverändert" : BriefingText.signed(move.percent()));
        if (move.index() == null || index.isBlank()) return text;
        double lead = move.percent() - move.index();
        return text + (Math.abs(lead) < 0.5 ? ", so viel wie der " + index : (lead > 0 ? ", besser als der " : ", schlechter als der ") + index + " mit " + BriefingText.signed(move.index()));
    }

    /** Whether any span could be compared with an index. */
    public boolean compared() {
        return moves.stream().anyMatch(move -> move.index() != null);
    }
}
