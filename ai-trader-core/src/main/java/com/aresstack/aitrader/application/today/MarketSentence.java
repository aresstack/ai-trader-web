package com.aresstack.aitrader.application.today;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.OptionalDouble;

/**
 * The state of the markets in one sentence, worked out from their figures alone:
 * "Europa etwas fester, US-Börsen vorbörslich etwas schwächer, Öl steigt deutlich."
 */
public final class MarketSentence {
    /** What a move belongs to; the two regions are always mentioned, the rest only when it stands out. */
    public enum Group { EUROPE, USA, OIL, GOLD, EURO, RATES, OTHER }

    /** When a price was made. */
    public enum State {
        /** The exchange trades. */
        LIVE,
        /** An indication before the exchange opens. */
        EARLY,
        /** The closing price of {@link Move#day()}. */
        CLOSED
    }

    /**
     * The change of one market.
     *
     * @param change in percent; for {@link Group#RATES} in percentage points
     * @param tech   the market consists mostly of technology shares
     * @param day    the trading day the change belongs to
     */
    public record Move(Group group, double change, boolean tech, State state, LocalDate day) {
    }

    /** A gap between two indexes of a region from which on one word for both would be wrong. */
    private static final double APART = 1.0;

    private MarketSentence() {
    }

    /**
     * @param week the changes are those of a week, not of a day
     * @return empty when neither region is known
     */
    public static String of(List<Move> moves, LocalDate today, boolean week) {
        List<String> parts = new ArrayList<>();
        // A week moves about twice as far as a day.
        double scale = week ? 2 : 1;
        region(moves, Group.EUROPE, "Europa", "schloss", today, scale, week).ifPresent(parts::add);
        region(moves, Group.USA, "US-Börsen", "schlossen", today, scale, week).ifPresent(parts::add);
        if (parts.isEmpty()) return "";
        others(moves, scale).forEach(parts::add);
        return (week ? "Die Woche: " : "") + (week ? String.join(", ", parts) : TodayText.capital(String.join(", ", parts))) + ".";
    }

    private static java.util.Optional<String> region(List<Move> moves, Group group, String name, String closed, LocalDate today,
                                                     double scale, boolean week) {
        List<Move> mine = moves.stream().filter(move -> move.group() == group).toList();
        if (mine.isEmpty()) return java.util.Optional.empty();
        // Prices of different days are not averaged: what trades now comes first, then an indication, then the latest close.
        State state = mine.stream().map(Move::state).min(Comparator.naturalOrder()).orElseThrow();
        LocalDate day = mine.stream().filter(move -> move.state() == state).map(Move::day).max(Comparator.naturalOrder()).orElseThrow();
        List<Move> same = mine.stream().filter(move -> move.state() == state && move.day().equals(day)).toList();
        String when = week || state == State.LIVE ? "" : state == State.EARLY ? "vorbörslich " : closed + (day.equals(today) ? " " : " " + TodayText.ago(day, today) + " ");
        return java.util.Optional.of(name + " " + when + mood(same, scale));
    }

    private static String mood(List<Move> moves, double scale) {
        double mean = moves.stream().mapToDouble(Move::change).average().orElse(0);
        OptionalDouble tech = moves.stream().filter(Move::tech).mapToDouble(Move::change).average();
        OptionalDouble rest = moves.stream().filter(move -> !move.tech()).mapToDouble(Move::change).average();
        if (tech.isPresent() && rest.isPresent() && Math.abs(tech.getAsDouble() - rest.getAsDouble()) >= APART * scale) {
            return word(rest.getAsDouble(), scale) + ", Technologiewerte " + word(tech.getAsDouble(), scale);
        }
        double highest = moves.stream().mapToDouble(Move::change).max().orElse(0);
        double lowest = moves.stream().mapToDouble(Move::change).min().orElse(0);
        if (highest >= 0.3 * scale && lowest <= -0.3 * scale) return "uneinheitlich";
        return word(mean, scale);
    }

    /** One word for the change of a share market. */
    static String word(double change, double scale) {
        // By the figure the reader sees, which has two decimals.
        double size = Math.round(Math.abs(change) / scale * 100) / 100.0;
        if (size < 0.1) return "kaum verändert";
        String direction = change > 0 ? "fester" : "schwächer";
        return size < 0.5 ? "etwas " + direction : size < 1.5 ? direction : "deutlich " + direction;
    }

    /** What stands out beside the share markets, the two strongest at most. */
    private static List<String> others(List<Move> moves, double scale) {
        record Notable(String text, double strength) {
        }
        List<Notable> notable = new ArrayList<>();
        for (Move move : moves) {
            double threshold = switch (move.group()) {
                case OIL -> 1.5;
                case GOLD -> 1.0;
                case EURO -> 0.5;
                case RATES -> 0.05;
                default -> 0;
            } * scale;
            if (threshold == 0 || Math.abs(move.change()) < threshold) continue;
            boolean up = move.change() > 0;
            boolean strong = Math.abs(move.change()) >= 2 * threshold;
            String text = switch (move.group()) {
                case OIL -> "Öl " + (up ? "steigt" : "fällt");
                case GOLD -> "Gold " + (up ? "steigt" : "fällt");
                case EURO -> "der Euro " + (up ? "steigt" : "fällt");
                default -> "die Zinsen " + (up ? "steigen" : "fallen");
            } + (strong ? " deutlich" : "");
            notable.add(new Notable(text, Math.abs(move.change()) / threshold));
        }
        return notable.stream().sorted(Comparator.comparingDouble(Notable::strength).reversed()).limit(2).map(Notable::text).toList();
    }
}
