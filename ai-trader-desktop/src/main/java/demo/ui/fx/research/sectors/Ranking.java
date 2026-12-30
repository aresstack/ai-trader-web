package demo.ui.fx.research.sectors;

import demo.ui.fx.research.screener.Change;
import javafx.geometry.HPos;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import java.util.List;
import java.util.function.Consumer;

/** A short list of shares or sectors with what they did, the strongest or the weakest first; a click leads to one of them. */
final class Ranking extends GridPane {
    /** @param key names the row in the tree of the sectors */
    record Entry(String key, String name, double change) {
    }

    private final Label title = new Label();
    private final Consumer<String> chosen;
    private List<Entry> entries = List.of();

    Ranking(String title, Consumer<String> chosen) {
        this.chosen = chosen;
        this.title.setText(title);
        this.title.getStyleClass().add("caption");
        this.title.setMinWidth(0);
        getStyleClass().add("ranking");
        setHgap(8);
        setVgap(1);
        ColumnConstraints names = new ColumnConstraints(30, 100, Double.MAX_VALUE);
        names.setHgrow(Priority.ALWAYS);
        ColumnConstraints numbers = new ColumnConstraints(Region.USE_PREF_SIZE, Region.USE_COMPUTED_SIZE, Region.USE_PREF_SIZE);
        numbers.setHalignment(HPos.RIGHT);
        getColumnConstraints().setAll(names, numbers);
        setMinWidth(0);
        show(List.of());
    }

    void show(List<Entry> next) {
        if (next.equals(entries) && !getChildren().isEmpty()) return;
        entries = next;
        getChildren().clear();
        add(title, 0, 0, 2, 1);
        for (int i = 0; i < next.size(); i++) {
            Entry entry = next.get(i);
            Hyperlink name = new Hyperlink(entry.name());
            name.setMinWidth(0);
            name.setTooltip(new Tooltip(entry.name()));
            name.setFocusTraversable(false);
            name.setOnAction(event -> chosen.accept(entry.key()));
            Label change = new Label(Change.percent(entry.change(), 1));
            Change.colour(change, entry.change(), 2);
            addRow(i + 1, name, change);
        }
    }

    List<Entry> entries() {
        return entries;
    }

    /** How wide it has to be for every name to be readable. */
    double needed() {
        applyCss();
        double names = 0, numbers = 0;
        for (Node node : getChildren()) {
            if (node instanceof Hyperlink name) names = Math.max(names, name.prefWidth(-1));
            else if (node != title && node instanceof Label number) numbers = Math.max(numbers, number.prefWidth(-1));
        }
        return snapSizeX(names) + getHgap() + snapSizeX(numbers);
    }

    String title() {
        return title.getText();
    }
}
