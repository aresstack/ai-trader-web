package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.analysis.research.sectors.Period;
import com.aresstack.aitrader.analysis.research.sectors.SectorTree;
import com.aresstack.aitrader.analysis.research.sectors.SectorTree.Level;
import com.aresstack.aitrader.analysis.research.sectors.map.ColorScale;
import com.aresstack.aitrader.analysis.research.sectors.map.HeatMap;
import com.aresstack.aitrader.analysis.research.sectors.map.HeatMapLayout.Box;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelKind;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.research.screener.FocusedShare;
import demo.ui.fx.research.screener.MarketChoice;
import demo.ui.fx.research.screener.StockInstruments;
import demo.ui.fx.research.screener.ViewMemory;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.FitRow;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.TooltipDelay;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.WindowEvent;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * A market as a map: every company a tile, as large as it is worth and coloured by what its price did. A tile under the
 * mouse shows its small chart, a click opens the large one; a click on the name of a sector fills the window with it.
 */
final class MapView extends BorderPane implements AutoCloseable {
    private static final String PERIOD = "map-period", SIZE = "map-size", ZOOM = "map-zoom", PALETTE = "map-palette";
    /** Long enough to cross the gap between two tiles without the card going away. */
    private static final Duration GRACE = Duration.millis(120);

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final SectorDesk desk;
    private final ViewMemory memory;
    private final ViewMemory.Window own;
    private final MarketChoice choice;
    private final FocusedShare focus;
    private final ChoiceMenu<Period> period = new ChoiceMenu<>("Zeitraum der Veränderung");
    private final ChoiceMenu<HeatMap.Size> size = new ChoiceMenu<>("Wofür die Größe einer Kachel steht");
    private final IconButton back = new IconButton(Icons.ARROW_LEFT, "Zurück zum ganzen Markt");
    private final Label path = new Label();
    private final HBox zoomed = new HBox(2, back, path);
    private final HBox legend = new HBox(5);
    private final MapCanvas canvas = new MapCanvas();
    private final EmptyState empty = new EmptyState(Icons.INDEX, "");
    private final MapPreview preview = new MapPreview();
    private final ContextMenu menu = new ContextMenu(new MenuItem("…"));
    private final PauseTransition opening = new PauseTransition(), closing = new PauseTransition(GRACE);
    private final Subscription requests, theme;

    private HeatMap map;
    /** Key of the sector or industry that fills the window; null for the whole market. */
    private String zoom;
    private String wanted;
    private Box over;
    /** What the open menu belongs to. */
    private Box clicked;
    /** Key of the tile the first of two clicks went to. */
    private String pressed;
    private double mouseX, mouseY;
    private int asked;
    private boolean closed;

    /** @param panelId the window it is shown in, which keeps its own market and choices; null without one */
    MapView(DesktopContext context, FxWorkspace workspace, SectorDesk desk, ViewMemory memory, String panelId) {
        this.context = context;
        this.workspace = workspace;
        this.desk = desk;
        this.memory = memory;
        own = memory.window(panelId);
        zoom = own.own(ZOOM).orElse(null);
        getStyleClass().addAll("market-view", "map-view");
        choice = new MarketChoice(context, workspace, desk.stocks(), own, "map", "Markt, den die Karte zeigt");
        choice.onMarket(() -> {
            zoomTo(null);
            refresh();
        });
        choice.onChange(this::refresh);
        focus = new FocusedShare(context, workspace, canvas::pick);
        canvas.pick(focus.isin());

        for (Period one : Period.values()) period.add(one, one.label());
        period.setId("map-period");
        period.setAccessibleText("Zeitraum");
        period.setWanted(Arrays.stream(Period.values()).filter(one -> one.name().equals(own.get(PERIOD).orElse(""))).findFirst().orElse(Period.DAY));
        period.setOnChosen(chosen -> {
            own.put(PERIOD, chosen.name());
            refresh();
        });
        for (HeatMap.Size one : HeatMap.Size.values()) size.add(one, one.label());
        size.setId("map-size");
        size.setAccessibleText("Größe der Kacheln");
        size.setWanted(Arrays.stream(HeatMap.Size.values()).filter(one -> one.name().equals(own.get(SIZE).orElse(""))).findFirst().orElse(HeatMap.Size.VALUE));
        size.setOnChosen(chosen -> {
            own.put(SIZE, chosen.name());
            refresh();
        });
        back.setId("map-back");
        back.setOnAction(event -> zoomOut());
        path.setId("map-path");
        path.getStyleClass().add("map-path");
        path.setMinWidth(0);
        zoomed.setAlignment(Pos.CENTER_LEFT);
        legend.setAlignment(Pos.CENTER_LEFT);
        legend.setId("map-legend");

        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        FitRow bar = new FitRow(6);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("market-bar");
        bar.setPadding(new Insets(4, 6, 4, 6));
        bar.getChildren().addAll(choice.box(), period, size, zoomed, gap, bar.givesWay(choice.standing(), 6), bar.givesWay(legend, 10));
        setTop(bar);
        StackPane middle = new StackPane(canvas, empty);
        middle.setMinSize(0, 0);
        setCenter(middle);

        canvas.setOnMouseMoved(this::moved);
        canvas.setOnMouseExited(event -> left());
        canvas.setOnMousePressed(event -> {
            canvas.requestFocus();
            hidePreview();
        });
        canvas.setOnMouseClicked(this::clicked);
        canvas.setOnContextMenuRequested(event -> {
            clicked = canvas.at(event.getX(), event.getY()).orElse(null);
            if (clicked != null) menu.show(canvas, event.getScreenX(), event.getScreenY());
            event.consume();
        });
        menu.addEventHandler(WindowEvent.WINDOW_SHOWING, event -> menu.getItems().setAll(clicked == null ? List.of() : actions(clicked)));
        InstrumentActions.attach(context.research(), menu, () -> Optional.ofNullable(clicked).flatMap(box -> box.cell().row().stock())
                .map(share -> StockInstruments.target(share, PanelKind.MARKET_MAP, canvas)));
        opening.setOnFinished(event -> openPreview());
        closing.setOnFinished(event -> preview.hide());
        setOnKeyPressed(event -> {
            boolean back = event.getCode() == KeyCode.ESCAPE || event.getCode() == KeyCode.BACK_SPACE;
            if (back && zoom != null) zoomOut();
            else if (event.getCode() != KeyCode.ENTER || event.getTarget() != canvas || !pickMarked()) return;
            event.consume();
        });
        sceneProperty().addListener((observable, before, scene) -> {
            if (scene == null) hidePreview();
        });
        theme = ThemeManager.get().onChange(changed -> paint());

        showPath();
        choice.waiting(empty);
        requests = desk.follow(panelId, this::look);
        choice.begin(null);
    }

    // ── What is shown ───────────────────────────────────────────

    /** Fills the window with this sector or industry; a share gets its sector around it. */
    void look(SectorDesk.Request request) {
        wanted = request.key();
        if (request.market() != null && !request.market().equals(choice.market())) {
            choice.begin(request.market());
            choice.choose(request.market());
        } else follow();
    }

    private void follow() {
        if (wanted == null || map == null) return;
        SectorTree.Row row = map.tree().find(wanted).orElse(null);
        boolean whole = wanted.isEmpty() || row != null && row.level() == Level.MARKET;
        // While the days are still being read the first shares are there alone: what is asked for comes with the others.
        if (!whole && (row == null || row.level() != Level.STOCK && map.frame(row.key()).isEmpty())) return;
        wanted = null;
        if (whole) zoomTo(null);
        else if (row.level() == Level.STOCK) {
            zoomTo(row.sector().map(Enum::name).orElse(null));
            canvas.mark(row.key());
        } else zoomTo(row.key());
    }

    private void refresh() {
        if (closed) return;
        boolean waiting = choice.waiting(empty);
        MarketFacts facts = choice.facts().orElse(null);
        int number = ++asked;
        if (waiting || facts == null) {
            if (map != null && !map.tree().facts().code().equals(choice.market())) show(null);
            empty.setVisible(map == null);
            return;
        }
        int known = HeatMap.knownValues(facts), all = facts.stocks().size();
        size.setAvailable(HeatMap.Size.VALUE, HeatMap.valuesKnown(facts), HeatMap.Size.VALUE.label(), "erst von " + known + " der " + all + " bekannt");
        size.setAvailable(HeatMap.Size.TURNOVER, HeatMap.turnoverKnown(facts), HeatMap.Size.TURNOVER.label(), "an diesem Handelsplatz nicht bekannt");
        Period during = period.value();
        HeatMap.Size by = size.value();
        CompletableFuture<HeatMap> next = desk.tree(facts).thenApplyAsync(tree -> HeatMap.of(tree, during, by), context.worker());
        next.thenAccept(found -> Platform.runLater(() -> {
            if (!closed && number == asked) show(found);
        }));
    }

    private void show(HeatMap next) {
        map = next;
        empty.setVisible(next == null);
        follow();
        if (zoom != null && next != null && next.frame(zoom).isEmpty()) zoom = null;
        showPath();
        paint();
        // The mouse still rests on the same company, whatever is new about it: its card stays and shows the newer state.
        over = over == null ? null : canvas.box(over.cell().key());
        if (over == null) hidePreview();
        else if (preview.showing()) openPreview();
    }

    private void paint() {
        canvas.show(map, zoom, palette(), ThemeManager.get().dark());
        showLegend();
    }

    private ColorScale.Palette palette() {
        String kept = memory.get(PALETTE).orElse("");
        return Arrays.stream(ColorScale.Palette.values()).filter(one -> one.name().equals(kept)).findFirst().orElse(ColorScale.Palette.RED_GREEN);
    }

    /** What the colours at both ends stand for. */
    private void showLegend() {
        ColorScale scale = ColorScale.of(palette(), period.value(), ThemeManager.get().dark());
        HBox steps = new HBox();
        for (ColorScale.Step step : scale.legend(9)) {
            Region colour = new Region();
            colour.setPrefSize(12, 10);
            colour.setStyle(String.format("-fx-background-color: #%06x;", step.color()));
            steps.getChildren().add(colour);
        }
        steps.setAlignment(Pos.CENTER_LEFT);
        Label low = new Label("−" + Math.round(scale.max()) + " %"), high = new Label("+" + Math.round(scale.max()) + " %");
        for (Label label : List.of(low, high)) {
            label.getStyleClass().add("caption");
            label.setMinWidth(Region.USE_PREF_SIZE);
        }
        legend.getChildren().setAll(low, steps, high);
        Tooltip tip = new Tooltip("Farbe: Veränderung über " + period.value().label() + ". Schraffiert heißt: nicht bekannt.");
        Tooltip.install(legend, tip);
    }

    // ── Zoom ────────────────────────────────────────────────────

    String zoom() {
        return zoom;
    }

    void zoomTo(String key) {
        wanted = null;
        String next = key == null || map != null && map.frame(key).isEmpty() ? null : key;
        if (Objects.equals(next, zoom)) return;
        zoom = next;
        own.keep(ZOOM, next);
        over = null;
        showPath();
        hidePreview();
        paint();
    }

    void zoomOut() {
        zoomTo(zoom == null || zoom.indexOf('/') < 0 ? null : zoom.substring(0, zoom.indexOf('/')));
    }

    private void showPath() {
        SectorTree.Row row = map == null || zoom == null ? null : map.tree().find(zoom).orElse(null);
        zoomed.setVisible(row != null);
        zoomed.setManaged(row != null);
        if (row == null) return;
        SectorTree.Row above = map.tree().parent(row).orElse(null);
        path.setText((above == null ? "" : above.name() + " › ") + row.name());
        back.setTooltipText(above == null ? "Zurück zum ganzen Markt" : "Zurück zu " + above.name());
    }

    // ── Mouse ───────────────────────────────────────────────────

    private void moved(MouseEvent event) {
        mouseX = event.getScreenX();
        mouseY = event.getScreenY();
        Box now = canvas.at(event.getX(), event.getY()).orElse(null);
        canvas.setCursor(now == null ? Cursor.DEFAULT : Cursor.HAND);
        boolean same = now != null && over != null && now.cell().key().equals(over.cell().key());
        over = now;
        if (same) return;
        canvas.hover(now);
        opening.stop();
        if (now == null || now.frame()) {
            if (preview.showing()) closing.playFromStart();
            return;
        }
        closing.stop();
        // Once the card is there it goes along from tile to tile.
        if (preview.showing()) openPreview();
        else {
            opening.setDuration(Duration.millis(Math.max(1, TooltipDelay.get().millis())));
            opening.playFromStart();
        }
    }

    private void left() {
        over = null;
        canvas.hover(null);
        opening.stop();
        if (preview.showing()) closing.playFromStart();
    }

    private void openPreview() {
        if (closed || over == null || over.frame() || map == null || canvas.getScene() == null || menu.isShowing()) return;
        preview.show(canvas, map, over.cell(), mouseX, mouseY);
    }

    private void hidePreview() {
        opening.stop();
        closing.stop();
        preview.hide();
    }

    private void clicked(MouseEvent event) {
        if (event.getButton() == MouseButton.BACK) zoomOut();
        if (event.getButton() != MouseButton.PRIMARY || !event.isStillSincePress()) return;
        canvas.at(event.getX(), event.getY()).ifPresent(box -> {
            String key = box.cell().key();
            boolean again = event.getClickCount() > 1;
            // The first of two clicks may have changed what lies under the mouse.
            if (again && !key.equals(pressed)) return;
            pressed = again || box.frame() ? null : key;
            if (box.frame()) {
                zoomTo(key);
                return;
            }
            // As in a list: one click marks the share and tells about it, two pass it on to the linked windows.
            canvas.mark(key);
            if (again) pickMarked();
            else openPreview();
        });
    }

    private boolean pickMarked() {
        StockFacts share = canvas.marked().orElse(null);
        if (share == null) return false;
        hidePreview();
        StockInstruments.pick(share, workspace);
        return true;
    }

    private List<MenuItem> actions(Box box) {
        List<MenuItem> items = new ArrayList<>();
        if (box.frame()) {
            MenuItem closer = new MenuItem(box.cell().key().equals(zoom) ? "Ganzer Markt" : "Vergrößern");
            closer.setOnAction(event -> zoomTo(box.cell().key().equals(zoom) ? null : box.cell().key()));
            items.add(closer);
        } else {
            MenuItem chart = new MenuItem("Im neuen Chart zeigen");
            chart.setOnAction(event -> box.cell().row().stock().ifPresent(share -> StockInstruments.ownChart(share, workspace)));
            items.add(chart);
        }
        MenuItem sectors = new MenuItem("In den Branchen zeigen");
        sectors.setOnAction(event -> desk.open(PanelKind.SECTORS, new SectorDesk.Request(choice.market(), box.cell().key())));
        items.add(sectors);
        return items;
    }

    /** Entries for the menu of the window. */
    List<MenuItem> options() {
        Menu colours = new Menu("Farben");
        ToggleGroup one = new ToggleGroup();
        for (ColorScale.Palette palette : ColorScale.Palette.values()) {
            RadioMenuItem item = new RadioMenuItem(palette.label());
            item.setToggleGroup(one);
            item.setSelected(palette == palette());
            item.setOnAction(event -> {
                memory.put(PALETTE, palette.name());
                paint();
            });
            colours.getItems().add(item);
        }
        return List.of(colours);
    }

    // ── For the window around it, and tests ─────────────────────

    MapCanvas canvas() {
        return canvas;
    }

    HeatMap map() {
        return map;
    }

    MapPreview preview() {
        return preview;
    }

    MarketChoice choice() {
        return choice;
    }

    ChoiceMenu<Period> period() {
        return period;
    }

    ChoiceMenu<HeatMap.Size> size() {
        return size;
    }

    Node path() {
        return zoomed;
    }

    boolean loading() {
        return map == null || !map.tree().facts().code().equals(choice.market());
    }

    @Override public void close() {
        closed = true;
        hidePreview();
        preview.close();
        requests.close();
        theme.close();
        focus.close();
        choice.close();
    }
}
