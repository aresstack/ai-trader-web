package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.application.finder.FittingProducts.Result;
import com.aresstack.aitrader.application.finder.KeyFigures;
import com.aresstack.aitrader.application.finder.KeyFigures.Figure;
import com.aresstack.aitrader.domain.finder.ProductNames;
import demo.ui.fx.present.Presentable;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What the finder window paints, as one list for the advisors: the target in its chart, the picture of gain and loss
 * with the result of every product, and the key figures. A figure is called by its name, so "Omega" or "Barriere" is
 * found although it may stand in a popup, or belong to another product of the list that is chosen then.
 */
final class FinderPresentation implements Presentable {
    private static final String UNDERLYING = "Basiswert";

    /** A figure of a product that is in the list but not chosen. */
    private record Elsewhere(FittingProduct product, Figure figure) {
    }

    private final ProductFinderView view;
    private Result known;
    private Map<String, Elsewhere> elsewhere = Map.of();
    private boolean opened;

    FinderPresentation(ProductFinderView view) {
        this.view = view;
    }

    @Override public String heading() {
        return "Kursziel im Chart, Auszahlungsbild und Kennzahlen des gewählten Produkts";
    }

    @Override public List<Choice> choices() {
        return view.payoff().choices();
    }

    @Override public List<Item> items() {
        List<Item> items = new ArrayList<>();
        if (view.share() != null && view.chart().getScene() != null) {
            items.add(new Item(UNDERLYING, UNDERLYING + ": " + view.share().name() + ", daran hängt der Wert der Produkte"));
            items.addAll(view.chart().items());
        }
        items.addAll(view.payoff().items());
        for (Figure figure : view.figures().figures()) items.add(new Item(figure.name(), figure.name() + " " + figure.text()));
        return items;
    }

    @Override public List<Item> all() {
        List<Item> items = new ArrayList<>(items());
        elsewhere().forEach((name, other) -> {
            if (view.figures().value(name) == null) items.add(new Item(name, name + " " + other.figure().text() + " (" + ProductNames.brief(other.product().answer().terms()).whole() + ")"));
        });
        return items;
    }

    /** Figures the best products of the other kinds have; worked out once for every result. */
    private Map<String, Elsewhere> elsewhere() {
        Result now = view.shown();
        if (now == known) return elsewhere;
        Map<String, Elsewhere> found = new LinkedHashMap<>();
        if (now != null && now.expectation() != null && now.inputs() != null) {
            for (FittingProduct product : now.bestOfEach()) {
                view.analysis().purchase(product.answer(), now.expectation().stake(), now.inputs())
                        .ifPresent(purchase -> KeyFigures.of(purchase, now.unit(), now.inputs().fxRate().value(), view.today())
                                .forEach(figure -> found.putIfAbsent(figure.name(), new Elsewhere(product, figure))));
            }
        }
        known = now;
        elsewhere = found;
        return elsewhere;
    }

    @Override public Optional<Spot> show(String id) {
        if (view.chart().getScene() != null && !id.startsWith("payoff")) {
            Optional<Spot> there = view.chart().show(id.equals(UNDERLYING) ? "now" : id);
            if (there.isPresent()) return there;
        }
        Optional<Spot> painted = view.payoff().point(id);
        if (painted.isPresent()) {
            opened |= view.reveal();
            return painted;
        }
        if (view.figures().value(id) == null) {
            Elsewhere other = elsewhere().get(id);
            // The figures of the product follow a moment later; until then there is nothing to frame yet.
            if (other == null || !view.table().choose(ProductRow.of(other.product()).key())) return Optional.empty();
        }
        opened |= view.reveal();
        return Optional.of(new Spot(view.figures(), () -> place(id)));
    }

    /** The name of a figure and its value together. */
    private Bounds place(String name) {
        Node value = view.figures().value(name);
        Parent facts = value == null ? null : value.getParent();
        if (facts == null || facts.getScene() == null) return null;
        Node caption = facts.getChildrenUnmodifiable().get(facts.getChildrenUnmodifiable().indexOf(value) - 1);
        Bounds from = caption.getBoundsInParent(), to = value.getBoundsInParent();
        double left = Math.min(from.getMinX(), to.getMinX()) - 3, top = Math.min(from.getMinY(), to.getMinY()) - 1;
        return facts.localToParent(ChartParts.box(left, top, Math.max(from.getMaxX(), to.getMaxX()) + 3 - left, Math.max(from.getMaxY(), to.getMaxY()) + 1 - top));
    }

    @Override public void release() {
        view.payoff().release();
        if (opened) view.conceal();
        opened = false;
    }

    @Override public boolean loading() {
        return view.share() != null && view.shown() == null;
    }
}
