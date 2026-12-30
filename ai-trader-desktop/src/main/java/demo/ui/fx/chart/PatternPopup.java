package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.pattern.PatternDirection;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AggregationPeriod;
import demo.ui.fx.research.evidence.PatternPreferences;
import demo.ui.fx.research.evidence.PatternRecords;
import demo.ui.fx.research.evidence.StrictnessChoice;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.SearchField;
import javafx.css.PseudoClass;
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
import javafx.stage.WindowEvent;
import javafx.util.StringConverter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Which patterns a chart recognises: a search field over the catalogue and three groups (chart
 * formations, candlestick patterns, trend), each with one box for the whole group and one box
 * per pattern. Every change is reported as the complete selection. How strictly patterns are
 * recognised holds for the whole application and is changed here as well as in the settings.
 *
 * <p>Behind every pattern stands how often it was right, where that was measured; a click on the
 * figure shows all of them, a click on their caption puts the best ones first in every group.
 */
public final class PatternPopup extends Popup {
    /** A zigzag over a base line: two tops and the level between them. */
    public static final String ICON = "M3 17 L7.5 7 L12 13 L16.5 7 L21 17 M3 20 H21";
    private static final PseudoClass MEASURABLE = PseudoClass.getPseudoClass("measurable");
    private static final PseudoClass RESERVED = PseudoClass.getPseudoClass("reserved");
    private static final double WIDTH = 392;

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
    /** Every single tolerance; only there when somebody can show them. */
    private final IconButton tolerances = new IconButton(Icons.GEAR, "Toleranzen je Muster einstellen");
    private Runnable onSettings;
    private boolean updating;
    private PatternRecords records;
    private Supplier<AggregationPeriod> candles;
    private Map<PatternKind, PatternRecords.Rate> rates = Map.of();
    private final Map<PatternKind, Label> figures = new EnumMap<>(PatternKind.class);
    private Subscription following;
    /** The card with all figures of one pattern, beside the list. */
    private Popup card;
    private PatternKind carded;

    public PatternPopup() {
        setAutoHide(true);
        setAutoFix(true);
        VBox content = new VBox(6);
        content.getStyleClass().addAll("search-popup", "pattern-popup");
        content.getStylesheets().add(demo.ui.fx.Theme.class.getResource("research-evidence.css").toExternalForm());
        content.setPrefWidth(WIDTH);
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
                Übereinstimmung: wie genau die Form dem Lehrbuchmuster entspricht
                Trefferquote: wie oft der Kurs nach zehn Handelstagen so stand, wie das Muster es erwarten lässt,
                in Klammern ohne Muster; gemessen an Tageskerzen""");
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
        HBox states = new HBox(8, filter, lines, info);
        states.setAlignment(Pos.CENTER_LEFT);
        StrictnessChoice strictness = StrictnessChoice.live();
        strictness.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(strictness, Priority.ALWAYS);
        tolerances.setId("pattern-tolerances");
        tolerances.setVisible(false);
        tolerances.setManaged(false);
        tolerances.setOnAction(event -> {
            hide();
            onSettings.run();
        });
        HBox rules = new HBox(8, new Label("Strenge"), strictness, tolerances);
        rules.setAlignment(Pos.CENTER_LEFT);
        content.getChildren().addAll(top, states, rules, scroll);
        getContent().add(content);
        addEventHandler(WindowEvent.WINDOW_HIDDEN, event -> follow(false));
    }

    /** Who knows how often the patterns were right, and what candles the chart has; without it the list has no figures. */
    public void setRecords(PatternRecords records, Supplier<AggregationPeriod> candles) {
        this.records = records;
        this.candles = candles;
    }

    /** What shows the settings of the recognition; null takes the button away. */
    public void setOnSettings(Runnable handler) {
        onSettings = handler;
        tolerances.setVisible(handler != null);
        tolerances.setManaged(handler != null);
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
        rates = rates();
        search.setText("");
        rebuild();
        follow(true);
        demo.ui.fx.ui.Ui.showUnder(this, anchor, WIDTH, 504);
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

    private Map<PatternKind, PatternRecords.Rate> rates() {
        return records == null ? Map.of() : records.rates(candles.get());
    }

    private void follow(boolean on) {
        if (following != null) following.close();
        following = on && records != null ? records.observe(this::measured) : null;
    }

    /** New figures go into the rows as they stand; they change places only while nobody is about to click. */
    private void measured() {
        Map<PatternKind, PatternRecords.Rate> now = rates();
        if (following == null || now.equals(rates)) return;
        boolean first = rates.isEmpty();
        rates = now;
        if (first || PatternPreferences.get().bestFirst() && !list.isHover()) rebuild();
        else figures.forEach((kind, figure) -> show(figure, rates.get(kind)));
    }

    private void rebuild() {
        updating = true;
        try {
            list.getChildren().clear();
            groupBoxes.clear();
            figures.clear();
            List<PatternKind> hits = PatternKind.search(search.getText());
            for (PatternCategory category : PatternCategory.values()) {
                List<PatternKind> kinds = new ArrayList<>();
                for (PatternKind kind : hits) {
                    if (kind.category() == category) kinds.add(kind);
                }
                if (kinds.isEmpty()) continue;
                if (PatternPreferences.get().bestFirst()) {
                    kinds.sort(Comparator.comparing(rates::get, Comparator.nullsLast(PatternRecords.Rate.BEST_FIRST)));
                }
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
        HBox row = new HBox(6, box, count, grow);
        row.setAlignment(Pos.CENTER_LEFT);
        // The caption ends where the figures below it end, its arrow stands above their icons.
        row.setPadding(new Insets(6, 13, 2, 2));
        if (all.stream().anyMatch(rates::containsKey)) row.getChildren().addAll(caption(), arrow());
        return row;
    }

    private Label caption() {
        boolean bestFirst = PatternPreferences.get().bestFirst();
        Label caption = new Label("Trefferquote (sonst)");
        caption.setId("pattern-order");
        caption.getStyleClass().addAll("caption", "pattern-order");
        caption.setMinWidth(Region.USE_PREF_SIZE);
        caption.setTooltip(new Tooltip("In Klammern vergleichbare Aktien ohne das Muster; fett: ein messbarer Unterschied\n"
                + (bestFirst ? "Klick stellt die übliche Reihenfolge wieder her" : "Klick stellt die besten Muster nach oben")));
        caption.setOnMouseClicked(event -> {
            PatternPreferences.get().bestFirst(!bestFirst);
            rebuild();
        });
        return caption;
    }

    private static Node arrow() {
        Region arrow = new Region();
        arrow.getStyleClass().add("pattern-order-arrow");
        arrow.setVisible(PatternPreferences.get().bestFirst());
        return arrow;
    }

    private Label figure(PatternKind kind) {
        Label figure = new Label();
        figure.setId("pattern-rate-" + kind.id());
        figure.getStyleClass().add("pattern-rate");
        figure.setMinWidth(Region.USE_PREF_SIZE);
        figure.setOnMouseClicked(event -> open(kind));
        show(figure, rates.get(kind));
        figures.put(kind, figure);
        return figure;
    }

    /** One card at a time: the next pattern takes its place, a second click on the same figure closes it. */
    private void open(PatternKind kind) {
        boolean again = card != null && card.isShowing() && kind == carded;
        if (card != null) card.hide();
        carded = kind;
        card = again || !rates.containsKey(kind) ? null : records.open(kind, getContent().getFirst()).orElse(null);
    }

    private static void show(Label figure, PatternRecords.Rate rate) {
        figure.setText(rate == null ? "" : rate.text());
        figure.pseudoClassStateChanged(MEASURABLE, rate != null && rate.measurable());
        figure.pseudoClassStateChanged(RESERVED, rate != null && !rate.fits());
        Tooltip more = rate == null ? null : new Tooltip(rate.more() + "\nKlick zeigt alle Zahlen");
        if (more != null) {
            more.setWrapText(true);
            more.setMaxWidth(420);
        }
        figure.setTooltip(more);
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
        HBox row = new HBox(6, box, grow, figure(kind), reading);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(1, 4, 1, 18));
        return row;
    }
}
