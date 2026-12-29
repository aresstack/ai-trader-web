package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.pattern.PatternDirection;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import demo.ui.fx.ui.SearchField;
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
    private Consumer<Set<PatternKind>> onChange = kinds -> { };
    private Consumer<Boolean> onHidden = hidden -> { };
    private final ComboBox<PatternLayer.Filter> filter = new ComboBox<>();
    private Consumer<PatternLayer.Filter> onFilter = value -> { };
    /** How visible the lines of formations are at rest, 0 to 100 percent. */
    private final javafx.scene.control.Slider lines = new javafx.scene.control.Slider(0, 100, 0);
    private java.util.function.IntConsumer onLines = value -> { };
    /** Shows all patterns while selected; switching it off takes them out of the chart, the ticks stay. */
    private final demo.ui.fx.ui.ToggleIconButton shown = new demo.ui.fx.ui.ToggleIconButton(
            demo.ui.fx.toolwindow.Icons.EYE, "Alle Muster im Chart aus- oder einblenden; die Auswahl bleibt");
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
        shown.setId("pattern-shown");
        shown.setOnAction(event -> {
            list.setDisable(!shown.isSelected());
            onHidden.accept(!shown.isSelected());
        });
        HBox.setHgrow(search, Priority.ALWAYS);
        HBox top = new HBox(6, search, shown);
        top.setAlignment(Pos.CENTER_LEFT);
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
                Linien erscheinen, wenn die Maus im Zeitraum des Musters steht; Klick aufs Symbol hält sie fest
                Übereinstimmung: wie genau die Form dem Lehrbuchmuster entspricht, keine Trefferquote""");
        reading.setShowDelay(javafx.util.Duration.millis(150));
        Tooltip.install(info, reading);
        HBox.setHgrow(filter, Priority.ALWAYS);
        lines.setId("pattern-lines");
        lines.setPrefWidth(96);
        lines.setBlockIncrement(10);
        lines.setTooltip(new Tooltip("Sichtbarkeit der Musterlinien, solange die Maus nicht darauf zeigt\nGanz links: unsichtbar"));
        lines.valueProperty().addListener((observable, before, value) -> {
            if (!updating) onLines.accept((int) Math.round(value.doubleValue()));
        });
        HBox states = new HBox(8, filter, lines, tones(), info);
        states.setAlignment(Pos.CENTER_LEFT);
        content.getChildren().addAll(top, states, scroll);
        getContent().add(content);
    }

    /**
     * The button that gives each family of patterns its sound, as an indicator is given one: a family, then
     * "Kein Ton" or a sound, which is played once when chosen.
     */
    private static javafx.scene.control.MenuButton tones() {
        javafx.scene.control.MenuButton button = new javafx.scene.control.MenuButton("♪");
        button.setId("pattern-tones");
        button.setFocusTraversable(false);
        button.setTooltip(new Tooltip("Töne der Muster\nEine Formation klingt, wenn sie bestätigt wird; ein Kerzenmuster nur an einer bedeutenden Stelle"));
        Runnable rebuild = () -> {
            button.getItems().clear();
            demo.ui.fx.sound.PatternTones tones = demo.ui.fx.sound.PatternTones.get();
            for (com.aresstack.aitrader.analysis.sound.PatternMotif.Family family : com.aresstack.aitrader.analysis.sound.PatternMotif.Family.values()) {
                java.util.Optional<demo.ui.fx.sound.IndicatorSound> current = tones.sound(family);
                javafx.scene.control.Menu menu = new javafx.scene.control.Menu(family.label() + " · "
                        + current.map(demo.ui.fx.sound.IndicatorSound::label).orElse("kein Ton"));
                javafx.scene.control.MenuItem members = new javafx.scene.control.MenuItem(family.members());
                members.setDisable(true);
                javafx.scene.control.ToggleGroup group = new javafx.scene.control.ToggleGroup();
                javafx.scene.control.RadioMenuItem none = new javafx.scene.control.RadioMenuItem("Kein Ton");
                none.setToggleGroup(group);
                none.setSelected(current.isEmpty());
                none.setOnAction(event -> tones.sound(family, null));
                menu.getItems().addAll(members, new javafx.scene.control.SeparatorMenuItem(), none);
                for (demo.ui.fx.sound.IndicatorSound sound : demo.ui.fx.sound.IndicatorSound.values()) {
                    javafx.scene.control.RadioMenuItem item = new javafx.scene.control.RadioMenuItem(sound.label());
                    item.setToggleGroup(group);
                    item.setSelected(current.filter(sound::equals).isPresent());
                    item.setOnAction(event -> {
                        tones.sound(family, sound);
                        demo.ui.fx.sound.PatternTones.preview(family, sound);
                    });
                    menu.getItems().add(item);
                }
                button.getItems().add(menu);
            }
        };
        rebuild.run();
        button.setOnShowing(event -> rebuild.run());
        return button;
    }

    public void setOnChange(Consumer<Set<PatternKind>> handler) {
        onChange = handler == null ? kinds -> { } : handler;
    }

    /** Called with true when the user takes all patterns out of the chart, false when they come back. */
    public void setOnPatternsHidden(Consumer<Boolean> handler) {
        onHidden = handler == null ? hidden -> { } : handler;
    }

    public void setOnFilter(Consumer<PatternLayer.Filter> handler) {
        onFilter = handler == null ? value -> { } : handler;
    }

    public void setOnLines(java.util.function.IntConsumer handler) {
        onLines = handler == null ? value -> { } : handler;
    }

    /** Show the chart's line visibility without reporting it as a choice. */
    public void showLines(int percent) {
        boolean before = updating;
        updating = true;
        try {
            lines.setValue(percent);
        } finally {
            updating = before;
        }
    }

    /** Set the line visibility as dragging the slider does. */
    public void chooseLines(int percent) {
        lines.setValue(percent);
    }

    /** The filter by state the list shows. */
    public PatternLayer.Filter filter() {
        return filter.getValue();
    }

    /** Show the chart's filter without reporting it as a choice. */
    public void showFilter(PatternLayer.Filter value) {
        boolean before = updating;
        updating = true;
        try {
            filter.setValue(value);
        } finally {
            updating = before;
        }
    }

    /** Choose which formations are drawn, as picking from the list does. */
    public void chooseFilter(PatternLayer.Filter value) {
        filter.setValue(value);
    }

    /** Show the chart's current selection under the anchor. */
    public void show(Node anchor, Set<PatternKind> current) {
        show(anchor, current, false);
    }

    /** Show the chart's current selection under the anchor; hidden patterns keep their ticks but are greyed. */
    public void show(Node anchor, Set<PatternKind> current, boolean hidden) {
        selected.clear();
        selected.addAll(current);
        shown.setSelected(!hidden);
        list.setDisable(hidden);
        search.setText("");
        rebuild();
        demo.ui.fx.ui.Ui.showUnder(this, anchor, 340, 472);
        search.textField().requestFocus();
    }

    /** Take all patterns out of the chart or bring them back, as a click on the eye does. */
    public void setHidden(boolean hidden) {
        if (shown.isSelected() == !hidden) return;
        shown.setSelected(!hidden);
        list.setDisable(hidden);
        onHidden.accept(hidden);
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
        String colour = kind.direction() == PatternDirection.BULLISH ? "#2aa772" : kind.direction() == PatternDirection.BEARISH ? "#dc5550" : "#8a909a";
        Node reading;
        double[][] glyph = PatternLayer.glyph(kind, "", kind.direction());
        java.util.Optional<PatternIcons.Icon> icon = PatternIcons.of(kind);
        if (icon.isPresent()) {
            reading = icon.get().node(16, javafx.scene.paint.Color.web(colour));
        } else if (glyph.length > 0) {
            // The same symbol the chart draws, so it is learnt here.
            javafx.scene.layout.Pane symbol = new javafx.scene.layout.Pane();
            symbol.setMinSize(PatternLayer.GLYPH_WIDTH, PatternLayer.GLYPH_HEIGHT);
            symbol.setPrefSize(PatternLayer.GLYPH_WIDTH, PatternLayer.GLYPH_HEIGHT);
            symbol.setMaxSize(PatternLayer.GLYPH_WIDTH, PatternLayer.GLYPH_HEIGHT);
            for (double[] stroke : glyph) {
                javafx.scene.shape.Polyline line = new javafx.scene.shape.Polyline();
                for (int i = 0; i < stroke.length; i += 2) {
                    line.getPoints().addAll(stroke[i] * PatternLayer.GLYPH_WIDTH, (1 - stroke[i + 1]) * PatternLayer.GLYPH_HEIGHT);
                }
                line.setStroke(javafx.scene.paint.Color.web(colour));
                line.setStrokeWidth(1.3);
                symbol.getChildren().add(line);
            }
            reading = symbol;
        } else {
            Label mark = new Label(kind.direction() == PatternDirection.BULLISH ? "▲" : kind.direction() == PatternDirection.BEARISH ? "▼" : "◆");
            mark.setStyle("-fx-text-fill: " + colour + ";");
            reading = mark;
        }
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        HBox row = new HBox(6, box, grow, reading);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(1, 4, 1, 18));
        return row;
    }
}
