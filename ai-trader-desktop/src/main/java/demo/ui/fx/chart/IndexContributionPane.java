package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.contribution.ContributionMatrix;
import com.aresstack.aitrader.analysis.contribution.ContributionMatrix.Cell;
import com.aresstack.aitrader.analysis.contribution.ContributionMatrix.Line;
import com.aresstack.aitrader.analysis.contribution.ContributionMatrix.Order;
import com.aresstack.aitrader.analysis.contribution.ContributionMatrix.Unit;
import com.aresstack.aitrader.analysis.contribution.IndexContributions;
import com.aresstack.aitrader.analysis.contribution.IndexWeights;
import com.aresstack.aitrader.analysis.contribution.MemberSeries;
import com.aresstack.aitrader.application.export.CsvTable;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * The members of an index under its chart, on the chart's own time axis: one row per member, one
 * cell per candle, coloured by what the member added to or took from the index in that interval.
 * A marked span sums the cells up and orders the members by their part in the move.
 *
 * <p>The pane draws what it is given and reports gestures; loading and the chart stay with the
 * chart view. Rows are reordered when the span or the visible window changes, never by hovering.
 */
public final class IndexContributionPane extends BorderPane {
    /** Room for the row names; the chart shifts its plot by the same amount. */
    public static final double NAME_WIDTH = 150;
    /** Room for the sums of the span; equals the chart's price axis. */
    private static final double VALUE_WIDTH = 76;
    private static final double HEADER = 18;
    private static final double LEGEND = 22;
    private static final double ROW = 18;
    private static final double COMPARE = 78;
    private static final int TOP_ROWS = 8;
    private static final int MAX_COMPARE = 3;
    private static final Font LABEL = Font.font("System", 11);
    private static final Font BOLD = Font.font("System", FontWeight.BOLD, 11);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM. HH:mm");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final Color[] COMPARE_COLOURS = {Color.web("#f5b700"), Color.web("#9b6bff"), Color.web("#4a90e2")};

    private enum Kind { INDEX, GROUP, MEMBER, OTHERS, DIFFERENCE }

    /** @param members the lines a group row sums up; empty for every other kind */
    private record DisplayRow(Kind kind, Line line, String label, List<Line> members) {
        DisplayRow(Kind kind, Line line, String label) {
            this(kind, line, label, List.of());
        }
    }

    private static final String OPTIONS_VERSION = "v2";
    private static final String ORDER_WEIGHT = "Größtes Gewicht";
    private static final String ORDER_NET = "Größter Einfluss";
    private static final String ORDER_GROUP = "Branche";
    /** Columns the "just now" line looks back over. */
    private static final int RECENT = 5;
    /** Columns the industry arrows look back over inside a day. */
    private static final int INDUSTRY_COLUMNS = 15;

    /** The matrix itself. Repainted when data, window, span or options change. */
    private final Canvas canvas = new Canvas();
    /** What follows the mouse: the shared crosshair, the cell frame and its details. Lies on top, so moving the mouse never repaints the matrix. */
    private final Canvas overlay = new Canvas();
    private final FramePaint painter = new FramePaint(this::paint);
    private final Pane holder = new Pane(canvas, overlay, painter);
    private boolean sceneDirty = true;
    private boolean hoverDirty = true;
    private long scenePasses;
    private long hoverPasses;
    private final Label summary = new Label();
    private final Label coverage = new Label();
    private final demo.ui.fx.ui.ChoiceMenu<Unit> units = new demo.ui.fx.ui.ChoiceMenu<Unit>("Was die Farben zeigen")
            .add(Unit.POINTS, "Indexpunkte").add(Unit.PERCENT, "Aktie %");
    private final demo.ui.fx.ui.ChoiceMenu<Boolean> modes = new demo.ui.fx.ui.ChoiceMenu<Boolean>(
            "Seit Beginn: jede Spalte zeigt, was seit Beginn der Auswahl aufgelaufen ist.\nJe Intervall: jede Spalte zeigt nur ihre eigene Änderung.")
            .add(Boolean.TRUE, "seit Beginn").add(Boolean.FALSE, "je Intervall");
    private final demo.ui.fx.ui.ChoiceMenu<Order> orders = new demo.ui.fx.ui.ChoiceMenu<Order>("Reihenfolge der Titel")
            .add(Order.WEIGHT, ORDER_WEIGHT).add(Order.NET, ORDER_NET).add(Order.GROUP, ORDER_GROUP).add(Order.NAME, "Name");
    private final demo.ui.fx.ui.ChoiceMenu<Boolean> extent = new demo.ui.fx.ui.ChoiceMenu<Boolean>("Wie viele Titel gezeigt werden")
            .add(Boolean.FALSE, "Wichtigste " + TOP_ROWS).add(Boolean.TRUE, "Alle Titel");
    private final ToggleButton compare = pill("Verlauf", "Kursverlauf ausgewählter Titel in Prozent seit Beginn der Auswahl");
    private final demo.ui.fx.ui.IconButton menuButton = new demo.ui.fx.ui.IconButton(demo.ui.fx.toolwindow.Icons.GEAR,
            "Farben, Tabelle und Export");
    private final ZoneId zone = ZoneId.systemDefault();

    private CandleChart.TimeView view = new CandleChart.TimeView(0, 0, NAME_WIDTH, 0, -1);
    private IndexContributions.Result result;
    private String indexName = "Index";
    private String message = "";
    private boolean daily;
    private boolean dark = true;
    private boolean colourBlind;
    private int selectionFrom = -1;
    private int selectionTo = -1;
    private int anchor = -1;
    private int hoverColumn = -1;
    private int hoverRow = -1;
    private int linkedColumn = -1;
    private double mouseX = -1;
    private double mouseY = -1;
    private int scroll;
    private String weightsNote = "";
    /** One box per industry in the right corner: colour, arrow, and a click shows only that industry. */
    private final HBox industries = new HBox(3);
    /** Shown only while data is missing; says what, and opens the figures and notes. */
    private final javafx.scene.control.Button warning = new javafx.scene.control.Button();
    private javafx.stage.Popup notes;
    private List<com.aresstack.aitrader.analysis.contribution.IndustryPulse> pulses = List.of();
    private String groupFilter;
    private final Map<String, String> industryColours = new java.util.LinkedHashMap<>();
    private Consumer<String> onIndustryColours = stored -> { };
    private final Set<String> pinned = new LinkedHashSet<>();
    private final Set<String> compared = new LinkedHashSet<>();
    private List<DisplayRow> rows = List.of();
    private ContributionMatrix.Summary current;
    private ContributionMatrix.Shown shown;
    private double scale = 1;
    private double indexScale = 1;
    private String orderKey = "";

    private BiConsumer<Integer, Integer> onSelection = (from, to) -> { };
    private IntConsumer onHover = column -> { };
    private BiConsumer<Boolean, Double> onZoom = (in, x) -> { };
    private IntConsumer onPan = offset -> { };
    private java.util.function.DoubleConsumer onWheelPan = delta -> { };
    private Consumer<MemberSeries> onOpenMember = member -> { };
    private Runnable onOptionsChanged = () -> { };

    private Color background;
    private Color text;
    private Color muted;
    private Color neutral;
    private Color positive;
    private Color negative;
    private Color grid;
    private Color mark;

    public IndexContributionPane() {
        getStyleClass().add("index-contributions");
        setId("index-contributions");
        units.setId("contribution-unit");
        modes.setId("contribution-mode");
        orders.setId("contribution-order");
        extent.setId("contribution-rows");
        compare.setId("contribution-compare");
        units.setOnChosen(value -> optionsChanged());
        modes.setOnChosen(value -> optionsChanged());
        orders.setOnChosen(value -> optionsChanged());
        extent.setOnChosen(value -> optionsChanged());
        compare.selectedProperty().addListener((observable, before, now) -> optionsChanged());
        demo.ui.fx.present.AdvisorMay.open(menuButton, () -> menu().getItems())
                .setOnAction(event -> menu().show(menuButton, javafx.geometry.Side.BOTTOM, 0, 0));
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        Label title = new Label("Indexbeiträge");
        title.getStyleClass().add("heading");
        industries.setId("contribution-industries");
        industries.setAlignment(Pos.CENTER_RIGHT);
        javafx.scene.shape.SVGPath sign = new javafx.scene.shape.SVGPath();
        sign.setContent("M7 1.5 L13 12.5 H1 Z M7 5.5 V8.8 M7 10.4 V10.6");
        sign.setFill(null);
        sign.setStroke(Color.web("#e0a84a"));
        sign.setStrokeWidth(1.4);
        sign.setStrokeLineJoin(javafx.scene.shape.StrokeLineJoin.ROUND);
        warning.setGraphic(sign);
        warning.setId("contribution-warning");
        warning.getStyleClass().add("icon-button");
        warning.setFocusTraversable(false);
        warning.setVisible(false);
        warning.setManaged(false);
        warning.setOnAction(event -> showNotes(warning));
        HBox bar = new HBox(8, title, units, modes, orders, extent, compare, grow, warning, industries, menuButton);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(3, 8, 3, 8));
        for (javafx.scene.Node child : bar.getChildren()) {
            if (child instanceof Region region && child != grow) region.setMinWidth(Region.USE_PREF_SIZE);
        }
        demo.ui.fx.ui.Ui.clipToBounds(bar);
        summary.setId("contribution-summary");
        summary.setWrapText(true);
        summary.setMinHeight(Region.USE_PREF_SIZE);
        coverage.setId("contribution-coverage");
        coverage.getStyleClass().add("caption");
        coverage.setWrapText(true);
        coverage.setMinHeight(Region.USE_PREF_SIZE);
        // The figures and notes are there on request (gear menu or the warning sign), never in the way of the matrix.
        setTop(bar);
        setCenter(holder);
        holder.setMinSize(0, 0);
        holder.widthProperty().addListener(observable -> resizeCanvas());
        holder.heightProperty().addListener(observable -> resizeCanvas());
        setMinHeight(0);
        setMinWidth(0);
        setFocusTraversable(true);
        overlay.setMouseTransparent(true);
        canvas.setOnMouseMoved(this::moved);
        canvas.setOnMouseExited(event -> {
            mouseX = mouseY = -1;
            hover(-1, -1);
        });
        canvas.setOnMousePressed(this::pressed);
        canvas.setOnMouseDragged(this::dragged);
        canvas.setOnMouseClicked(this::clicked);
        canvas.setOnScroll(this::scrolled);
        canvas.setOnContextMenuRequested(event -> {
            DisplayRow row = rowAt(event.getY());
            if (row == null || row.kind() != Kind.MEMBER) return;
            rowMenu(row.line().row().member()).show(canvas, event.getScreenX(), event.getScreenY());
            event.consume();
        });
        setOnKeyPressed(this::key);
        setDark(true);
    }

    private static ToggleButton pill(String label, String tooltip) {
        ToggleButton button = new ToggleButton(label);
        button.getStyleClass().add("pill");
        button.setFocusTraversable(false);
        button.setTooltip(new Tooltip(tooltip));
        return button;
    }

    // ── Input from the chart view ──────────────────────────────

    public void setDark(boolean value) {
        dark = value;
        background = dark ? Color.web("#252930") : Color.WHITE;
        text = dark ? Color.web("#e3e7ed") : Color.web("#1f2328");
        muted = dark ? Color.web("#989faa") : Color.web("#6c707e");
        neutral = dark ? Color.web("#2f343c") : Color.web("#eef0f3");
        grid = dark ? Color.web("#3a404a") : Color.web("#d5d9df");
        mark = dark ? Color.web("#e0a84a") : Color.web("#b7791f");
        palette();
        draw();
    }

    private void palette() {
        if (colourBlind) {
            positive = dark ? Color.web("#4f9dff") : Color.web("#1f6fd6");
            negative = dark ? Color.web("#ff9d2e") : Color.web("#d97706");
        } else {
            positive = dark ? Color.web("#1fc7b0") : Color.web("#0f9f8c");
            negative = dark ? Color.web("#ff6b5e") : Color.web("#e0503f");
        }
    }

    /** The chart's time axis after each of its rendering passes. */
    public void setTimeView(CandleChart.TimeView value) {
        boolean window = value.first() != view.first() || value.count() != view.count();
        boolean geometry = value.left() != view.left() || value.step() != view.step() || value.edge() != view.edge();
        int linked = value.hovered();
        view = value;
        if (window && selectionFrom < 0) rebuild();
        else if (window || geometry) {
            linkedColumn = linked;
            // The colour scales belong to the visible window, also while a span keeps the rows in place.
            if (window && result != null) scales(result.matrix());
            draw();
        } else if (linked != linkedColumn) {
            // Only the chart's crosshair moved: the matrix stays as it is.
            linkedColumn = linked;
            drawHover();
        }
        linkedColumn = linked;
    }

    public void setIndexName(String name, boolean dailyCandles) {
        indexName = name == null || name.isBlank() ? "Index" : name;
        daily = dailyCandles;
    }

    /** Why there are no weights, in plain words; shown behind the coverage. Set before the result. */
    public void setWeightsNote(String note) {
        weightsNote = note == null ? "" : note;
    }

    /** Show a calculated matrix; the span and the pinned rows stay. */
    public void setResult(IndexContributions.Result value) {
        result = value;
        message = "";
        // Lines chosen for another index would block the three places for good.
        compared.removeIf(id -> value.matrix().rows().stream().noneMatch(row -> row.member().id().equals(id)));
        // What the data cannot answer is greyed out; the wish is kept and comes back with the data.
        boolean hasPoints = value.matrix().hasPoints();
        boolean hasGroups = value.matrix().rows().stream().anyMatch(row -> !row.member().group().isBlank());
        units.setAvailable(Unit.POINTS, hasPoints, "Indexpunkte", "keine Gewichte");
        orders.setAvailable(Order.WEIGHT, hasPoints, ORDER_WEIGHT, "keine Gewichte");
        orders.setAvailable(Order.NET, true, unit() == Unit.POINTS ? ORDER_NET : "Größte Kursänderung", null);
        orders.setAvailable(Order.GROUP, hasGroups, ORDER_GROUP, "keine Branchendaten");
        orderKey = "";
        rebuild();
    }

    /** Nothing to show, with the reason in plain words (loading, no members, failure). */
    public void setMessage(String value) {
        result = null;
        message = value == null ? "" : value;
        rows = List.of();
        current = null;
        summary.setText("");
        coverage.setText("");
        draw();
    }

    public IndexContributions.Result result() {
        return result;
    }

    /** Mark a span of candles (absolute indices, both included); -1 removes it. */
    public void setSelection(int from, int to) {
        int newFrom = from < 0 || to < 0 ? -1 : Math.min(from, to);
        int newTo = from < 0 || to < 0 ? -1 : Math.max(from, to);
        if (newFrom == selectionFrom && newTo == selectionTo) return;
        selectionFrom = newFrom;
        selectionTo = newTo;
        rebuild();
    }

    public int selectionFrom() {
        return selectionFrom;
    }

    public int selectionTo() {
        return selectionTo;
    }

    public void setOnSelection(BiConsumer<Integer, Integer> handler) {
        onSelection = handler;
    }

    public void setOnHover(IntConsumer handler) {
        onHover = handler;
    }

    public void setOnZoom(BiConsumer<Boolean, Double> handler) {
        onZoom = handler;
    }

    public void setOnPan(IntConsumer handler) {
        onPan = handler;
    }

    /** Shift and the wheel over the matrix: the wheel movement, for the chart to move its window. */
    public void setOnWheelPan(java.util.function.DoubleConsumer handler) {
        onWheelPan = handler;
    }

    public void setOnOpenMember(Consumer<MemberSeries> handler) {
        onOpenMember = handler;
    }

    /** The user's own industry colours as stored text, and where a change of them goes. */
    public void setIndustryColours(String stored, Consumer<String> onChanged) {
        industryColours.clear();
        industryColours.putAll(IndustryGroups.parse(stored));
        onIndustryColours = onChanged;
        draw();
    }

    public void setOnOptionsChanged(Runnable handler) {
        onOptionsChanged = handler;
    }

    // ── Options ────────────────────────────────────────────────

    /** The options as one line of text, to remember them with the window. */
    public String options() {
        return (units.wanted() == Unit.PERCENT ? "percent" : "points") + "," + (modes.wanted() ? "cumulative" : "interval") + ","
                + orders.wanted().name() + "," + (extent.wanted() ? "all" : "top") + "," + (compare.isSelected() ? "compare" : "matrix")
                + "," + (colourBlind ? "cvd" : "std") + "," + OPTIONS_VERSION;
    }

    /** Options of an earlier layout are not taken over: its choices were partly forced by missing data. */
    public void applyOptions(String value) {
        if (value == null || value.isBlank()) return;
        String[] parts = value.split(",");
        if (parts.length < 7 || !parts[6].equals(OPTIONS_VERSION)) return;
        units.setWanted(parts[0].equals("percent") ? Unit.PERCENT : Unit.POINTS);
        modes.setWanted(parts[1].equals("cumulative"));
        try {
            orders.setWanted(Order.valueOf(parts[2]));
        } catch (IllegalArgumentException unknown) {
            orders.setWanted(Order.WEIGHT);
        }
        extent.setWanted(parts[3].equals("all"));
        compare.setSelected(parts[4].equals("compare"));
        colourBlind = parts[5].equals("cvd");
        palette();
        orderKey = "";
        rebuild();
    }

    public Unit unit() {
        return result == null || !result.matrix().hasPoints() ? Unit.PERCENT : units.value();
    }

    private void optionsChanged() {
        orderKey = "";
        if (result != null) orders.setAvailable(Order.NET, true, unit() == Unit.POINTS ? ORDER_NET : "Größte Kursänderung", null);
        rebuild();
        onOptionsChanged.run();
    }

    private ContextMenu menu() {
        ContextMenu menu = new ContextMenu();
        CheckMenuItem palette = new CheckMenuItem("Farben für Rot-Grün-Schwäche (Blau/Orange)");
        palette.setSelected(colourBlind);
        palette.setOnAction(event -> {
            colourBlind = palette.isSelected();
            palette();
            draw();
            onOptionsChanged.run();
        });
        MenuItem figures = new MenuItem("Zahlen und Hinweise");
        figures.setDisable(current == null);
        figures.setOnAction(event -> showNotes(menuButton));
        MenuItem colours = new MenuItem("Branchenfarben …");
        colours.setDisable(pulses.isEmpty());
        colours.setOnAction(event -> chooseIndustryColours());
        MenuItem table = new MenuItem("Werte als Tabelle …");
        table.setDisable(current == null);
        table.setOnAction(event -> showTable());
        MenuItem export = new MenuItem("Werte als CSV exportieren …");
        export.setDisable(current == null);
        export.setOnAction(event -> demo.ui.fx.export.CsvExportDialog.export(demo.ui.fx.export.ExportActions.window(this),
                indexName + " Indexbeiträge", this::table));
        MenuItem unpin = new MenuItem("Alle Fixierungen lösen");
        unpin.setDisable(pinned.isEmpty());
        unpin.setOnAction(event -> {
            pinned.clear();
            optionsChanged();
        });
        menu.getItems().addAll(figures, table, export, new javafx.scene.control.SeparatorMenuItem(), colours, palette, unpin);
        return menu;
    }

    private ContextMenu rowMenu(MemberSeries member) {
        ContextMenu menu = new ContextMenu();
        MenuItem open = new MenuItem("Einzelchart öffnen");
        open.setOnAction(event -> onOpenMember.accept(member));
        CheckMenuItem pin = new CheckMenuItem("Zeile fixieren");
        pin.setSelected(pinned.contains(member.id()));
        pin.setOnAction(event -> togglePin(member.id()));
        CheckMenuItem line = new CheckMenuItem("Im Verlauf zeigen");
        line.setSelected(compared.contains(member.id()));
        line.setDisable(!compared.contains(member.id()) && compared.size() >= MAX_COMPARE);
        line.setOnAction(event -> {
            if (!compared.remove(member.id())) compared.add(member.id());
            compare.setSelected(true);
            draw();
        });
        menu.getItems().addAll(open, pin, line);
        return menu;
    }

    private void togglePin(String id) {
        if (!pinned.remove(id)) pinned.add(id);
        orderKey = "";
        rebuild();
    }

    // ── Rows of the current span ───────────────────────────────

    private int spanFrom() {
        return selectionFrom >= 0 ? selectionFrom : view.first();
    }

    private int spanTo() {
        return selectionFrom >= 0 ? selectionTo : view.first() + view.count() - 1;
    }

    /** Sum up the span and order the rows; called when span, window, data or options change. */
    private void rebuild() {
        if (result == null) {
            draw();
            return;
        }
        ContributionMatrix matrix = result.matrix();
        int last = matrix.columns() - 1;
        int from = Math.max(1, Math.min(last, spanFrom()));
        int to = Math.max(from, Math.min(last, spanTo()));
        Unit unit = unit();
        Order order = orders.value();
        // By industry every member is shown: the first eight of that order would be an arbitrary cut.
        boolean everyRow = extent.value() || order == Order.GROUP;
        if (groupFilter != null && matrix.rows().stream().noneMatch(row -> groupFilter.equals(row.member().group()))) groupFilter = null;
        String key = groupFilter + ":" + from + ":" + to + ":" + unit + ":" + order + ":" + everyRow + ":" + pinned + ":" + matrix.hashCode();
        if (!key.equals(orderKey)) {
            orderKey = key;
            current = matrix.summarize(from, to, unit, order);
            shown = current.shown(everyRow ? -1 : TOP_ROWS, pinned);
            List<DisplayRow> built = new ArrayList<>();
            built.add(new DisplayRow(Kind.INDEX, null, indexName + " gesamt"));
            if (groupFilter != null) {
                // Only the chosen industry, every member of it.
                for (Line line : current.lines()) {
                    if (groupFilter.equals(line.row().member().group())) built.add(new DisplayRow(Kind.MEMBER, line, line.row().member().name()));
                }
            } else if (order == Order.GROUP) {
                // One row per industry with the sum of its members, then the members themselves.
                Map<String, List<Line>> groups = new java.util.LinkedHashMap<>();
                for (Line line : shown.visible()) {
                    String group = line.row().member().group().isBlank() ? "Ohne Branche" : line.row().member().group();
                    groups.computeIfAbsent(group, name -> new ArrayList<>()).add(line);
                }
                List<Map.Entry<String, List<Line>>> ordered = new ArrayList<>(groups.entrySet());
                // The industry that moved the index most comes first.
                ordered.sort(java.util.Comparator.comparingDouble((Map.Entry<String, List<Line>> entry) -> -Math.abs(sum(entry.getValue()))));
                for (Map.Entry<String, List<Line>> entry : ordered) {
                    built.add(new DisplayRow(Kind.GROUP, null, entry.getKey() + " " + direction(entry.getValue()), List.copyOf(entry.getValue())));
                    for (Line line : entry.getValue()) built.add(new DisplayRow(Kind.MEMBER, line, line.row().member().name()));
                }
            } else {
                for (Line line : shown.visible()) built.add(new DisplayRow(Kind.MEMBER, line, line.row().member().name()));
            }
            if (groupFilter == null && shown.otherCount() > 0) built.add(new DisplayRow(Kind.OTHERS, null, "Übrige (" + shown.otherCount() + ")"));
            if (groupFilter == null && matrix.hasPoints() && unit == Unit.POINTS) built.add(new DisplayRow(Kind.DIFFERENCE, null, "Differenz zum Index"));
            rows = built;
            scroll = Math.max(0, Math.min(scroll, maxScroll()));
            describe(matrix);
        }
        scales(matrix);
        draw();
    }

    /**
     * How many lines of a group rose and fell: one large share alone is not an industry moving.
     * Counted by price, so a member without a weight counts too.
     */
    private String direction(List<Line> lines) {
        int up = 0;
        int down = 0;
        for (Line line : lines) {
            double move = result.matrix().cumulative(line.row(), current.from(), current.to(), Unit.PERCENT);
            if (Double.isNaN(move)) continue;
            if (move > 0) up++;
            else if (move < 0) down++;
        }
        return up + "▲ " + down + "▼";
    }

    /** Net of a group: the sum of the known values of its lines; 0 when none is known. */
    private static double sum(List<Line> lines) {
        double total = 0;
        for (Line line : lines) if (!Double.isNaN(line.net())) total += line.net();
        return total;
    }

    /** One symmetric scale for all members over the visible window, and an own one for the index row. */
    private void scales(ContributionMatrix matrix) {
        Unit unit = unit();
        int first = Math.max(1, view.first());
        int last = Math.min(matrix.columns() - 1, view.first() + view.count() - 1);
        List<Double> values = new ArrayList<>();
        double indexMax = 0;
        for (int column = first; column <= last; column++) {
            for (ContributionMatrix.Row row : matrix.rows()) {
                double value = memberValue(matrix, row, column, unit);
                if (!Double.isNaN(value)) values.add(Math.abs(value));
            }
            double total = indexValue(matrix, column, unit);
            if (!Double.isNaN(total)) indexMax = Math.max(indexMax, Math.abs(total));
        }
        values.sort(null);
        // The 98th percentile keeps one outlier from washing out every other cell.
        scale = values.isEmpty() ? 1 : Math.max(1e-9, values.get(Math.min(values.size() - 1, (int) (values.size() * 0.98))));
        indexScale = Math.max(1e-9, indexMax);
    }

    private boolean cumulative() {
        return modes.value();
    }

    private double memberValue(ContributionMatrix matrix, ContributionMatrix.Row row, int column, Unit unit) {
        if (!cumulative()) return row.value(column, unit);
        if (column < Math.max(1, spanFrom())) return Double.NaN;
        return row.cell(column) == Cell.NOT_MEMBER ? Double.NaN : matrix.cumulative(row, spanFrom(), column, unit);
    }

    private double indexValue(ContributionMatrix matrix, int column, Unit unit) {
        if (!cumulative()) return unit == Unit.POINTS ? matrix.indexChange(column) : matrix.indexPercent(column);
        int from = Math.max(1, spanFrom());
        if (column < from) return Double.NaN;
        double change = matrix.cumulativeIndex(from, column);
        if (unit == Unit.POINTS || Double.isNaN(change)) return change;
        double start = matrix.index().closes()[column] - change;
        return start == 0 ? Double.NaN : change / start * 100;
    }

    private double value(ContributionMatrix matrix, DisplayRow row, int column, Unit unit) {
        return switch (row.kind()) {
            case INDEX -> indexValue(matrix, column, unit);
            case MEMBER -> memberValue(matrix, row.line().row(), column, unit);
            case GROUP -> {
                // Only contributions in points can be added up; percentages of different shares cannot.
                if (unit != Unit.POINTS) yield Double.NaN;
                double sum = 0;
                boolean any = false;
                for (Line line : row.members()) {
                    double part = memberValue(matrix, line.row(), column, unit);
                    if (Double.isNaN(part)) continue;
                    sum += part;
                    any = true;
                }
                yield any ? sum : Double.NaN;
            }
            case OTHERS -> {
                if (unit != Unit.POINTS) yield Double.NaN;
                double sum = 0;
                boolean any = false;
                Set<ContributionMatrix.Row> visible = new java.util.HashSet<>();
                for (Line line : shown.visible()) visible.add(line.row());
                for (ContributionMatrix.Row member : matrix.rows()) {
                    if (visible.contains(member)) continue;
                    double part = memberValue(matrix, member, column, unit);
                    if (Double.isNaN(part)) continue;
                    sum += part;
                    any = true;
                }
                yield any ? sum : Double.NaN;
            }
            case DIFFERENCE -> {
                if (!cumulative()) yield matrix.difference(column);
                int from = Math.max(1, spanFrom());
                if (column < from) yield Double.NaN;
                double sum = 0;
                boolean any = false;
                for (int i = from; i <= column; i++) {
                    if (Double.isNaN(matrix.difference(i))) continue;
                    sum += matrix.difference(i);
                    any = true;
                }
                yield any ? sum : Double.NaN;
            }
        };
    }

    /** The sum at the right edge of a row. */
    private double net(DisplayRow row) {
        return switch (row.kind()) {
            case INDEX -> current.unit() == Unit.POINTS ? current.indexChange() : indexPercent();
            case MEMBER -> row.line().net();
            case GROUP -> current.unit() == Unit.POINTS ? sum(row.members()) : Double.NaN;
            case OTHERS -> shown.others();
            case DIFFERENCE -> current.difference();
        };
    }

    private double indexPercent() {
        double start = result.matrix().index().closes()[current.to()] - current.indexChange();
        return Double.isNaN(current.indexChange()) || start == 0 ? Double.NaN : current.indexChange() / start * 100;
    }

    private void describe(ContributionMatrix matrix) {
        StringBuilder line = new StringBuilder();
        line.append(selectionFrom >= 0 ? "Auswahl " : "Sichtbarer Bereich ").append(span(matrix, current.from(), current.to()));
        line.append(" · ").append(indexName).append(' ').append(signed(current.indexChange(), Unit.POINTS));
        double relative = indexPercent();
        if (!Double.isNaN(relative)) line.append(" (").append(signed(relative, Unit.PERCENT)).append(')');
        if (matrix.hasPoints()) {
            line.append(" · positive Beiträge ").append(signed(current.positive(), Unit.POINTS));
            line.append(" · negative ").append(signed(current.negative(), Unit.POINTS));
            line.append(" · Differenz ").append(signed(current.difference(), Unit.POINTS));
        }
        line.append(" · ").append(current.rising()).append(" steigen, ").append(current.falling()).append(" fallen, ")
                .append(current.unchanged()).append(" unverändert, ").append(current.unknown()).append(" ohne Vergleichskurs");
        if (matrix.hasPoints()) {
            ContributionMatrix.Summary byNet = current.unit() == Unit.POINTS && orders.value() == Order.NET ? current
                    : matrix.summarize(current.from(), current.to(), Unit.POINTS, Order.NET);
            boolean falling = current.indexChange() < 0;
            List<String> drivers = new ArrayList<>();
            List<String> counter = new ArrayList<>();
            for (Line candidate : byNet.lines()) {
                if (!candidate.known() || candidate.net() == 0) continue;
                boolean with = current.indexChange() == 0 ? candidate.net() > 0 : (candidate.net() < 0) == falling;
                List<String> target = with ? drivers : counter;
                if (target.size() < 3) target.add(candidate.row().member().name() + " " + signed(candidate.net(), Unit.POINTS));
            }
            if (!drivers.isEmpty()) line.append("\n").append(current.indexChange() == 0 ? "Nach oben: " : "Größte Treiber: ").append(String.join(", ", drivers));
            if (!counter.isEmpty()) line.append(" · ").append(current.indexChange() == 0 ? "Nach unten: " : "Gegenkräfte: ").append(String.join(", ", counter));
        }
        showIndustries(matrix);
        String recent = recent(matrix);
        if (!recent.isEmpty()) line.append("\n").append(recent);
        summary.setText(line.toString());
        ContributionMatrix.Coverage data = matrix.coverage();
        StringBuilder cover = new StringBuilder("Abdeckung: " + data.priced() + " von " + data.members() + " Titeln mit Kurs");
        IndexWeights weights = matrix.weights();
        if (matrix.hasPoints()) {
            cover.append(", bekanntes Gewicht ").append(String.format(Locale.GERMANY, "%.1f %%", data.weightSum() * 100))
                    .append(" (").append(data.weighted()).append(" Titel)");
            cover.append(weights.quality() == IndexWeights.Quality.ESTIMATED ? " · Gewichte geschätzt: " : " · Gewichte: ").append(weights.source());
            if (weights.asOf() != null) cover.append(", Stand ").append(DAY.format(weights.asOf().atZone(zone)));
        } else {
            cover.append(" · keine belastbaren Gewichte, daher nur Aktienänderung in %");
            if (!weightsNote.isBlank()) cover.append(" (").append(weightsNote).append(")");
        }
        for (String note : result.notes()) {
            if (!note.startsWith("Gewichte geschätzt") && !note.startsWith("Keine belastbaren")) cover.append(" · ").append(note);
        }
        cover.append(" · Ein rechnerischer Beitrag erklärt keine wirtschaftliche Ursache.");
        coverage.setText(cover.toString());
        // What is missing, in one sign: no weights or members without a price series.
        List<String> missing = new ArrayList<>();
        if (!matrix.hasPoints()) missing.add("Keine Gewichte, daher keine Indexpunkte" + (weightsNote.isBlank() ? "" : ": " + weightsNote));
        else if (!weightsNote.isBlank()) missing.add(weightsNote);
        if (data.priced() < data.members()) missing.add((data.members() - data.priced()) + " von " + data.members() + " Titeln ohne Kurs im Zeitraum");
        warning.setVisible(!missing.isEmpty());
        warning.setManaged(!missing.isEmpty());
        warning.setTooltip(missing.isEmpty() ? null : new Tooltip(String.join("\n", missing) + "\nKlick: Zahlen und Hinweise"));
    }

    /** The figures of the span and the notes on the data, opened on request below a button and closed by a click elsewhere. */
    private void showNotes(javafx.scene.Node below) {
        if (notes != null) notes.hide();
        Label body = new Label(notesText());
        body.setWrapText(true);
        body.setMaxWidth(560);
        body.setStyle("-fx-background-color: " + rgba(background, 0.98) + "; -fx-text-fill: " + rgba(text, 1) + "; -fx-padding: 10 12;"
                + " -fx-border-color: " + rgba(grid, 1) + "; -fx-border-radius: 6; -fx-background-radius: 6; -fx-font-size: 11px;");
        notes = new javafx.stage.Popup();
        notes.setAutoHide(true);
        notes.getContent().add(body);
        javafx.geometry.Bounds at = below.localToScreen(below.getBoundsInLocal());
        if (at == null || getScene() == null) return;
        notes.show(getScene().getWindow(), Math.max(0, at.getMaxX() - 560), at.getMaxY() + 4);
    }

    /** Everything that used to stand above the matrix. */
    public String notesText() {
        if (current == null || result == null) return message;
        Unit unit = unit();
        return summary.getText() + "\n\n" + coverage.getText() + "\n\nGesamtzeile: eigene Farbskala ±"
                + (unit == Unit.POINTS ? String.format(Locale.GERMANY, "%.1f Pkt", indexScale) : String.format(Locale.GERMANY, "%.2f %%", indexScale))
                + ". Gestrichelte Linie: Spalte nach einer Handelspause, sie enthält die Eröffnungslücke. Schraffiert: kein Kurs bekannt.";
    }

    // ── Industries ─────────────────────────────────────────────

    /**
     * One box per industry: its colour, an arrow for the direction over the marked span or,
     * without one, over the last candles, and its numbers on hover. A click shows only that
     * industry below; a second click shows everything again.
     */
    private void showIndustries(ContributionMatrix matrix) {
        int last = selectionFrom >= 0 ? current.to() : matrix.columns() - 1;
        int first = selectionFrom >= 0 ? current.from() : Math.max(1, last - (daily ? 0 : INDUSTRY_COLUMNS - 1));
        double threshold = daily ? 0.5 : 0.15;
        pulses = last < 1 ? List.of() : com.aresstack.aitrader.analysis.contribution.IndustryPulse.of(matrix, first, last, threshold);
        String window = selectionFrom >= 0 ? "Auswahl" : daily ? "letzter Tag" : "letzte " + (last - first + 1) + " Kerzen";
        List<javafx.scene.Node> boxes = new ArrayList<>();
        for (com.aresstack.aitrader.analysis.contribution.IndustryPulse pulse : pulses) {
            ToggleButton box = new ToggleButton();
            box.setFocusTraversable(false);
            box.getStyleClass().add("industry-box");
            box.setSelected(pulse.group().equals(groupFilter));
            Color colour = industryColour(pulse.group());
            Color arrow = switch (pulse.direction()) {
                case UP -> positive;
                case DOWN -> negative;
                case FLAT -> muted;
            };
            box.setStyle(boxStyle(colour, arrow, box.isSelected(), pulse.breaksAway(), pulse.divided()));
            // Drawn, not written: an arrow character is missing in some fonts.
            javafx.scene.shape.SVGPath sign = new javafx.scene.shape.SVGPath();
            sign.setContent(switch (pulse.direction()) {
                case UP -> "M2 10 L10 2 M4.5 2 H10 V7.5";
                case DOWN -> "M2 2 L10 10 M4.5 10 H10 V4.5";
                case FLAT -> "M1 6 H11 M7.5 2.5 L11 6 L7.5 9.5";
            });
            sign.setFill(null);
            sign.setStroke(box.isSelected() ? Color.WHITE : arrow);
            sign.setStrokeWidth(1.8);
            sign.setStrokeLineCap(javafx.scene.shape.StrokeLineCap.ROUND);
            box.setGraphic(sign);
            box.setContentDisplay(javafx.scene.control.ContentDisplay.GRAPHIC_ONLY);
            StringBuilder tip = new StringBuilder(pulse.group()).append(" · ").append(window).append("\n");
            tip.append(signed(pulse.move(), Unit.PERCENT));
            if (!Double.isNaN(pulse.strength())) tip.append(" = ").append(String.format(Locale.GERMANY, "%.1f", Math.abs(pulse.strength())))
                    .append("-fache übliche Schwankung");
            if (!Double.isNaN(pulse.points())) tip.append(", Einfluss ").append(signed(pulse.points(), Unit.POINTS));
            if (!Double.isNaN(pulse.relative())) tip.append("\nGegenüber dem übrigen Index ").append(signed(pulse.relative(), Unit.PERCENT))
                    .append(pulse.breaksAway() ? ": schert aus" : pulse.direction() == com.aresstack.aitrader.analysis.contribution.IndustryPulse.Direction.FLAT
                            ? "" : ": läuft mit dem Markt");
            if (pulse.single()) tip.append("\n1 Titel im Index");
            else {
                tip.append("\n").append(pulse.rising()).append(" von ").append(pulse.members()).append(" steigen, ").append(pulse.falling())
                        .append(" fallen · Gleichlauf ").append(String.format(Locale.GERMANY, "%.0f %%", pulse.together() * 100));
                if (pulse.divided()) tip.append(" (uneinheitlich)");
                if (!pulse.carriedBy().isEmpty()) tip.append("\nGetragen von ").append(pulse.carriedBy());
            }
            tip.append("\nKlick: nur diese Branche zeigen, erneuter Klick hebt das auf");
            box.setTooltip(new Tooltip(tip.toString()));
            box.setOnAction(event -> {
                groupFilter = box.isSelected() ? pulse.group() : null;
                scroll = 0;
                orderKey = "";
                rebuild();
            });
            boxes.add(box);
        }
        industries.getChildren().setAll(boxes);
    }

    /** Stronger colour for an industry that breaks away from the market, a dashed edge for one whose members disagree. */
    private static String boxStyle(Color colour, Color arrow, boolean selected, boolean breaksAway, boolean divided) {
        return "-fx-background-color: " + rgba(colour, selected ? 0.9 : breaksAway ? 0.55 : 0.22) + "; -fx-border-color: "
                + rgba(selected ? Color.WHITE : colour, selected ? 0.95 : 0.6) + ";" + (divided ? " -fx-border-style: dashed;" : "");
    }

    private static String rgba(Color colour, double opacity) {
        return String.format(Locale.ROOT, "rgba(%d,%d,%d,%.2f)", Math.round(colour.getRed() * 255), Math.round(colour.getGreen() * 255),
                Math.round(colour.getBlue() * 255), opacity);
    }

    private Color industryColour(String group) {
        String own = industryColours.get(group);
        try {
            return Color.web(own != null ? own : IndustryGroups.defaultColour(group));
        } catch (IllegalArgumentException unreadable) {
            return Color.web(IndustryGroups.defaultColour(group));
        }
    }

    /** Let the user give each industry of this index a colour of their own; standard colours stay for the rest. */
    private void chooseIndustryColours() {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
        dialog.setTitle("Branchenfarben");
        dialog.initOwner(getScene() == null ? null : getScene().getWindow());
        javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
        grid.setHgap(10);
        grid.setVgap(4);
        Map<String, javafx.scene.control.ColorPicker> pickers = new java.util.LinkedHashMap<>();
        int line = 0;
        for (com.aresstack.aitrader.analysis.contribution.IndustryPulse pulse : pulses.stream()
                .sorted(java.util.Comparator.comparing(com.aresstack.aitrader.analysis.contribution.IndustryPulse::group)).toList()) {
            javafx.scene.control.ColorPicker picker = new javafx.scene.control.ColorPicker(industryColour(pulse.group()));
            pickers.put(pulse.group(), picker);
            grid.addRow(line++, new Label(pulse.group()), picker);
        }
        javafx.scene.control.ButtonType standard = new javafx.scene.control.ButtonType("Standardfarben", javafx.scene.control.ButtonBar.ButtonData.LEFT);
        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().setAll(standard, javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        dialog.showAndWait().ifPresent(answer -> {
            if (answer == javafx.scene.control.ButtonType.CANCEL) return;
            if (answer == standard) {
                pickers.keySet().forEach(industryColours::remove);
            } else {
                pickers.forEach((group, picker) -> {
                    String chosen = String.format(Locale.ROOT, "#%02x%02x%02x", Math.round(picker.getValue().getRed() * 255),
                            Math.round(picker.getValue().getGreen() * 255), Math.round(picker.getValue().getBlue() * 255));
                    if (chosen.equalsIgnoreCase(IndustryGroups.defaultColour(group))) industryColours.remove(group);
                    else industryColours.put(group, chosen);
                });
            }
            onIndustryColours.accept(IndustryGroups.format(industryColours));
            if (result != null) showIndustries(result.matrix());
            draw();
        });
    }

    /**
     * What moved the index in the last few candles of the series: the question the view is there
     * for while the market is open. In points when weights are known, else the strongest movers.
     */
    private String recent(ContributionMatrix matrix) {
        int last = matrix.columns() - 1;
        int first = Math.max(1, last - RECENT + 1);
        if (last < 1) return "";
        Unit unit = matrix.hasPoints() ? Unit.POINTS : Unit.PERCENT;
        ContributionMatrix.Summary lately = matrix.summarize(first, last, unit, Order.NET);
        List<String> movers = new ArrayList<>();
        for (Line candidate : lately.lines()) {
            if (movers.size() >= 4 || !candidate.known() || candidate.net() == 0) break;
            movers.add(candidate.row().member().name() + " " + signed(candidate.net(), unit));
        }
        if (movers.isEmpty()) return "";
        return "Zuletzt (" + (last - first + 1) + " Kerzen bis " + TIME.format(matrix.time(last).atZone(zone)) + "): " + indexName + " "
                + signed(lately.indexChange(), Unit.POINTS) + " · " + (unit == Unit.POINTS ? "stärkster Einfluss: " : "stärkste Kursänderung: ")
                + String.join(", ", movers);
    }

    private String span(ContributionMatrix matrix, int from, int to) {
        // The span starts at the close before its first column.
        Instant start = matrix.time(Math.max(0, from - 1));
        Instant end = matrix.time(to);
        DateTimeFormatter format = daily ? DAY : TIME;
        return format.format(start.atZone(zone)) + " – " + format.format(end.atZone(zone))
                + (daily ? " (Schlusskurse)" : "");
    }

    private static String signed(double value, Unit unit) {
        if (Double.isNaN(value)) return "–";
        // No "-0,0": a rounded zero carries no sign.
        if (Math.abs(value) < (unit == Unit.POINTS ? 0.05 : 0.005)) return unit == Unit.POINTS ? "0,0 Pkt" : "0,00 %";
        return unit == Unit.POINTS ? String.format(Locale.GERMANY, "%+,.1f Pkt", value) : String.format(Locale.GERMANY, "%+.2f %%", value);
    }

    private static String plain(double value, Unit unit) {
        if (Double.isNaN(value)) return "–";
        if (Math.abs(value) < (unit == Unit.POINTS ? 0.05 : 0.005)) return unit == Unit.POINTS ? "0,0" : "0,00 %";
        return unit == Unit.POINTS ? String.format(Locale.GERMANY, "%+,.1f", value) : String.format(Locale.GERMANY, "%+.2f %%", value);
    }

    // ── Table of values ────────────────────────────────────────

    /** The span as a table: what the colours show, as numbers. */
    public CsvTable table() {
        List<List<String>> lines = new ArrayList<>();
        if (current != null) {
            ContributionMatrix matrix = result.matrix();
            ContributionMatrix.Summary byPoints = matrix.summarize(current.from(), current.to(), Unit.POINTS, orders.value());
            for (Line line : byPoints.lines()) {
                ContributionMatrix.Row row = line.row();
                double move = matrix.cumulative(row, current.from(), current.to(), Unit.PERCENT);
                lines.add(List.of(row.member().name(), row.member().id(), row.member().group(),
                        Double.isNaN(row.weight()) ? "" : String.format(Locale.GERMANY, "%.2f", row.weight() * 100),
                        Double.isNaN(move) ? "" : String.format(Locale.GERMANY, "%.2f", move),
                        Double.isNaN(line.net()) ? "" : String.format(Locale.GERMANY, "%.2f", line.net()),
                        Double.isNaN(line.impulse()) ? "" : String.format(Locale.GERMANY, "%.2f", line.impulse()),
                        row.member().source()));
            }
            lines.add(List.of("Differenz zum Index", "", "", "", "", Double.isNaN(current.difference()) ? ""
                    : String.format(Locale.GERMANY, "%.2f", current.difference()), "", ""));
            lines.add(List.of(indexName + " gesamt", "", "", "", Double.isNaN(indexPercent()) ? "" : String.format(Locale.GERMANY, "%.2f", indexPercent()),
                    Double.isNaN(current.indexChange()) ? "" : String.format(Locale.GERMANY, "%.2f", current.indexChange()), "", ""));
        }
        return new CsvTable(List.of("Titel", "ISIN", "Branche", "Gewicht %", "Kursänderung %", "Beitrag Punkte", "Größter Einzelimpuls Punkte",
                "Kursquelle"), lines);
    }

    private void showTable() {
        CsvTable data = table();
        javafx.scene.control.TableView<List<String>> view = new javafx.scene.control.TableView<>();
        view.setId("contribution-table");
        for (int i = 0; i < data.headers().size(); i++) {
            int column = i;
            javafx.scene.control.TableColumn<List<String>, String> col = new javafx.scene.control.TableColumn<>(data.headers().get(i));
            col.setCellValueFactory(cell -> new javafx.beans.property.ReadOnlyStringWrapper(cell.getValue().get(column)));
            if (i >= 3 && i <= 6) col.setStyle("-fx-alignment: CENTER-RIGHT;");
            view.getColumns().add(col);
        }
        view.getItems().setAll(data.rows());
        javafx.stage.Stage stage = new javafx.stage.Stage();
        stage.initOwner(demo.ui.fx.export.ExportActions.window(this));
        stage.setTitle(indexName + " · Indexbeiträge · " + (current == null ? "" : span(result.matrix(), current.from(), current.to())));
        javafx.scene.Scene scene = new javafx.scene.Scene(view, 820, 520);
        if (getScene() != null) scene.getStylesheets().setAll(getScene().getStylesheets());
        stage.setScene(scene);
        stage.show();
    }

    // ── Geometry ───────────────────────────────────────────────

    private void resizeCanvas() {
        canvas.setWidth(holder.getWidth());
        canvas.setHeight(holder.getHeight());
        overlay.setWidth(holder.getWidth());
        overlay.setHeight(holder.getHeight());
        scroll = Math.max(0, Math.min(scroll, maxScroll()));
        draw();
    }

    private double rowsTop() {
        return HEADER + (compare.isSelected() ? COMPARE : 0);
    }

    /** Rows that fit; the index row always stays, the others scroll. */
    private int visibleRows() {
        return Math.max(1, (int) ((canvas.getHeight() - rowsTop() - LEGEND) / ROW));
    }

    private int maxScroll() {
        return Math.max(0, rows.size() - visibleRows());
    }

    /** The row drawn at a slot: slot 0 is the index, the rest follows the scroll position. */
    private DisplayRow rowAtSlot(int slot) {
        if (slot == 0) return rows.isEmpty() ? null : rows.get(0);
        int index = slot + scroll;
        return index < rows.size() ? rows.get(index) : null;
    }

    private int slotAt(double y) {
        if (y < rowsTop()) return -1;
        int slot = (int) ((y - rowsTop()) / ROW);
        return slot < visibleRows() ? slot : -1;
    }

    private DisplayRow rowAt(double y) {
        int slot = slotAt(y);
        return slot < 0 ? null : rowAtSlot(slot);
    }

    private int columnAt(double x) {
        if (view.count() == 0 || x < view.left() || x >= view.left() + view.count() * view.step()) return -1;
        return view.first() + (int) ((x - view.left()) / view.step());
    }

    // ── Gestures ───────────────────────────────────────────────

    private void moved(MouseEvent event) {
        mouseX = event.getX();
        mouseY = event.getY();
        int slot = slotAt(event.getY());
        hover(columnAt(event.getX()), slot);
        canvas.setCursor(event.getX() < view.edge() && rowAt(event.getY()) != null && rowAt(event.getY()).kind() != Kind.INDEX
                && rowAt(event.getY()).kind() != Kind.DIFFERENCE ? javafx.scene.Cursor.HAND : javafx.scene.Cursor.DEFAULT);
    }

    private void hover(int column, int slot) {
        if (column == hoverColumn && slot == hoverRow) return;
        boolean columnChanged = column != hoverColumn;
        hoverColumn = column;
        hoverRow = slot;
        if (columnChanged) onHover.accept(column);
        drawHover();
    }

    private void pressed(MouseEvent event) {
        requestFocus();
        if (event.getButton() != MouseButton.PRIMARY) return;
        anchor = columnAt(event.getX());
    }

    private void dragged(MouseEvent event) {
        if (!event.isPrimaryButtonDown() || anchor < 0 || view.count() == 0) return;
        double x = Math.max(view.left(), Math.min(view.left() + view.count() * view.step() - 1, event.getX()));
        int column = columnAt(x);
        if (column < 0) return;
        mouseX = event.getX();
        mouseY = event.getY();
        hoverColumn = column;
        onSelection.accept(Math.min(anchor, column), Math.max(anchor, column));
    }

    private void clicked(MouseEvent event) {
        if (event.getButton() != MouseButton.PRIMARY || !event.isStillSincePress()) return;
        DisplayRow row = rowAt(event.getY());
        if (event.getClickCount() == 2 && event.getX() >= view.edge()) {
            onSelection.accept(-1, -1);
            return;
        }
        if (row == null || event.getX() >= view.edge()) return;
        if (row.kind() == Kind.OTHERS) {
            extent.setWanted(true);
            optionsChanged();
        } else if (row.kind() == Kind.MEMBER) {
            // The marker in front of the name pins the row; the name opens the member's own chart.
            if (event.getX() < 18) togglePin(row.line().row().member().id());
            else onOpenMember.accept(row.line().row().member());
        }
    }

    /**
     * The wheel scrolls the list of members everywhere. Over the matrix Ctrl zooms the shared time
     * axis at the mouse and Shift moves it sideways, as in the chart above.
     */
    private void scrolled(ScrollEvent event) {
        // With Shift held most systems report the wheel as a horizontal movement.
        double delta = event.getDeltaY() != 0 ? event.getDeltaY() : event.getDeltaX();
        if (delta == 0) return;
        boolean overMatrix = event.getX() >= view.edge() && event.getX() <= canvas.getWidth() - VALUE_WIDTH;
        if (event.isControlDown() && overMatrix) {
            onZoom.accept(delta > 0, event.getX());
        } else if (event.isShiftDown() && overMatrix) {
            onWheelPan.accept(delta);
        } else if (event.getDeltaY() == 0) {
            return;
        } else {
            scroll = Math.max(0, Math.min(maxScroll(), scroll + (event.getDeltaY() < 0 ? 1 : -1)));
            draw();
        }
        event.consume();
    }

    /** Arrow keys move a cell cursor, Shift extends the span, Enter opens the member, Escape gives the span up. */
    private void key(KeyEvent event) {
        if (result == null || view.count() == 0) return;
        KeyCode code = event.getCode();
        int column = hoverColumn < 0 ? view.first() + view.count() - 1 : hoverColumn;
        int slot = Math.max(0, hoverRow);
        switch (code) {
            case LEFT, RIGHT -> {
                int next = Math.max(1, Math.min(result.matrix().columns() - 1, column + (code == KeyCode.LEFT ? -1 : 1)));
                if (next < view.first()) onPan.accept(next - view.first());
                else if (next >= view.first() + view.count()) onPan.accept(next - (view.first() + view.count() - 1));
                if (event.isShiftDown()) {
                    if (anchor < 0 || selectionFrom < 0) anchor = column;
                    onSelection.accept(Math.min(anchor, next), Math.max(anchor, next));
                }
                keyboardCell(next, slot);
            }
            case UP -> {
                if (slot == 1 && scroll > 0) scroll--;
                else slot = Math.max(0, slot - 1);
                keyboardCell(column, slot);
            }
            case DOWN -> {
                if (slot + 1 >= visibleRows() && scroll < maxScroll()) scroll++;
                else if (rowAtSlot(slot + 1) != null && slot + 1 < visibleRows()) slot++;
                keyboardCell(column, slot);
            }
            case ENTER -> {
                DisplayRow row = rowAtSlot(slot);
                if (row != null && row.kind() == Kind.MEMBER) onOpenMember.accept(row.line().row().member());
            }
            case SPACE -> {
                DisplayRow row = rowAtSlot(slot);
                if (row != null && row.kind() == Kind.MEMBER) togglePin(row.line().row().member().id());
            }
            case ESCAPE -> onSelection.accept(-1, -1);
            default -> {
                return;
            }
        }
        event.consume();
    }

    private void keyboardCell(int column, int slot) {
        mouseX = view.left() + (column - view.first() + 0.5) * view.step();
        mouseY = rowsTop() + (slot + 0.5) * ROW;
        hover(column, slot);
        draw();
    }

    // ── Drawing ────────────────────────────────────────────────

    /** The matrix changed (data, window, span, options, size): repaint it in the next frame. */
    private void draw() {
        sceneDirty = true;
        hoverDirty = true;
        painter.request();
    }

    /** Only what follows the mouse changed: the matrix stays, the layer on top is repainted in the next frame. */
    private void drawHover() {
        hoverDirty = true;
        painter.request();
    }

    /** One pass: whatever is due. Runs once per frame. */
    private void paint() {
        if (sceneDirty) {
            sceneDirty = false;
            hoverDirty = true;
            scenePasses++;
            paintScene();
        }
        if (hoverDirty) {
            hoverDirty = false;
            hoverPasses++;
            paintHover();
        }
    }

    /** How often the matrix and the layer on top were painted; for tests. */
    long[] paintPasses() {
        return new long[] {scenePasses, hoverPasses};
    }

    private void paintHover() {
        GraphicsContext graphics = overlay.getGraphicsContext2D();
        double width = overlay.getWidth();
        double height = overlay.getHeight();
        graphics.clearRect(0, 0, width, height);
        if (width < 200 || height < 60 || result == null || view.count() == 0 || current == null) return;
        graphics.setFont(LABEL);
        graphics.setTextBaseline(VPos.CENTER);
        graphics.setTextAlign(TextAlignment.LEFT);
        // A member without industry and pin answers the mouse with a brighter marker in front of its name.
        DisplayRow hovered = hoverRow >= 0 ? rowAtSlot(hoverRow) : null;
        if (hovered != null && hovered.kind() == Kind.MEMBER && !pinned.contains(hovered.line().row().member().id())
                && hovered.line().row().member().group().isBlank()) {
            graphics.setFill(muted);
            graphics.fillOval(7, rowsTop() + hoverRow * ROW + ROW / 2 - 3, 6, 6);
        }
        drawCursor(graphics, result.matrix(), unit(), visibleRows(), view.left() + view.count() * view.step());
    }

    private void paintScene() {
        GraphicsContext graphics = canvas.getGraphicsContext2D();
        double width = canvas.getWidth();
        double height = canvas.getHeight();
        graphics.setFill(background);
        graphics.fillRect(0, 0, width, height);
        graphics.setFont(LABEL);
        graphics.setTextBaseline(VPos.CENTER);
        graphics.setTextAlign(TextAlignment.LEFT);
        if (width < 200 || height < 60) return;
        if (result == null || view.count() == 0 || current == null) {
            graphics.setFill(muted);
            graphics.setTextAlign(TextAlignment.CENTER);
            graphics.fillText(result == null ? message : "Keine Kerzen im Chart", width / 2, height / 2);
            graphics.setTextAlign(TextAlignment.LEFT);
            return;
        }
        ContributionMatrix matrix = result.matrix();
        Unit unit = unit();
        double right = view.left() + view.count() * view.step();
        graphics.setFill(muted);
        if (groupFilter != null) graphics.setFill(mark);
        graphics.fillText(groupFilter != null ? fit("Nur " + groupFilter, view.edge() - 26, LABEL) : "Wert", 22, HEADER / 2);
        graphics.setFill(muted);
        graphics.fillText((cumulative() ? "Aufgelaufen seit Beginn der Auswahl" : "Änderung je Intervall")
                + (unit == Unit.POINTS ? " in Indexpunkten" : " in % des Aktienkurses"), view.edge(), HEADER / 2);
        graphics.setTextAlign(TextAlignment.RIGHT);
        graphics.fillText(selectionFrom >= 0 ? "Auswahl" : "Sichtbar", width - 8, HEADER / 2);
        graphics.setTextAlign(TextAlignment.LEFT);
        if (compare.isSelected()) drawCompare(graphics, matrix, right);
        double cellGap = view.step() >= 6 ? 1 : 0;
        int slots = visibleRows();
        for (int slot = 0; slot < slots; slot++) {
            DisplayRow row = rowAtSlot(slot);
            if (row == null) break;
            double y = rowsTop() + slot * ROW;
            drawName(graphics, row, y);
            double max = row.kind() == Kind.INDEX ? indexScale : scale;
            for (int offset = 0; offset < view.count(); offset++) {
                int column = view.first() + offset;
                double x = view.left() + offset * view.step();
                double w = Math.max(1, view.step() - cellGap);
                if (column < 1 || column >= matrix.columns()) {
                    hatch(graphics, x, y + 1, w, ROW - 2);
                    continue;
                }
                double value = value(matrix, row, column, unit);
                if (Double.isNaN(value)) {
                    boolean outside = row.kind() == Kind.MEMBER && row.line().row().cell(column) == Cell.NOT_MEMBER;
                    boolean before = cumulative() && column < Math.max(1, spanFrom());
                    if (outside || before || (row.kind() == Kind.OTHERS || row.kind() == Kind.GROUP) && unit != Unit.POINTS) continue;
                    hatch(graphics, x, y + 1, w, ROW - 2);
                    continue;
                }
                graphics.setFill(colour(value / max));
                graphics.fillRect(x, y + 1, w, ROW - 2);
            }
            graphics.setFill(colourText(net(row)));
            graphics.setTextAlign(TextAlignment.RIGHT);
            graphics.setFont(row.kind() == Kind.INDEX ? BOLD : LABEL);
            graphics.fillText(plain(net(row), current.unit()), width - 8, y + ROW / 2);
            graphics.setFont(LABEL);
            graphics.setTextAlign(TextAlignment.LEFT);
            if (slot == 0) {
                graphics.setStroke(grid);
                graphics.setLineWidth(1);
                graphics.strokeLine(0, Math.floor(y + ROW) + 0.5, width, Math.floor(y + ROW) + 0.5);
            }
        }
        if (maxScroll() > 0) drawScrollHint(graphics, slots);
        drawGaps(graphics, matrix, slots);
        drawSpan(graphics, slots);
        drawLegend(graphics, unit, width, height);
    }

    private void drawName(GraphicsContext graphics, DisplayRow row, double y) {
        graphics.setFont(row.kind() == Kind.INDEX || row.kind() == Kind.GROUP ? BOLD : LABEL);
        boolean secondary = row.kind() == Kind.OTHERS || row.kind() == Kind.DIFFERENCE;
        graphics.setFill(secondary ? muted : text);
        String label = row.label();
        if (row.kind() == Kind.MEMBER) {
            String id = row.line().row().member().id();
            boolean pin = pinned.contains(id);
            String group = row.line().row().member().group();
            // The marker carries the colour of the member's industry; pinned it is the pin colour.
            graphics.setFill(pin ? mark : !group.isBlank() ? industryColour(group) : grid);
            graphics.fillOval(7, y + ROW / 2 - 3, 6, 6);
            int line = new ArrayList<>(compareIds()).indexOf(id);
            if (compare.isSelected() && line >= 0) {
                graphics.setFill(COMPARE_COLOURS[line]);
                graphics.fillRect(view.edge() - 6, y + 3, 3, ROW - 6);
            }
            graphics.setFill(text);
        } else if (row.kind() == Kind.INDEX && width(label) + 12 > view.edge() - 30) {
            label = indexName;
        }
        graphics.fillText(fit(label, view.edge() - 30, graphics.getFont()), 22, y + ROW / 2);
        graphics.setFont(LABEL);
    }

    private static String fit(String value, double width, Font font) {
        Text probe = new Text(value);
        probe.setFont(font);
        if (probe.getLayoutBounds().getWidth() <= width) return value;
        String cut = value;
        while (cut.length() > 1) {
            cut = cut.substring(0, cut.length() - 1);
            probe.setText(cut + "…");
            if (probe.getLayoutBounds().getWidth() <= width) return cut.stripTrailing() + "…";
        }
        return cut;
    }

    private Color colour(double share) {
        double t = Math.max(-1, Math.min(1, share));
        // A slight curve keeps small but real moves visible next to the big ones.
        double strength = Math.pow(Math.abs(t), 0.7);
        return neutral.interpolate(t >= 0 ? positive : negative, strength);
    }

    private Color colourText(double value) {
        return Double.isNaN(value) || value == 0 ? muted : value > 0 ? positive : negative;
    }

    /** Missing data: hatched, so it never reads as "unchanged". */
    private void hatch(GraphicsContext graphics, double x, double y, double w, double h) {
        graphics.save();
        graphics.beginPath();
        graphics.rect(x, y, w, h);
        graphics.clip();
        graphics.setStroke(grid);
        graphics.setLineWidth(1);
        for (double offset = -h; offset < w; offset += 4) graphics.strokeLine(x + offset, y + h, x + offset + h, y);
        graphics.restore();
    }

    private void drawScrollHint(GraphicsContext graphics, int slots) {
        double top = rowsTop() + ROW;
        double length = (slots - 1) * ROW;
        double total = rows.size() - 1;
        graphics.setFill(grid);
        graphics.fillRect(1, top + length * scroll / total, 3, Math.max(8, length * (slots - 1) / total));
    }

    /** A thin mark at every column that opens after a pause: its change contains the opening gap. */
    private void drawGaps(GraphicsContext graphics, ContributionMatrix matrix, int slots) {
        graphics.setStroke(muted);
        graphics.setLineWidth(1);
        graphics.setLineDashes(2, 3);
        double bottom = rowsTop() + Math.min(slots, rows.size()) * ROW;
        for (int offset = 1; offset < view.count(); offset++) {
            int column = view.first() + offset;
            if (column >= matrix.columns() || !matrix.opensAfterGap(column)) continue;
            double x = Math.floor(view.left() + offset * view.step()) + 0.5;
            graphics.strokeLine(x, rowsTop(), x, bottom);
        }
        graphics.setLineDashes((double[]) null);
    }

    private void drawSpan(GraphicsContext graphics, int slots) {
        if (selectionFrom < 0) return;
        int from = Math.max(selectionFrom, view.first());
        int to = Math.min(selectionTo, view.first() + view.count() - 1);
        if (from > to) return;
        double x = view.left() + (from - view.first()) * view.step();
        double w = (to - from + 1) * view.step();
        graphics.setStroke(mark);
        graphics.setLineWidth(1.5);
        graphics.strokeRect(Math.floor(x) + 0.5, HEADER + 0.5, Math.floor(w), rowsTop() - HEADER + Math.min(slots, rows.size()) * ROW - 1);
    }

    private void drawLegend(GraphicsContext graphics, Unit unit, double width, double height) {
        double middle = height - LEGEND / 2;
        String edge = unit == Unit.POINTS ? String.format(Locale.GERMANY, "%.1f", scale) : String.format(Locale.GERMANY, "%.2f %%", scale);
        graphics.setFill(muted);
        graphics.setTextAlign(TextAlignment.RIGHT);
        graphics.fillText("−" + edge, view.edge() - 6, middle);
        graphics.setTextAlign(TextAlignment.LEFT);
        double x = view.left();
        double bar = Math.min(200, Math.max(80, width - x - 560));
        for (int i = 0; i < bar; i++) {
            graphics.setFill(colour(i / bar * 2 - 1));
            graphics.fillRect(x + i, middle - 5, 1, 10);
        }
        graphics.setFill(muted);
        double next = x + bar + 6;
        String upper = "+" + edge + (unit == Unit.POINTS ? " Pkt" : "");
        graphics.fillText(upper, next, middle);
        next += width(upper) + 14;
        hatch(graphics, next, middle - 5, 16, 10);
        graphics.fillText("fehlt", next + 20, middle);
    }

    private static double width(String value) {
        Text probe = new Text(value);
        probe.setFont(LABEL);
        return probe.getLayoutBounds().getWidth();
    }

    /** The ids drawn as comparison lines: the user's choice, else the first rows of the order. */
    private Set<String> compareIds() {
        // With one industry chosen its own members are compared, whatever was picked before.
        if (!compared.isEmpty() && groupFilter == null) return compared;
        Set<String> first = new LinkedHashSet<>();
        for (DisplayRow row : rows) {
            if (row.kind() == Kind.MEMBER && first.size() < MAX_COMPARE && row.line().known()) first.add(row.line().row().member().id());
        }
        return first;
    }

    /** Price paths of up to three members and the index in percent since the start of the span. */
    private void drawCompare(GraphicsContext graphics, ContributionMatrix matrix, double right) {
        double top = HEADER + 4;
        double bottom = HEADER + COMPARE - 6;
        int from = Math.max(1, spanFrom());
        int first = Math.max(from, view.first());
        int last = Math.min(matrix.columns() - 1, view.first() + view.count() - 1);
        List<double[]> paths = new ArrayList<>();
        List<Color> colours = new ArrayList<>();
        List<String> names = new ArrayList<>();
        double[] total = new double[view.count()];
        java.util.Arrays.fill(total, Double.NaN);
        for (int column = first; column <= last; column++) total[column - view.first()] = indexValueSince(matrix, from, column);
        paths.add(total);
        colours.add(text);
        names.add(indexName);
        int position = 0;
        for (String id : compareIds()) {
            ContributionMatrix.Row row = matrix.rows().stream().filter(candidate -> candidate.member().id().equals(id)).findFirst().orElse(null);
            if (row == null) continue;
            double[] path = new double[view.count()];
            java.util.Arrays.fill(path, Double.NaN);
            for (int column = first; column <= last; column++) path[column - view.first()] = matrix.cumulative(row, from, column, Unit.PERCENT);
            paths.add(path);
            colours.add(COMPARE_COLOURS[position++ % COMPARE_COLOURS.length]);
            names.add(row.member().name());
        }
        double max = 1e-9;
        for (double[] path : paths) for (double value : path) if (!Double.isNaN(value)) max = Math.max(max, Math.abs(value));
        double middle = (top + bottom) / 2;
        graphics.setStroke(grid);
        graphics.setLineWidth(1);
        graphics.strokeLine(view.left(), Math.floor(middle) + 0.5, right, Math.floor(middle) + 0.5);
        graphics.setFill(muted);
        graphics.fillText("0 %", right + 7, middle);
        graphics.fillText(String.format(Locale.GERMANY, "%+.2f %%", max), right + 7, top + 5);
        graphics.fillText(String.format(Locale.GERMANY, "%+.2f %%", -max), right + 7, bottom - 5);
        for (int i = 0; i < paths.size(); i++) {
            graphics.setStroke(colours.get(i));
            graphics.setLineWidth(i == 0 ? 1.6 : 1.2);
            graphics.beginPath();
            boolean started = false;
            // The line starts at zero on the close before the span.
            if (first == from && first - 1 >= view.first()) {
                graphics.moveTo(view.left() + (first - 1 - view.first() + 0.5) * view.step(), middle);
                started = true;
            }
            for (int offset = 0; offset < view.count(); offset++) {
                double value = paths.get(i)[offset];
                if (Double.isNaN(value)) continue;
                double x = view.left() + (offset + 0.5) * view.step();
                double y = middle - value / max * (bottom - top) / 2;
                if (started) graphics.lineTo(x, y);
                else graphics.moveTo(x, y);
                started = true;
            }
            graphics.stroke();
        }
        double y = top + 6;
        for (int i = 0; i < names.size(); i++) {
            graphics.setFill(colours.get(i));
            graphics.fillRect(8, y - 1, 9, 2);
            graphics.setFill(i == 0 ? text : muted);
            graphics.fillText(fit(names.get(i), view.edge() - 30, LABEL), 22, y);
            y += 15;
        }
    }

    private double indexValueSince(ContributionMatrix matrix, int from, int column) {
        double change = matrix.cumulativeIndex(from, column);
        if (Double.isNaN(change)) return Double.NaN;
        double start = matrix.index().closes()[column] - change;
        return start == 0 ? Double.NaN : change / start * 100;
    }

    /** The shared crosshair and the details of the cell under it. */
    private void drawCursor(GraphicsContext graphics, ContributionMatrix matrix, Unit unit, int slots, double right) {
        int column = hoverColumn >= 0 ? hoverColumn : linkedColumn;
        if (column < view.first() || column >= view.first() + view.count()) return;
        double x = Math.floor(view.left() + (column - view.first() + 0.5) * view.step()) + 0.5;
        double bottom = rowsTop() + Math.min(slots, rows.size()) * ROW;
        graphics.setStroke(muted);
        graphics.setLineWidth(1);
        graphics.setLineDashes(4, 4);
        graphics.strokeLine(x, HEADER, x, bottom);
        graphics.setLineDashes((double[]) null);
        DisplayRow row = hoverColumn >= 0 && hoverRow >= 0 ? rowAtSlot(hoverRow) : null;
        if (row == null || column < 1 || column >= matrix.columns()) return;
        double y = rowsTop() + hoverRow * ROW;
        graphics.setStroke(text);
        graphics.strokeRect(Math.floor(view.left() + (column - view.first()) * view.step()) + 0.5, y + 0.5, Math.max(2, view.step() - 1), ROW - 1);
        List<String> lines = details(matrix, row, column, unit);
        double boxWidth = 0;
        Text probe = new Text();
        probe.setFont(LABEL);
        for (String line : lines) {
            probe.setText(line);
            boxWidth = Math.max(boxWidth, probe.getLayoutBounds().getWidth());
        }
        boxWidth += 16;
        double boxHeight = lines.size() * 15 + 8;
        double left = x + 14 + boxWidth > canvas.getWidth() ? x - 14 - boxWidth : x + 14;
        double top = Math.max(2, Math.min(canvas.getHeight() - boxHeight - 2, y + ROW + 4));
        if (top < y + ROW && top + boxHeight > y) top = Math.max(2, y - boxHeight - 4);
        graphics.setFill(dark ? Color.web("#2f343c") : Color.WHITE);
        graphics.fillRoundRect(left, top, boxWidth, boxHeight, 6, 6);
        graphics.setStroke(grid);
        graphics.strokeRoundRect(left + 0.5, top + 0.5, boxWidth - 1, boxHeight - 1, 6, 6);
        for (int i = 0; i < lines.size(); i++) {
            graphics.setFill(i == 0 ? text : muted);
            graphics.setFont(i == 0 ? BOLD : LABEL);
            graphics.fillText(lines.get(i), left + 8, top + 12 + i * 15);
        }
        graphics.setFont(LABEL);
    }

    /** What the crosshair reads out for one cell; also used by tests. */
    List<String> details(ContributionMatrix matrix, DisplayRow row, int column, Unit unit) {
        List<String> lines = new ArrayList<>();
        DateTimeFormatter format = daily ? DAY : TIME;
        String span = format.format(matrix.time(column - 1).atZone(zone)) + " → " + format.format(matrix.time(column).atZone(zone))
                + (daily ? " (Schluss)" : " (Kerzenschluss)");
        lines.add(row.label());
        lines.add(span + (matrix.opensAfterGap(column) ? " · nach Handelspause, enthält Eröffnungslücke" : ""));
        lines.add(indexName + ": " + signed(matrix.indexChange(column), Unit.POINTS) + " (" + signed(matrix.indexPercent(column), Unit.PERCENT) + ")");
        if (row.kind() == Kind.MEMBER) {
            ContributionMatrix.Row member = row.line().row();
            double close = member.member().closes()[column];
            switch (member.cell(column)) {
                case NOT_MEMBER -> lines.add("In diesem Intervall kein Mitglied des Index");
                case MISSING -> lines.add(Double.isNaN(close) ? "Kein Kurs in diesem Intervall (nicht als unverändert gezählt)"
                        : "Kurs " + String.format(Locale.GERMANY, "%,.2f", close) + ", kein vorheriger Kurs zum Vergleich");
                case VALUE -> {
                    lines.add("Kurs " + String.format(Locale.GERMANY, "%,.2f", close) + " · Änderung " + signed(member.value(column, Unit.PERCENT), Unit.PERCENT));
                    if (matrix.hasPoints() && !Double.isNaN(member.value(column, Unit.POINTS))) {
                        lines.add("Gewicht zu Beginn " + String.format(Locale.GERMANY, "%.2f %%", member.startWeight(column, matrix) * 100)
                                + " · Beitrag " + signed(member.value(column, Unit.POINTS), Unit.POINTS));
                    } else {
                        lines.add("Kein Gewicht bekannt, daher kein Punktbeitrag");
                    }
                }
            }
            if (cumulative()) lines.add("Seit Beginn der Auswahl: " + signed(memberValue(matrix, member, column, unit), unit));
            String quality = matrix.weights() == null ? "ohne Gewichte"
                    : matrix.weights().quality() == IndexWeights.Quality.ESTIMATED ? "Gewicht geschätzt" : "Gewicht veröffentlicht";
            lines.add("Quelle: " + (member.member().source().isBlank() ? "unbekannt" : member.member().source()) + " · " + quality);
        } else if (row.kind() == Kind.GROUP) {
            lines.add(unit == Unit.POINTS ? "Summe der Branche: " + signed(value(matrix, row, column, unit), unit)
                    : "Eine Branchensumme gibt es nur in Indexpunkten");
        } else if (row.kind() == Kind.OTHERS) {
            lines.add("Summe der nicht gezeigten Titel: " + signed(value(matrix, row, column, unit), unit));
        } else if (row.kind() == Kind.DIFFERENCE) {
            lines.add("Indexänderung minus alle berechneten Beiträge: " + signed(value(matrix, row, column, unit), unit));
        }
        return lines;
    }

    // ── For tests ──────────────────────────────────────────────

    /** Labels of the rows in their current order. */
    public List<String> rowLabels() {
        return rows.stream().map(DisplayRow::label).toList();
    }

    /** A turn of the wheel at a place of the canvas, as the mouse would send it. */
    public void wheel(double x, double y, double deltaY, boolean control) {
        scrolled(new ScrollEvent(ScrollEvent.SCROLL, x, y, x, y, false, control, false, false, false, false, 0, deltaY, 0, deltaY,
                ScrollEvent.HorizontalTextScrollUnits.NONE, 0, ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, null));
    }

    /** Left edge and width of the cell of an absolute candle index, as drawn. */
    public double[] cellBounds(int column) {
        return new double[] {view.left() + (column - view.first()) * view.step(), view.step()};
    }

    public ContributionMatrix.Summary summary() {
        return current;
    }

    public String summaryText() {
        return summary.getText();
    }

    public String coverageText() {
        return coverage.getText();
    }

    public String message() {
        return message;
    }

    /** The read-out of a cell: row by position in {@link #rowLabels()}, absolute candle index. */
    public List<String> detailsAt(int rowIndex, int column) {
        return details(result.matrix(), rows.get(rowIndex), column, unit());
    }

    public void pin(String memberId) {
        togglePin(memberId);
    }
}
