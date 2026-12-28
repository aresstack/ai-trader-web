package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.analysis.research.sectors.map.ColorScale;
import com.aresstack.aitrader.analysis.research.sectors.map.HeatMap;
import com.aresstack.aitrader.analysis.research.sectors.map.HeatMapLayout;
import com.aresstack.aitrader.analysis.research.sectors.map.HeatMapLayout.Box;
import com.aresstack.aitrader.analysis.research.sectors.map.HeatMapLayout.Zoom;
import com.aresstack.aitrader.analysis.research.sectors.map.Treemap.Rect;
import com.aresstack.aitrader.analysis.research.sectors.SectorText;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.sectors.MarketFocus;
import com.aresstack.aitrader.application.research.sectors.UpcomingEvents;
import com.aresstack.aitrader.domain.research.sectors.GroupLevel;
import com.aresstack.aitrader.domain.research.sectors.SectorBoard;
import demo.ui.fx.ui.CompactComboBox;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.SortedList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The market map: a treemap sector → industry → stock drawn by the application itself. Area is
 * market capitalisation, colour the return of the period on a scale symmetric around zero.
 * Screener hits are outlined, stocks with upcoming results carry a calendar mark, missing returns
 * are grey and hatched. A click on a sector or industry caption zooms in, a click on a stock
 * selects it for the shared detail area; "Zurück" zooms out level by level and the zoom survives
 * a visit to the details or another view. The table shows the same tiles and the same selection.
 */
final class HeatMapView extends BorderPane {
    private static final double CAPTION = 16;
    private static final double GAP = 2;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.", Locale.GERMANY);

    private final MarketModel model;
    private final MarketFocus focus;
    private final Canvas canvas = new Canvas();
    private final Pane canvasHost = new Pane(canvas);
    private final Label hover = new Label();
    private final Label banner = new Label();
    private final Label coverage = new Label();
    private final Label unplaced = new Label();
    private final Label crumbs = new Label();
    private final Button back = new Button("← Zurück");
    private final HBox legend = new HBox(0);
    private final ToggleGroup modes = new ToggleGroup();
    private final CompactComboBox<ColorScale.Palette> paletteChoice = new CompactComboBox<>(ColorScale.Palette::label);
    private final ObservableList<HeatMap.Cell> rows = FXCollections.observableArrayList();
    private final TableView<HeatMap.Cell> table = new TableView<>();
    private final StackPane centre = new StackPane();
    private final Subscription modelEvents;
    private final Subscription focusEvents;
    private HeatMap map;
    private HeatMapLayout layout;
    private Zoom zoom = Zoom.ALL;
    private ColorScale.Palette palette = ColorScale.Palette.RED_GREEN;
    private boolean updating;

    HeatMapView(MarketModel model) {
        this.model = model;
        this.focus = model.focus();
        this.map = HeatMap.empty(focus.state().period());
        getStyleClass().add("heat-map");

        back.setId("map-back");
        back.getStyleClass().add("link-button");
        back.setOnAction(event -> zoomTo(zoom.out()));
        crumbs.getStyleClass().add("caption");
        crumbs.setId("map-crumbs");
        HBox modeBar = new HBox(4);
        modeBar.getStyleClass().add("market-modes");
        for (String name : List.of("Karte", "Tabelle")) {
            ToggleButton button = new ToggleButton(name);
            button.setId("map-mode-" + name.toLowerCase(Locale.ROOT));
            button.getStyleClass().add("pill");
            button.setToggleGroup(modes);
            button.setSelected(name.equals("Karte"));
            modeBar.getChildren().add(button);
        }
        modes.selectedToggleProperty().addListener((observable, old, toggle) -> {
            if (toggle == null) {
                old.setSelected(true);
                return;
            }
            showMode();
        });
        paletteChoice.setId("map-palette");
        paletteChoice.getItems().setAll(ColorScale.Palette.values());
        paletteChoice.setValue(palette);
        paletteChoice.setTooltip(new javafx.scene.control.Tooltip("Farbpalette; Orange/Blau ist bei Rot-Grün-Schwäche unterscheidbar"));
        paletteChoice.valueProperty().addListener((observable, old, value) -> {
            if (value == null) return;
            palette = value;
            buildLegend();
            draw();
        });
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox bar = new HBox(6, modeBar, back, crumbs, spacer, legend, paletteChoice);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(4, 6, 4, 6));
        banner.getStyleClass().add("market-banner");
        banner.setId("map-banner");
        banner.setWrapText(true);
        banner.setMaxWidth(Double.MAX_VALUE);
        banner.setPadding(new Insets(3, 6, 3, 6));
        setTop(new VBox(bar, banner));

        canvasHost.setMinSize(0, 0);
        canvasHost.widthProperty().addListener((observable, old, value) -> resize());
        canvasHost.heightProperty().addListener((observable, old, value) -> resize());
        canvas.setOnMouseMoved(event -> hover(event.getX(), event.getY()));
        canvas.setOnMouseExited(event -> hover.setVisible(false));
        canvas.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.SECONDARY) zoomTo(zoom.out());
            else click(event.getX(), event.getY());
        });
        hover.getStyleClass().add("map-hover");
        hover.setId("map-hover");
        hover.setMouseTransparent(true);
        hover.setVisible(false);
        hover.setManaged(false);
        canvasHost.getChildren().add(hover);
        configureTable();
        centre.getChildren().addAll(canvasHost, table);
        setCenter(centre);

        coverage.getStyleClass().add("caption");
        coverage.setId("map-coverage");
        unplaced.getStyleClass().add("caption");
        unplaced.setId("map-unplaced");
        unplaced.setWrapText(true);
        VBox footer = new VBox(coverage, unplaced);
        footer.setPadding(new Insets(3, 6, 3, 6));
        setBottom(footer);

        modelEvents = model.observe(this::rebuild);
        focusEvents = focus.observe(state -> {
            if (state.period() != map.period()) rebuild();
            else followFocus();
        });
        buildLegend();
        showMode();
        rebuild();
    }

    /** Called when the view becomes visible. */
    void shown() {
        model.ensureLoaded();
        draw();
    }

    private void configureTable() {
        table.setId("map-table");
        table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
        table.setPlaceholder(new Label("Keine Werte"));
        table.getColumns().add(MarketCells.text("Symbol", 90, cell -> (cell.hit() ? "★ " : "") + cell.label()));
        table.getColumns().add(MarketCells.text("Name", 160, HeatMap.Cell::name));
        table.getColumns().add(MarketCells.text("Sektor", 120, HeatMap.Cell::sector));
        table.getColumns().add(MarketCells.text("Branche", 130, cell -> cell.industry() == null ? "" : cell.industry()));
        javafx.scene.control.TableColumn<HeatMap.Cell, HeatMap.Cell> cap = MarketCells.text("Marktkap.", 100, cell -> map.equalAreas() ? "–"
                : SectorText.capital(BigDecimal.valueOf(cell.weight()), map.currency()));
        cap.setComparator(java.util.Comparator.comparingDouble(HeatMap.Cell::weight));
        table.getColumns().add(cap);
        table.getColumns().add(MarketCells.number("Rendite", 74, cell -> SectorText.percent(cell.returnPercent()), HeatMap.Cell::returnPercent,
                cell -> cell.missingReturn() ? "Für diesen Zeitraum liegt keine Rendite vor (nicht 0 %)." : null));
        table.getColumns().add(MarketCells.number("Abstand", 84, cell -> cell.gap().points().map(SectorText::points).orElse("–"),
                cell -> cell.gap().points().orElse(null), cell -> cell.gap().points().isPresent()
                        ? "Aktienrendite minus Branchenrendite in Prozentpunkten" : null));
        table.getColumns().add(MarketCells.text("Nächster Termin", 150, cell -> eventText(cell.event())));
        table.setRowFactory(view -> new TableRow<>() {
            @Override protected void updateItem(HeatMap.Cell item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().remove("screener-hit");
                if (!empty && item != null && item.hit()) getStyleClass().add("screener-hit");
            }
        });
        SortedList<HeatMap.Cell> sorted = new SortedList<>(rows);
        sorted.comparatorProperty().bind(table.comparatorProperty());
        table.setItems(sorted);
        table.getSelectionModel().selectedItemProperty().addListener((observable, old, cell) -> {
            if (!updating && cell != null) select(cell);
        });
    }

    private void showMode() {
        boolean tableMode = modes.getSelectedToggle() != null && "map-mode-tabelle".equals(((Node) modes.getSelectedToggle()).getId());
        table.setVisible(tableMode);
        canvasHost.setVisible(!tableMode);
        legend.setVisible(!tableMode);
        paletteChoice.setVisible(!tableMode);
        if (!tableMode) draw();
    }

    private void rebuild() {
        Optional<SectorBoard> board = model.data().board();
        map = board.map(value -> HeatMap.build(value, focus.state().period(), model.data().hits(), model.data().events(), model.data().today()))
                .orElse(HeatMap.empty(focus.state().period()));
        if (zoom.industry() != null && map.industry(zoom.industry()).isEmpty()) zoom = zoom.out();
        if (zoom.sector() != null && map.sector(zoom.sector()).isEmpty()) zoom = Zoom.ALL;
        updating = true;
        try {
            rows.setAll(map.leaves());
        } finally {
            updating = false;
        }
        banner.setText(bannerText());
        banner.setVisible(!banner.getText().isEmpty());
        banner.setManaged(banner.isVisible());
        coverage.setText(map.isEmpty() ? "" : map.aggregatesOnly()
                ? map.leaves().size() + " Gruppen, " + map.leaves().stream().filter(cell -> !cell.missingReturn()).count() + " mit Rendite"
                : map.coverage().text() + (map.currency() == null ? "" : " · Fläche: Marktkapitalisierung in " + map.currency()));
        unplaced.setText(map.unplaced().isEmpty() ? "" : "Nicht auf der Karte: " + map.unplaced().stream()
                .map(item -> item.symbol() + " (" + item.reason() + ")").collect(Collectors.joining(", ")));
        unplaced.setManaged(!map.unplaced().isEmpty());
        buildLegend();
        relayout();
        followFocus();
    }

    private String bannerText() {
        if (map.isEmpty()) return "";
        if (!map.aggregatesOnly()) {
            return map.equalAreas() ? "Die Marktkapitalisierung ist für zu wenige Werte bekannt: Alle Kacheln sind gleich groß, die Fläche sagt nichts über das Gewicht." : "";
        }
        return "Branchenkarte aus Gruppenaggregaten: Die Quelle liefert für dieses Universum keine Einzelwerte, es werden keine erfunden."
                + (map.equalAreas() ? " Ohne Marktkapitalisierung sind alle Flächen gleich groß." : "");
    }

    private void resize() {
        canvas.setWidth(Math.max(0, canvasHost.getWidth()));
        canvas.setHeight(Math.max(0, canvasHost.getHeight()));
        relayout();
    }

    private void relayout() {
        layout = HeatMapLayout.of(map, zoom, canvas.getWidth(), canvas.getHeight(), CAPTION, GAP);
        back.setVisible(zoom.zoomed());
        back.setManaged(zoom.zoomed());
        crumbs.setText(zoom.industry() != null ? zoom.sector() + " › " + zoom.industry() : zoom.sector() != null ? zoom.sector() : "");
        draw();
    }

    // ------------------------------------------------------------------------------ interaction

    /** Handle a primary click at canvas coordinates: caption zooms, tile selects. */
    void click(double x, double y) {
        if (layout == null) return;
        Optional<Box> caption = layout.captionAt(x, y);
        if (caption.isPresent()) {
            HeatMap.Cell cell = caption.get().cell();
            Zoom next = cell.kind() == HeatMap.Kind.SECTOR ? new Zoom(cell.key(), null) : new Zoom(cell.sector(), cell.key());
            if (!next.equals(zoom)) {
                zoomTo(next);
                focus.group(cell.kind() == HeatMap.Kind.SECTOR ? GroupLevel.SECTOR : GroupLevel.INDUSTRY, cell.key());
            }
            return;
        }
        layout.tileAt(x, y).ifPresent(box -> select(box.cell()));
    }

    private void select(HeatMap.Cell cell) {
        switch (cell.kind()) {
            case STOCK -> focus.stock(cell.key(), GroupLevel.INDUSTRY, HeatMap.NO_INDUSTRY.equals(cell.industry()) ? null : cell.industry());
            case INDUSTRY -> focus.group(GroupLevel.INDUSTRY, cell.key());
            case SECTOR -> focus.group(GroupLevel.SECTOR, cell.key());
        }
    }

    void zoomTo(Zoom next) {
        zoom = next;
        relayout();
    }

    Zoom zoom() {
        return zoom;
    }

    HeatMapLayout placed() {
        return layout;
    }

    HeatMap map() {
        return map;
    }

    /** The symbol the map marks as selected: the focused stock when it has a tile. */
    Optional<String> selectedOnMap() {
        return map.stock(focus.state().symbol()).map(HeatMap.Cell::key);
    }

    /** The symbol selected in the table view. */
    Optional<String> selectedInTable() {
        return Optional.ofNullable(table.getSelectionModel().getSelectedItem()).map(HeatMap.Cell::key);
    }

    private void followFocus() {
        updating = true;
        try {
            Optional<HeatMap.Cell> cell = map.stock(focus.state().symbol());
            if (cell.isEmpty() && focus.state().symbol() == null && focus.state().group() != null && map.aggregatesOnly()) {
                cell = map.leaves().stream().filter(leaf -> leaf.key().equalsIgnoreCase(focus.state().group())).findFirst();
            }
            if (cell.isPresent()) {
                table.getSelectionModel().select(cell.get());
                if (table.isVisible()) table.scrollTo(cell.get());
            } else {
                table.getSelectionModel().clearSelection();
            }
        } finally {
            updating = false;
        }
        draw();
    }

    /**
     * The tiles of the map for an advisor: the sector and industry frames with their return, then the stocks,
     * largest first, as the map lays them out. Showing a tile only frames it; the user's selection stays.
     */
    demo.ui.fx.present.Presentable presentation() {
        return new demo.ui.fx.present.Presentable() {
            /** A map of a whole index has hundreds of tiles; the largest carry the picture. */
            private static final int MOST = 150;

            @Override public String heading() {
                return "Kacheln der Marktkarte, Rendite " + focus.state().period().label()
                        + " (Fläche nach Marktkapitalisierung, die größten zuerst)";
            }

            @Override public List<Item> items() {
                List<Item> items = new java.util.ArrayList<>();
                if (layout == null || map.isEmpty() || !canvasHost.isVisible()) return items;
                for (Box box : layout.boxes()) {
                    if (box.frame() && box.caption().area() > 0) items.add(new Item(id(box), one(box)));
                }
                List<Box> tiles = new java.util.ArrayList<>(layout.boxes().stream().filter(box -> !box.frame()).toList());
                tiles.sort(java.util.Comparator.comparingDouble((Box box) -> box.bounds().area()).reversed());
                for (Box box : tiles.subList(0, Math.min(MOST, tiles.size()))) items.add(new Item(id(box), one(box)));
                return items;
            }

            @Override public Optional<Spot> show(String id) {
                if (layout == null || layout.boxes().stream().noneMatch(box -> id(box).equals(id))) return Optional.empty();
                // Looked up anew every frame: the map is laid out again when the window changes its size.
                return Optional.of(new Spot(canvas, () -> layout == null ? null : layout.boxes().stream()
                        .filter(box -> id(box).equals(id)).findFirst().map(box -> {
                            Rect r = box.bounds();
                            return (javafx.geometry.Bounds) new javafx.geometry.BoundingBox(r.x(), r.y(), r.width(), r.height());
                        }).orElse(null)));
            }

            @Override public void release() {
            }

            private String id(Box box) {
                return (box.frame() ? box.cell().kind().name().toLowerCase(Locale.ROOT) + ":" : "") + box.cell().key();
            }

            private String one(Box box) {
                HeatMap.Cell cell = box.cell();
                if (box.frame()) {
                    return (cell.kind() == HeatMap.Kind.SECTOR ? "Sektor " : "Branche ") + cell.label() + " · "
                            + (cell.missingReturn() ? "Rendite fehlt" : SectorText.percent(cell.returnPercent()));
                }
                return hoverText(cell).replace("\n", " · ");
            }
        };
    }

    private void hover(double x, double y) {
        Optional<Box> box = layout == null ? Optional.empty() : layout.tileAt(x, y);
        if (box.isEmpty()) {
            hover.setVisible(false);
            return;
        }
        hover.setText(hoverText(box.get().cell()));
        hover.setVisible(true);
        hover.autosize();
        double left = Math.min(x + 14, Math.max(0, canvas.getWidth() - hover.getWidth() - 4));
        double top = y + 18 + hover.getHeight() > canvas.getHeight() ? Math.max(0, y - hover.getHeight() - 8) : y + 18;
        hover.relocate(left, top);
    }

    /** Name, return, gap to the industry, next event and data time, as shown on hovering. */
    String hoverText(HeatMap.Cell cell) {
        StringBuilder text = new StringBuilder(cell.label());
        if (!cell.name().equals(cell.label())) text.append(" · ").append(cell.name());
        text.append('\n').append(cell.kind() == HeatMap.Kind.STOCK ? cell.industry() : cell.sector());
        text.append('\n').append("Rendite ").append(focus.state().period().label()).append(": ").append(SectorText.percent(cell.returnPercent()));
        if (cell.missingReturn()) text.append(" (fehlt, nicht 0 %)");
        if (cell.kind() == HeatMap.Kind.STOCK) {
            text.append('\n').append("Abstand zur Branche: ").append(cell.gap().points().map(SectorText::points)
                    .orElse("kein Vergleich (" + cell.gap().reason() + ")"));
            text.append('\n').append("Nächstes Ereignis: ").append(cell.event() == null ? "keines bekannt" : eventText(cell.event()));
            if (cell.hit()) text.append('\n').append("Screener-Treffer");
        }
        model.data().board().ifPresent(board -> text.append('\n').append("Stand ").append(BoardPanel.STAMP.format(board.asOf())));
        return text.toString();
    }

    private static String eventText(UpcomingEvents.Event event) {
        if (event == null) return "";
        return DAY.format(event.date()) + " " + event.label() + (event.timing().isEmpty() ? "" : ", " + event.timing());
    }

    // ---------------------------------------------------------------------------------- drawing

    private void buildLegend() {
        legend.getChildren().clear();
        legend.setAlignment(Pos.CENTER_LEFT);
        ColorScale scale = ColorScale.of(palette, map.period());
        for (ColorScale.Step step : scale.legend()) {
            Label label = new Label(SectorText.percent(BigDecimal.valueOf(step.percent())).replace(",00", ""));
            label.getStyleClass().add("map-legend");
            label.setStyle("-fx-background-color: " + css(step.color()) + ";");
            legend.getChildren().add(label);
        }
        Label missing = new Label("k. A.");
        missing.getStyleClass().addAll("map-legend", "map-legend-missing");
        missing.setStyle("-fx-background-color: " + css(ColorScale.MISSING) + ";");
        legend.getChildren().add(missing);
    }

    private void draw() {
        GraphicsContext g = canvas.getGraphicsContext2D();
        double width = canvas.getWidth();
        double height = canvas.getHeight();
        // The map has its own dark ground in every theme; its colours carry meaning and must not shift.
        g.setFill(Color.web("#1b1e23"));
        g.fillRect(0, 0, width, height);
        if (layout == null || map.isEmpty()) return;
        ColorScale scale = ColorScale.of(palette, map.period());
        String selected = focus.state().symbol();
        String selectedGroup = focus.state().symbol() == null ? focus.state().group() : null;
        for (Box box : layout.boxes()) {
            Rect r = box.bounds();
            HeatMap.Cell cell = box.cell();
            if (box.frame()) {
                if (box.caption().area() > 0) {
                    Rect c = box.caption();
                    g.setFill(cell.kind() == HeatMap.Kind.SECTOR ? Color.web("#14161a") : Color.web("#22262d"));
                    g.fillRect(c.x(), c.y(), c.width(), c.height());
                    g.setFill(Color.web("#e3e7ed"));
                    g.setFont(Font.font("System", cell.kind() == HeatMap.Kind.SECTOR ? FontWeight.BOLD : FontWeight.NORMAL, 10.5));
                    g.setTextAlign(TextAlignment.LEFT);
                    g.setTextBaseline(VPos.CENTER);
                    String text = cell.label() + (cell.returnPercent() == null ? "" : "  " + SectorText.percent(cell.returnPercent()));
                    g.fillText(fit(text, g.getFont(), c.width() - 8), c.x() + 4, c.y() + c.height() / 2);
                }
                continue;
            }
            double x = r.x() + 0.5;
            double y = r.y() + 0.5;
            double w = Math.max(0, r.width() - 1);
            double h = Math.max(0, r.height() - 1);
            g.setFill(color(scale.color(cell.returnPercent())));
            g.fillRect(x, y, w, h);
            if (cell.missingReturn()) hatch(g, x, y, w, h);
            drawLabel(g, cell, x, y, w, h);
            if (cell.event() != null && w > 16 && h > 16) calendarMark(g, x + w - 12, y + 3);
            if (cell.hit()) {
                g.setStroke(Color.web("#ffd23f"));
                g.setLineWidth(2);
                g.strokeRect(x + 1, y + 1, Math.max(0, w - 2), Math.max(0, h - 2));
            }
            boolean isSelected = selected != null && cell.symbols().stream().anyMatch(selected::equalsIgnoreCase)
                    || selectedGroup != null && cell.kind() != HeatMap.Kind.STOCK && cell.key().equalsIgnoreCase(selectedGroup);
            if (isSelected) {
                g.setStroke(Color.WHITE);
                g.setLineWidth(3);
                g.strokeRect(x + 1.5, y + 1.5, Math.max(0, w - 3), Math.max(0, h - 3));
                g.setStroke(Color.BLACK);
                g.setLineWidth(1);
                g.strokeRect(x + 3.5, y + 3.5, Math.max(0, w - 7), Math.max(0, h - 7));
            }
        }
    }

    private static void drawLabel(GraphicsContext g, HeatMap.Cell cell, double x, double y, double w, double h) {
        if (w < 26 || h < 14) return;
        double size = Math.max(9, Math.min(20, Math.min(w / 4.2, h / 2.6)));
        g.setFill(Color.WHITE);
        g.setTextAlign(TextAlignment.CENTER);
        g.setTextBaseline(VPos.CENTER);
        Font bold = Font.font("System", FontWeight.BOLD, size);
        g.setFont(bold);
        String name = cell.kind() == HeatMap.Kind.STOCK ? cell.symbols().getFirst() : cell.label();
        boolean twoLines = h > size * 2.6;
        g.fillText(fit(name, bold, w - 6), x + w / 2, y + h / 2 - (twoLines ? size * 0.55 : 0));
        if (twoLines) {
            Font small = Font.font("System", FontWeight.NORMAL, Math.max(8.5, size * 0.72));
            g.setFont(small);
            g.fillText(fit(SectorText.percent(cell.returnPercent()), small, w - 6), x + w / 2, y + h / 2 + size * 0.6);
        }
    }

    /** Diagonal lines over a tile without a return. */
    private static void hatch(GraphicsContext g, double x, double y, double w, double h) {
        g.save();
        g.beginPath();
        g.rect(x, y, w, h);
        g.clip();
        g.setStroke(Color.color(1, 1, 1, 0.28));
        g.setLineWidth(1);
        for (double offset = -h; offset < w; offset += 7) g.strokeLine(x + offset, y + h, x + offset + h, y);
        g.restore();
    }

    /** A small calendar sheet: results or another event are coming up. */
    private static void calendarMark(GraphicsContext g, double x, double y) {
        g.setFill(Color.WHITE);
        g.fillRect(x, y + 1, 9, 8);
        g.setFill(Color.web("#1b1e23"));
        g.fillRect(x, y + 1, 9, 2.5);
        g.fillRect(x + 2, y + 5, 2, 2);
        g.fillRect(x + 5, y + 5, 2, 2);
    }

    private static String fit(String text, Font font, double width) {
        if (width <= 0) return "";
        Text probe = new Text(text);
        probe.setFont(font);
        if (probe.getLayoutBounds().getWidth() <= width) return text;
        String cut = text;
        while (cut.length() > 1) {
            cut = cut.substring(0, cut.length() - 1);
            probe.setText(cut + "…");
            if (probe.getLayoutBounds().getWidth() <= width) return cut + "…";
        }
        return "";
    }

    private static Color color(int rgb) {
        return Color.rgb(rgb >> 16 & 0xFF, rgb >> 8 & 0xFF, rgb & 0xFF);
    }

    private static String css(int rgb) {
        return String.format("#%06x", rgb);
    }

    void close() {
        modelEvents.close();
        focusEvents.close();
    }
}
