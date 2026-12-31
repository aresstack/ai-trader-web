package com.aresstack.aitrader.application.watchlist.tools;

import com.aresstack.aitrader.application.watchlist.NextDate;
import com.aresstack.aitrader.application.watchlist.WatchHint;
import com.aresstack.aitrader.application.watchlist.Watched;
import com.aresstack.aitrader.application.watchlist.WishWay;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.OptionalDouble;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** In which order an advisor hears the values of a list, by the question the user has asked. */
enum ReadingOrder {
    /** What needs attention today, then what else there is to say, then what moves most. */
    URGENT(Comparator.comparing(ReadingOrder::urgency).reversed().thenComparing(ReadingOrder::moving, Comparator.reverseOrder()), "wichtig", "dringend", "important"),
    FALLING(by(ReadingOrder::change, false), "gefallen", "fallen", "verlierer", "losers", "down"),
    RISING(by(ReadingOrder::change, true), "gestiegen", "steigen", "gewinner", "winners", "up"),
    /** Whatever the direction. */
    MOVING(Comparator.comparing(ReadingOrder::moving, Comparator.reverseOrder()), "bewegung", "movers"),
    /** What has come down most from where it stood in the last weeks, measured by how far it moves on a usual day. */
    CHEAP(Comparator.comparing((Watched value) -> value.wish().map(WishWay::there).orElse(false)).reversed().thenComparing(ReadingOrder::depth, Comparator.reverseOrder()),
            "günstig", "guenstig", "billig", "pullback"),
    DATE(by(value -> value.nextDate().orElse(null), Comparator.<NextDate>naturalOrder()), "termin", "termine", "dates", "earnings"),
    WISH(by(value -> value.wish().orElse(null), Comparator.<WishWay>naturalOrder()), "wunschkurs", "wunsch"),
    /** As the user has put them. */
    LIST((one, other) -> 0, "liste", "own", "given");

    private final Comparator<Watched> order;
    private final List<String> words;

    ReadingOrder(Comparator<Watched> order, String... words) {
        this.order = order;
        this.words = Stream.concat(Stream.of(id()), Stream.of(words)).toList();
    }

    String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    static String ids() {
        return Stream.of(values()).map(ReadingOrder::id).collect(Collectors.joining(", "));
    }

    /** @throws IllegalArgumentException in words for the advisor when there is none like this */
    static ReadingOrder parse(String text) {
        String word = text.strip().toLowerCase(Locale.GERMAN);
        for (ReadingOrder order : values()) if (order.words.contains(word)) return order;
        throw new IllegalArgumentException("Eine Reihenfolge „" + text.strip() + "“ gibt es nicht. Es gibt: " + ids() + ".");
    }

    List<Watched> sorted(List<Watched> values) {
        List<Watched> sorted = new ArrayList<>(values);
        sorted.sort(order);
        return sorted;
    }

    // ── What it goes by ────────────────────────────────────────

    private static int urgency(Watched value) {
        return value.hint().map(WatchHint::rank).filter(rank -> rank >= WatchHint.LOOK).orElse(0);
    }

    private static double moving(Watched value) {
        return value.change().map(change -> Math.abs(change.doubleValue())).orElse(-1.0);
    }

    private static Double change(Watched value) {
        return value.change().map(Number::doubleValue).orElse(null);
    }

    /** How many usual days it would take to make up for the fall; what is not known comes last. */
    private static double depth(Watched value) {
        OptionalDouble fallen = Course.fallen(value);
        if (fallen.isEmpty()) return -1;
        Double usual = value.figures().move();
        return fallen.getAsDouble() / (usual == null || usual <= 0 ? 1 : usual);
    }

    private static Comparator<Watched> by(Function<Watched, Double> figure, boolean largestFirst) {
        return by(figure, largestFirst ? Comparator.<Double>reverseOrder() : Comparator.<Double>naturalOrder());
    }

    /** What is missing comes last, whatever the direction. */
    private static <T> Comparator<Watched> by(Function<Watched, T> figure, Comparator<T> order) {
        return Comparator.comparing(figure, Comparator.nullsLast(order));
    }
}
