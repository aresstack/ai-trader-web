package demo.ui.fx.research.insight;

import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;

/** What the user has put together so far, as short names in a row or as sentences below each other; each can be taken away again. */
final class Chosen<T> {
    private final Pane place;
    private final Function<T, String> name;
    private final List<T> values = new ArrayList<>();
    private Runnable changed = () -> { };

    private Chosen(Pane place, String style, Function<T, String> name) {
        this.place = place;
        this.name = name;
        place.getStyleClass().add(style);
        place.setMinWidth(0);
        place.managedProperty().bind(place.visibleProperty());
        fill();
    }

    /** @param name what stands on a chip */
    static <T> Chosen<T> chips(Function<T, String> name) {
        return new Chosen<>(new FlowPane(5, 5), "chosen-chips", name);
    }

    /** @param name the sentence for a value */
    static <T> Chosen<T> lines(Function<T, String> name) {
        return new Chosen<>(new VBox(2), "chosen-lines", name);
    }

    Pane node() {
        return place;
    }

    List<T> values() {
        return List.copyOf(values);
    }

    void onChange(Runnable listener) {
        changed = listener;
    }

    /** Adds what is not there yet. */
    void add(T value) {
        if (values.contains(value)) return;
        values.add(value);
        fill();
        changed.run();
    }

    void addAll(Collection<T> more) {
        more.forEach(this::add);
    }

    /** The names may read differently by now. */
    void fill() {
        place.getChildren().setAll(values.stream().map(this::entry).toList());
        place.setVisible(!values.isEmpty());
    }

    private Node entry(T value) {
        String text = name.apply(value);
        Label label = new Label(text);
        label.setWrapText(true);
        label.setMinWidth(0);
        label.setMinHeight(Region.USE_PREF_SIZE);
        IconButton away = new IconButton(Icons.CLOSE, "Entfernen");
        away.setAccessibleText(text + " entfernen");
        away.setOnAction(event -> {
            values.remove(value);
            fill();
            changed.run();
        });
        HBox entry = new HBox(2, label, away);
        entry.getStyleClass().add("chosen");
        entry.setAlignment(Pos.CENTER_LEFT);
        entry.setMinWidth(0);
        if (place instanceof VBox) {
            label.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(label, Priority.ALWAYS);
        }
        return entry;
    }
}
