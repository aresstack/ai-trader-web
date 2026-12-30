package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.application.briefing.SessionMove;
import com.aresstack.aitrader.application.research.history.DailyBar;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * What the leading markets did on the day an economic date happened the last time. A move of a whole day has
 * many causes; it shows the order of magnitude, not the effect of one figure.
 */
public final class MarketReactions {
    /**
     * One market to look at.
     *
     * @param name     as the user reads it, e.g. "Dow Jones"
     * @param close    when it closes in German time; what comes later is answered the next day
     * @param inverted the series counts the other way round: euros in dollars, while the dollar is meant
     * @param bars     daily bars, oldest first
     */
    public record Market(String name, LocalTime close, boolean inverted, List<DailyBar> bars) {
        public Market {
            bars = bars == null ? List.of() : List.copyOf(bars);
        }
    }

    /** @param percent move of the day that answered, against the close before */
    public record Move(String market, LocalDate day, double percent) {
    }

    private MarketReactions() {
    }

    /** The moves after a date, in the order of the markets; markets without prices for that day are left out. */
    public static List<Move> after(GermanMoment moment, Collection<Market> markets) {
        List<Move> moves = new ArrayList<>();
        for (Market market : markets) {
            boolean tomorrow = moment.time() != null ? !moment.time().isBefore(market.close())
                    : moment.from() != null && !moment.from().isBefore(market.close());
            first(market.bars(), tomorrow ? moment.day().plusDays(1) : moment.day()).ifPresent(move ->
                    moves.add(new Move(market.name(), move.session(), market.inverted() ? inverse(move.percent()) : move.percent())));
        }
        return moves;
    }

    /** The first session on or after a day, at most four days later: a long weekend, not a gap in the series. */
    private static Optional<SessionMove> first(List<DailyBar> bars, LocalDate day) {
        for (int index = 1; index < bars.size(); index++) {
            LocalDate session = bars.get(index).session();
            if (session.isBefore(day)) continue;
            if (session.isAfter(day.plusDays(4))) return Optional.empty();
            var percent = SessionMove.percent(bars.get(index - 1).close(), bars.get(index).close());
            return percent.isEmpty() ? Optional.empty() : Optional.of(new SessionMove(session, bars.get(index - 1).session(), percent.getAsDouble()));
        }
        return Optional.empty();
    }

    private static double inverse(double percent) {
        return (1 / (1 + percent / 100) - 1) * 100;
    }

    /**
     * The last time the same topic of the same country was due before an item, as far as the calendar knows.
     *
     * @param earlier items before it, in any order
     */
    public static Optional<CalendarItem> lastTime(CalendarItem item, Collection<CalendarItem> earlier) {
        if (item.topic() == null) return Optional.empty();
        return earlier.stream().filter(other -> other.topic() == item.topic() && other.country().equals(item.country()) && other.day().isBefore(item.day()))
                // Weekly and stray rows of a topic are not its main release.
                .filter(other -> other.size() == item.size()).max(Comparator.comparing(CalendarItem::day));
    }
}
