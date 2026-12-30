package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.KeyFigures.Figure;
import demo.ui.fx.ui.Facts;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The technical figures of the chosen product for one who wants to know them exactly; every name explains itself through the glossary. */
final class ProductFigures extends StackPane {
    private final Map<String, Label> values = new LinkedHashMap<>();
    private List<Figure> figures = List.of();

    ProductFigures() {
        setId("finder-figures");
        getStyleClass().add("figures");
        setMinSize(0, 0);
    }

    void show(List<Figure> next) {
        if (next.equals(figures)) return;
        figures = List.copyOf(next);
        if (!figures.stream().map(Figure::name).toList().equals(List.copyOf(values.keySet()))) {
            values.clear();
            Facts facts = new Facts();
            for (Figure figure : figures) values.put(figure.name(), facts.add(figure.name()));
            if (figures.isEmpty()) getChildren().clear();
            else getChildren().setAll(facts);
        }
        for (Figure figure : figures) values.get(figure.name()).setText(figure.text());
    }

    List<Figure> figures() {
        return figures;
    }

    /** The value of a figure, to point at it; null when the chosen product has none of that name. */
    Node value(String name) {
        return values.get(name);
    }
}
