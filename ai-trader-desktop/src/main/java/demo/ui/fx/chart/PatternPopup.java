package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.pattern.PatternDirection;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import demo.ui.fx.ui.SearchField;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import javafx.util.StringConverter;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Which patterns a chart recognises: a search field over the catalogue and three groups (chart
 * formations, candlestick patterns, trend), each with one box for the whole group and one box
 * per pattern. Every change is reported as the complete selection.
 */
public final class PatternPopup extends Popup {
    /** A zigzag over a base line: two tops and the level between them. */
    public static final String ICON = "M3 17 L7.5 7 L12 13 L16.5 7 L21 17 M3 20 H21";

    private final SearchField search = new SearchField("Muster suchen …");
    private final VBox list = new VBox(1);
    private final Set<PatternKind> selected = EnumSet.noneOf(PatternKind.class);
    private final Map<PatternCategory, CheckBox> groupBoxes = new EnumMap<>(PatternCategory.class);
    private final ComboBox<PatternLayer.Filter> filter = new ComboBox<>();
    private Consumer<Set<PatternKind>> onChange = kinds -> { };
    private Consumer<PatternLayer.Filter> onFilter = value -> { };
    private boolean updating;

    public PatternPopup() {
        setAutoHide(true);
        setAutoFix(true);
        VBox content = new VBox(6);
        content.getStyleClass().addAll("search-popup", "pattern-popup");
        content.setPrefWidth(340);
        content.setPadding(new Insets(8));
        ScrollPane scroll = new ScrollPane(list);
        scroll.setFitToWidth(true);
        scroll.setPrefHeight(380);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("edge-to-edge");
        search.textProperty().addListener((observable, before, value) -> rebuild());
        search.textField().setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) hide();
        });
        filter.setId("pattern-filter");
        filter.getItems().setAll(PatternLayer.Filter.values());
        filter.setValue(PatternLayer.Filter.ALL);
        filter.setMaxWidth(Double.MAX_VALUE);
        filter.setConverter(new StringConverter<>() {
            @Override public String toString(PatternLayer.Filter value) {
                return value == null ? "" : value.label();
            }

            @Override public PatternLayer.Filter fromString(String text) {
                return null;
            }
        });
        filter.valueProperty().addListener((observable, before, value) -> {
            if (!updating && value != null) onFilter.accept(value);
        });
        // How to read the picture is needed once, so it waits behind the info sign.
        Label info = new Label("ⓘ");
        info.setId("pattern-info");
        info.getStyleClass().add("muted");
        Tooltip reading = new Tooltip("""
                Farbe: erwartete Richtung, grau ohne Richtung
                Gestrichelt: offen · durchgezogen: bestätigt · blass: gescheitert
                Pfeil: Kerze, die bestätigt hat
                Übereinstimmung: wie genau die Form dem Lehrbuchmuster entspricht, keine Trefferquote""");
        reading.setShowDelay(javafx.util.Duration.millis(150));
        Tooltip.install(info, reading);
        HBox.setHgrow(filter, Priority.ALWAYS);
        HBox top = new HBox(8, filter, info);
        top.setAlignment(Pos.CENTER_LEFT);
        content.getChildren().addAll(search, top, scroll);
        getContent().add(content);
    }

    public void setOnChange(Consumer<Set<PatternKind>> handler) {
        onChange = handler == null ? kinds -> { } : handler;
    }

    public void setOnFilter(Consumer<PatternLayer.Filter> handler) {
        onFilter = handler == null ? value -> { } : handler;
    }

    /** The filter shown; for tests. */
    public PatternLayer.Filter filter() {
        return filter.getValue();
    }

    /** Choose which formations are drawn, as picking from the list does. */
    public void chooseFilter(PatternLayer.Filter value) {
        filter.setValue(value);
    }

    /** Show the chart's current selection above the anchor. */
    public void show(Node anchor, Set<PatternKind> current) {
        show(anchor, current, filter.getValue());
    }

    public void show(Node anchor, Set<PatternKind> current, PatternLayer.Filter shown) {
        updating = true;
        try {
            filter.setValue(shown);
        } finally {
            updating = false;
        }
        selected.clear();
        selected.addAll(current);
        search.setText("");
        rebuild();
        Bounds bounds = anchor.localToScreen(anchor.getBoundsInLocal());
        double y = bounds.getMinY() - 472;
        show(anchor, bounds.getMinX() - 300, y < 0 ? bounds.getMaxY() + 4 : y);
        search.textField().requestFocus();
    }

    /** The current selection; for tests. */
    public Set<PatternKind> selection() {
        return EnumSet.copyOf(selected.isEmpty() ? EnumSet.noneOf(PatternKind.class) : selected);
    }

    /** Tick or clear one pattern as a click on its box does. */
    public void select(PatternKind kind, boolean on) {
        if (on ? selected.add(kind) : selected.remove(kind)) changed();
    }

    /** Tick or clear a whole group as a click on its box does. */
    public void selectAll(PatternCategory category, boolean on) {
        List<PatternKind> kinds = PatternKind.of(category);
        if (on ? selected.addAll(kinds) : selected.removeAll(kinds)) changed();
    }

    private void changed() {
        rebuild();
        onChange.accept(selection());
    }

    private void rebuild() {
        updating = true;
        try {
            list.getChildren().clear();
            groupBoxes.clear();
            List<PatternKind> hits = PatternKind.search(search.getText());
            for (PatternCategory category : PatternCategory.values()) {
                List<PatternKind> kinds = new ArrayList<>();
                for (PatternKind kind : hits) {
                    if (kind.category() == category) kinds.add(kind);
                }
                if (kinds.isEmpty()) continue;
                list.getChildren().add(groupRow(category));
                for (PatternKind kind : kinds) list.getChildren().add(row(kind));
            }
        } finally {
            updating = false;
        }
    }

    private Node groupRow(PatternCategory category) {
        List<PatternKind> all = PatternKind.of(category);
        int chosen = 0;
        for (PatternKind kind : all) {
            if (selected.contains(kind)) chosen++;
        }
        CheckBox box = new CheckBox(category.label());
        box.setId("pattern-group-" + category.name().toLowerCase(java.util.Locale.ROOT));
        box.getStyleClass().add("heading");
        box.setAllowIndeterminate(false);
        box.setSelected(chosen == all.size());
        box.setIndeterminate(chosen > 0 && chosen < all.size());
        box.setOnAction(event -> {
            if (!updating) selectAll(category, box.isSelected());
        });
        groupBoxes.put(category, box);
        Label count = new Label(chosen + "/" + all.size());
        count.getStyleClass().add("caption");
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        HBox row = new HBox(6, box, grow, count);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(6, 4, 2, 2));
        return row;
    }

    private Node row(PatternKind kind) {
        CheckBox box = new CheckBox(kind.label());
        box.setId("pattern-" + kind.id());
        box.setSelected(selected.contains(kind));
        box.setOnAction(event -> {
            if (!updating) select(kind, box.isSelected());
        });
        // What the reading means stays out of the list: it is a description of the shape, no forecast.
        box.setTooltip(new Tooltip(kind.englishName() + " · " + kind.direction().label()
                + "\nTechnische Musterbeschreibung, keine Prognose."));
        Label reading = new Label(kind.direction() == PatternDirection.BULLISH ? "▲" : kind.direction() == PatternDirection.BEARISH ? "▼" : "◆");
        if (kind.direction() == PatternDirection.NEUTRAL) reading.getStyleClass().add("muted");
        else reading.setStyle("-fx-text-fill: " + (kind.direction() == PatternDirection.BULLISH ? "#2aa772" : "#dc5550") + ";");
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        HBox row = new HBox(6, box, grow, reading);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(1, 4, 1, 18));
        return row;
    }
}
