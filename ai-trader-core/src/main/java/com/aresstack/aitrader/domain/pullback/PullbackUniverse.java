package com.aresstack.aitrader.domain.pullback;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * The stocks that are searched for falls.
 *
 * @param id      stable key for settings and tools
 * @param label   name in the list of choices
 * @param group   the region a single index belongs to; empty for a region itself
 * @param indexes codes of the indexes whose members form it, the best known first; empty for the
 *                user's own stocks
 */
public record PullbackUniverse(String id, String label, String group, List<String> indexes) {
    /** Watchlists and holdings. */
    public static final PullbackUniverse MINE = new PullbackUniverse("mine", "Meine Werte", "", List.of());
    public static final PullbackUniverse USA = new PullbackUniverse("us", "USA", "", List.of("dji", "ndx", "sp500"));
    public static final PullbackUniverse GERMANY = new PullbackUniverse("de", "Deutschland", "", List.of("dax", "mdax", "tecdax", "sdax"));
    public static final PullbackUniverse EUROPE = new PullbackUniverse("eu", "Europa", "", List.of("estoxx50"));

    private static final List<PullbackUniverse> ALL = List.of(MINE,
            USA, index("sp500", "S&P 500", USA), index("ndx", "Nasdaq 100", USA), index("dji", "Dow Jones", USA),
            GERMANY, index("dax", "DAX", GERMANY), index("mdax", "MDAX", GERMANY), index("sdax", "SDAX", GERMANY), index("tecdax", "TecDAX", GERMANY),
            EUROPE);

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final LocalTime US_OPEN = LocalTime.of(9, 30);
    private static final LocalTime MORNING = LocalTime.of(8, 0);

    public PullbackUniverse {
        Objects.requireNonNull(id, "id");
        label = label == null || label.isBlank() ? id : label;
        group = group == null ? "" : group;
        indexes = indexes == null ? List.of() : List.copyOf(indexes);
    }

    private static PullbackUniverse index(String code, String label, PullbackUniverse region) {
        return new PullbackUniverse(code, label, region.id(), List.of(code));
    }

    /** Everything that can be chosen: the user's stocks, then each region followed by its indexes. */
    public static List<PullbackUniverse> all() {
        return ALL;
    }

    /** True for a single index of a region. */
    public boolean single() {
        return !group.isEmpty();
    }

    /** The universe with this id or name; empty when nothing fits. */
    public static Optional<PullbackUniverse> of(String text) {
        String wanted = text == null ? "" : text.strip().toLowerCase(Locale.ROOT);
        for (PullbackUniverse universe : ALL) {
            if (universe.id.equals(wanted) || universe.label.toLowerCase(Locale.ROOT).equals(wanted)) return Optional.of(universe);
        }
        return switch (wanted) {
            case "watchlist", "depot", "meine", "own" -> Optional.of(MINE);
            case "usa", "amerika", "united states" -> Optional.of(USA);
            case "germany", "deutsch" -> Optional.of(GERMANY);
            case "europe", "euro stoxx 50", "eurostoxx50", "estoxx50" -> Optional.of(EUROPE);
            case "nasdaq", "nasdaq100" -> of("ndx");
            case "sp 500", "s&p500" -> of("sp500");
            case "dow", "dowjones" -> of("dji");
            default -> Optional.empty();
        };
    }

    /**
     * What is worth looking at now: American stocks from the opening in New York until the next
     * morning and all weekend, German ones in between.
     */
    public static PullbackUniverse byClock(Instant now) {
        LocalDateTime berlin = now.atZone(BERLIN).toLocalDateTime();
        if (berlin.getDayOfWeek() == DayOfWeek.SATURDAY || berlin.getDayOfWeek() == DayOfWeek.SUNDAY) return USA;
        if (berlin.toLocalTime().isBefore(MORNING)) return USA;
        LocalDateTime newYork = now.atZone(NEW_YORK).toLocalDateTime();
        boolean opened = newYork.toLocalDate().equals(berlin.toLocalDate()) && !newYork.toLocalTime().isBefore(US_OPEN);
        return opened ? USA : GERMANY;
    }
}
