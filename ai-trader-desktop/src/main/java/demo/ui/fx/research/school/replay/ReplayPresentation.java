package demo.ui.fx.research.school.replay;

import com.aresstack.aitrader.domain.replay.ReplayResult;
import com.aresstack.aitrader.domain.replay.ReplaySnapshot;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.school.replay.ReplayChart.Place;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

import static com.aresstack.aitrader.domain.replay.ReplayWords.price;
import static com.aresstack.aitrader.domain.replay.ReplayWords.signed;

/** What an advisor can name and point at in the picture of a case; like the user it knows nothing that is still to come. */
final class ReplayPresentation implements Presentable {
    private final ReplayChart chart;
    private final BooleanSupplier shown;
    private final BooleanSupplier loading;

    /** @param shown whether the picture is on screen */
    ReplayPresentation(ReplayChart chart, BooleanSupplier shown, BooleanSupplier loading) {
        this.chart = chart;
        this.shown = shown;
        this.loading = loading;
    }

    @Override public String heading() {
        return "Im Kursverlauf";
    }

    @Override public List<Item> items() {
        ReplaySnapshot seen = chart.seen();
        if (seen == null || !shown.getAsBoolean()) return List.of();
        List<Item> items = new ArrayList<>();
        add(items, Place.ASKED, "Der Stichtag, Kurs 100");
        if (chart.until() > 0) add(items, Place.NOW, "Tag " + chart.until() + ", Kurs " + price(seen.bars().get(seen.first(chart.until())).close()));
        if (seen.span() > 0) add(items, Place.SPAN, "Der Abschnitt, nach dem gefragt ist: " + seen.span() + " Tage");
        if (!Double.isNaN(seen.level())) add(items, Place.LEVEL, "Das alte Hoch bei " + price(seen.level()));
        if (!Double.isNaN(seen.stop())) add(items, Place.STOP, "Der Stopp bei " + price(seen.stop()));
        if (!Double.isNaN(seen.target())) add(items, Place.TARGET, "Das Ziel bei " + price(seen.target()));
        boolean warrants = !seen.offers().isEmpty();
        if (warrants) {
            add(items, Place.STRIKES, "Die Basispreise: " + seen.offers().stream().map(offer -> offer.name() + " bei " + Math.round(offer.strike())).collect(Collectors.joining(", ")));
        }
        if (seen.position() != null) add(items, Place.ENTRY, "Der Kauf" + (warrants ? ", Kurs der Aktie " : " bei ") + price(seen.position().entry()));
        if (seen.over() && chart.until() >= seen.reveal().result().exitDay() && seen.reveal().result().bought()) {
            ReplayResult result = seen.reveal().result();
            add(items, Place.EXIT, warrants ? "Der Verkauf, Kurs der Aktie " + price(result.exit()) + ", der Schein brachte " + signed(result.percent())
                    : "Der Verkauf bei " + price(result.exit()) + ", " + signed(result.percent()));
        }
        add(items, Place.PATTERN, "Das Muster, um das es ging");
        add(items, Place.FUTURE, "Die Tage, die noch kommen; ihre Kurse sind verdeckt");
        return items;
    }

    private void add(List<Item> items, Place place, String text) {
        if (chart.area(place).isPresent()) items.add(new Item(id(place), text));
    }

    private static String id(Place place) {
        return place.name().toLowerCase(Locale.ROOT);
    }

    @Override public Optional<Spot> show(String id) {
        for (Place place : Place.values()) {
            if (id(place).equals(id) && shown.getAsBoolean() && chart.area(place).isPresent()) {
                return Optional.of(new Spot(chart, () -> chart.area(place).orElse(null)));
            }
        }
        return Optional.empty();
    }

    @Override public void release() {
        // Nothing is marked in the picture itself.
    }

    @Override public boolean loading() {
        return loading.getAsBoolean();
    }
}
