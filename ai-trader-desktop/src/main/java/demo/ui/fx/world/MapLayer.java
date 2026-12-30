package demo.ui.fx.world;

import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.WorldEvents;
import com.aresstack.aitrader.application.world.WorldMarkets;

import java.awt.Color;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/**
 * What a map mode shows of the world: the colour of the countries, what stands on them, what the pointer says about one,
 * and what the colours mean. All four belong together, so a sign is never read by the scale of another mode.
 */
interface MapLayer {
    /**
     * The scale at the bottom of the globe.
     *
     * @param look    style class of its colours
     * @param meaning what they stand for, for its tooltip
     */
    record Scale(String look, String meaning) {
    }

    /** @return null leaves the country the colour of plain land */
    Color colour(String code);

    /** What stands on the countries, the most important first. */
    List<GlobeSigns.Sign> signs();

    /** What the pointer says behind the name of a country; empty for nothing. */
    String hint(String code);

    /** Null while the colours are no scale. */
    Scale scale();

    /**
     * Whether the map is read like a page of an atlas: a colour means the same all over the world, so there is no day and
     * night on it, and the trading places are left out.
     */
    default boolean atlas() {
        return false;
    }

    // ── The modes whose data the globe has anyway ───────────────

    /** More countries with events than this are only coloured; their numbers would cover the map. */
    int MOST_COUNTS = 14;

    private static List<GlobeSigns.Sign> counts(Map<String, Integer> counts) {
        Predicate<String> along = only(counts);
        return counts.entrySet().stream().sorted(Comparator.comparing((Map.Entry<String, Integer> entry) -> along.test(entry.getKey()))
                        .thenComparing(Map.Entry.<String, Integer>comparingByValue().reversed()).thenComparing(Map.Entry.comparingByKey()))
                .limit(MOST_COUNTS).map(entry -> GlobeSigns.Sign.count(entry.getKey(), entry.getValue())).toList();
    }

    /**
     * The members of the euro area that have nothing beyond what all of them share, e.g. a decision of the central bank. Named
     * one by one they would push aside the countries that have something of their own.
     *
     * @param counts how much there is per country, by ISO code
     */
    static Predicate<String> only(Map<String, Integer> counts) {
        int shared = HeadlinePlaces.euroMembers().stream().mapToInt(code -> counts.getOrDefault(code, 0)).min().orElse(0);
        return code -> shared > 0 && counts.getOrDefault(code, 0) <= shared && HeadlinePlaces.euroMembers().contains(code);
    }

    /** Where something is going on, and which countries the chosen event is about. */
    record Cases(GlobePane.Marks marks) implements MapLayer {
        @Override public Color colour(String code) {
            return WorldTexture.heated(WorldTexture.Palette.dark(), marks.strength().getOrDefault(code, 0.0));
        }

        @Override public List<GlobeSigns.Sign> signs() {
            return counts(marks.counts());
        }

        @Override public String hint(String code) {
            int count = marks.counts().getOrDefault(code, 0);
            return count == 0 ? "" : WorldText.events(count);
        }

        @Override public Scale scale() {
            return new Scale("heat", (marks.about().isEmpty() ? "" : "Kräftig: " + marks.about() + ". ")
                    + "Schwach: Länder, in denen sonst etwas läuft. Die Zahl nennt, zu wie vielen laufenden Vorgängen ein Land gehört.");
        }
    }

    /** What the lead index of each country did on the day shown. */
    record Prices(WorldMarkets markets, LocalDate day) implements MapLayer {
        /** Where there is room for few numbers, those of the largest markets are shown. */
        private static final List<String> LARGEST = List.of("US", "CN", "JP", "DE", "IN", "GB", "FR", "CA", "KR", "HK", "CH", "AU", "BR", "NL", "IT", "ES");

        @Override public Color colour(String code) {
            return markets.move(code, day).map(move -> WorldTexture.moved(move.percent())).orElse(null);
        }

        @Override public List<GlobeSigns.Sign> signs() {
            return markets.moves(day).stream().sorted(Comparator.comparingInt((WorldMarkets.Move move) -> {
                int rank = LARGEST.indexOf(move.index().countryCode());
                return rank < 0 ? LARGEST.size() : rank;
            })).map(move -> move(move.index().countryCode(), move.percent())).toList();
        }

        @Override public String hint(String code) {
            return markets.move(code, day).map(move -> move.index().name() + " " + WorldText.percent(move.percent())).orElse("");
        }

        @Override public Scale scale() {
            return new Scale("moves", String.format(Locale.GERMANY,
                    "Kurse: Veränderung des Leitindex eines Landes gegenüber dem Schluss des Handelstags davor. "
                            + "Volles Rot ab −%1$.0f %%, volles Grün ab +%1$.0f %%, dazwischen entsprechend blasser, "
                            + "grau bei weniger als 0,05 %%. Länder ohne Leitindex oder ohne Kurs bleiben ungefärbt.",
                    WorldTexture.FULL_MOVE));
        }
    }

    /** The sign of a price move; its colour says up or down. */
    static GlobeSigns.Sign move(String code, double percent) {
        int direction = WorldText.direction(percent);
        return new GlobeSigns.Sign(code, WorldText.rounded(percent), List.of(), direction > 0 ? "up" : direction < 0 ? "down" : "flat");
    }

    /** Where dates are due in the coming days. */
    record Dates(WorldEvents events, int days) implements MapLayer {
        @Override public Color colour(String code) {
            return WorldTexture.heated(WorldTexture.Palette.dark(), WorldText.heat(events.count(code), events.most()));
        }

        @Override public List<GlobeSigns.Sign> signs() {
            Map<String, Integer> counts = new HashMap<>();
            events.byCountry().keySet().forEach(code -> counts.put(code, events.count(code)));
            return counts(counts);
        }

        @Override public String hint(String code) {
            int count = events.count(code);
            return count == 0 ? "" : count + (count == 1 ? " Termin in " : " Termine in ") + days + " Tagen";
        }

        @Override public Scale scale() {
            int most = events.most();
            return new Scale("heat", "Termine: wie viele Termine ein Land in den nächsten " + days + " Tagen hat. Voll gefärbt ist das Land mit den meisten"
                    + (most > 0 ? " (derzeit " + most + ")" : "") + ", die übrigen im Verhältnis dazu; ein Land ohne Termin bleibt ungefärbt.");
        }
    }
}
