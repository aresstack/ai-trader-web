package demo.ui.fx.present;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.HistoricalChartView;
import demo.ui.fx.chart.ComparisonControl;
import demo.ui.fx.chart.ComparisonControl.Course;
import demo.ui.fx.chart.ComparisonSource;
import demo.ui.fx.chart.ComparisonSource.Offer;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Puts another course beside the one in a chart, in percent, as the user does with the chart's own button: the index a
 * share belongs to, its industry, what is behind a warrant, or anything by its name. What it answers is what the legend
 * of the chart says, so advisor and picture never disagree.
 */
final class ChartCompare {
    /** What people call the three that follow the charted security. */
    private static final Map<String, String> FOLLOWING = Map.ofEntries(Map.entry("index", ComparisonSource.INDEX), Map.entry("leitindex", ComparisonSource.INDEX),
            Map.entry("markt", ComparisonSource.INDEX), Map.entry("gesamtmarkt", ComparisonSource.INDEX), Map.entry("market", ComparisonSource.INDEX),
            Map.entry("branche", ComparisonSource.SECTOR), Map.entry("branchenindex", ComparisonSource.SECTOR), Map.entry("sektor", ComparisonSource.SECTOR),
            Map.entry("sector", ComparisonSource.SECTOR), Map.entry("industry", ComparisonSource.SECTOR),
            Map.entry("basiswert", ComparisonSource.UNDERLYING), Map.entry("underlying", ComparisonSource.UNDERLYING));
    /** So long the prices of a new line may take before the answer goes without them. */
    private static final long PATIENCE = TimeUnit.SECONDS.toNanos(12);

    private record Beside(ComparisonSource source, Instrument charted, Listing listing) {
    }

    private final Stagehand windows;
    private final Function<String, HistoricalChartView> charts;

    /** @param charts the chart of a window by its id, on the JavaFX thread */
    ChartCompare(Stagehand windows, Function<String, HistoricalChartView> charts) {
        this.windows = windows;
        this.charts = charts;
    }

    /**
     * @param with what to put beside the chart or to take away; empty only tells what is there
     * @param show false takes it away; with nothing named, everything
     */
    String compare(String panel, String with, boolean show) {
        String id = windows.panelId(panel);
        String asked = with.strip();
        if (!asked.isEmpty() || !show) windows.toFront(id);
        windows.settle(id);
        if (!show) return remove(id, asked);
        if (!asked.isEmpty()) return add(id, asked);
        String there = told(id);
        return there.isEmpty() ? "Im Chart steht nichts daneben. Mit with stellst du etwas dazu, z. B. index." : there;
    }

    private String add(String id, String asked) {
        Offer offer = offer(id, asked);
        Stagehand.onFx(() -> {
            ComparisonControl control = control(id);
            if (control.chosen(offer.subject())) {
                control.setHidden(offer.subject(), false);
            } else if (control.full()) {
                throw new IllegalArgumentException("Es stehen schon drei daneben: " + names(control.beside()) + ". Nimm erst eines davon weg (show=false).");
            } else {
                control.add(offer.subject(), offer.label());
            }
            return null;
        });
        Course course = drawn(id, offer.subject());
        if (!course.drawn() && !course.reason().isEmpty()) {
            Stagehand.onFx(() -> {
                control(id).remove(offer.subject());
                return null;
            });
            throw new IllegalArgumentException(course.label() + ": " + course.reason());
        }
        return course.label() + " steht jetzt daneben. " + told(id);
    }

    private String remove(String id, String asked) {
        String gone = Stagehand.onFx(() -> {
            ComparisonControl control = control(id);
            List<Course> there = control.beside();
            if (there.isEmpty()) return "";
            String following = FOLLOWING.get(asked.toLowerCase(Locale.ROOT));
            List<Course> meant = asked.isEmpty() || asked.equalsIgnoreCase("alle") || asked.equalsIgnoreCase("all") ? there
                    : there.stream().filter(course -> course.subject().equals(following) || course.subject().equalsIgnoreCase(asked)
                    || course.label().toLowerCase(Locale.ROOT).contains(asked.toLowerCase(Locale.ROOT))).toList();
            if (meant.isEmpty()) throw new IllegalArgumentException("„" + asked + "“ steht nicht daneben. Daneben: " + names(there) + ".");
            control.remove(meant.stream().map(Course::subject).toArray(String[]::new));
            return names(meant) + (meant.size() == 1 ? " ist weg. " : " sind weg. ");
        });
        return gone.isEmpty() ? "Im Chart stand nichts daneben." : (gone + told(id)).strip();
    }

    // ── What is meant ──────────────────────────────────────────

    /** Asks the broker for a name it does not know, so it runs on the caller's thread. */
    private Offer offer(String id, String asked) {
        Beside chart = Stagehand.onFx(() -> new Beside(control(id).source(), control(id).instrument(), control(id).listing()));
        if (chart.source() == null || chart.charted() == null) {
            throw new IllegalArgumentException("Dieser Chart zeigt gerade kein Wertpapier, neben das sich etwas stellen lässt.");
        }
        List<Offer> natural = chart.source().natural(chart.charted(), chart.listing());
        String following = FOLLOWING.get(asked.toLowerCase(Locale.ROOT));
        if (following != null) {
            return usable(natural.stream().filter(offer -> offer.subject().equals(following)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Einen Basiswert haben nur Optionsscheine und andere Derivate; im Chart steht "
                            + chart.charted().name() + ".")));
        }
        Predicate<Offer> exact = offer -> Stream.of(offer.title(), offer.label(), offer.subject()).anyMatch(asked::equalsIgnoreCase);
        // What follows the chart comes first: with the next share the line is that share's index as well.
        Optional<Offer> known = Stream.concat(natural.stream().filter(Offer::available), chart.source().indexes(chart.charted()).stream()).filter(exact).findFirst();
        if (known.isPresent()) return usable(known.get());
        ComparisonSource.Hits hits = chart.source().search(asked);
        return usable(hits.offers().stream().filter(exact.or(offer -> List.of(offer.detail().split(" · ")).contains(asked.toUpperCase(Locale.ROOT)))).findFirst()
                .or(() -> hits.offers().stream().filter(Offer::available).findFirst())
                .orElseThrow(() -> new IllegalArgumentException("Zu „" + asked + "“ finde ich nichts, das sich danebenstellen lässt."
                        + (hits.hint().isEmpty() ? "" : " " + hits.hint()))));
    }

    private static Offer usable(Offer offer) {
        if (!offer.available()) throw new IllegalArgumentException(offer.title() + ": " + offer.reason());
        return offer;
    }

    // ── What became of it ──────────────────────────────────────

    /** Waits until the line is drawn or it is known why not. */
    private Course drawn(String id, String subject) {
        long until = System.nanoTime() + PATIENCE;
        while (true) {
            Course course = Stagehand.onFx(() -> control(id).beside().stream().filter(known -> known.subject().equals(subject)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Der Vergleich ist wieder aus dem Chart verschwunden.")));
            if (course.drawn() || !course.reason().isEmpty() || System.nanoTime() > until) return course;
            Stagehand.pause(120);
        }
    }

    /** What the legend says, and with one line beside the chart who did better. Empty while nothing is there. */
    private String told(String id) {
        return Stagehand.onFx(() -> {
            ComparisonControl control = control(id);
            StringBuilder text = new StringBuilder();
            for (String line : control.describe()) text.append(line).append(line.endsWith(".") ? " " : ". ");
            List<Course> drawn = control.beside().stream().filter(Course::drawn).toList();
            if (drawn.size() == 1) {
                double ahead = control.own() - drawn.getFirst().percent();
                text.append("Der Wert im Chart lief ").append(Math.abs(ahead) < 0.05 ? "genauso." : BriefingText.number(Math.abs(ahead), 1)
                        + " Prozentpunkte " + (ahead > 0 ? "besser." : "schlechter."));
            }
            return text.toString().strip();
        });
    }

    private static String names(List<Course> courses) {
        return String.join(", ", courses.stream().map(Course::label).toList());
    }

    private ComparisonControl control(String id) {
        return charts.apply(id).comparison();
    }
}
