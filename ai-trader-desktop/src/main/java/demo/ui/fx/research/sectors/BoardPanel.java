package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.adapter.demo.research.sectors.DemoSectorBoard;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.sectors.MarketFocus;
import com.aresstack.aitrader.application.research.sectors.MarketUniverse;
import com.aresstack.aitrader.application.research.sectors.SectorBoards;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.research.sectors.ReturnPeriod;
import com.aresstack.aitrader.domain.research.sectors.SectorBoard;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.SplitPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;

/**
 * The window of the sector comparison ({@link PanelKind#SECTORS}) or of the market map
 * ({@link PanelKind#MARKET_MAP}), also shown as a tab of the market overview. Both kinds share
 * the bar for universe and period, the explanation when there is no data, the detail area of the
 * selected stock and the status line; universe, period and selection live in the shared focus, so
 * they survive a switch between tabs and windows. A source that fails shows its reason here and
 * touches nothing else.
 */
public final class BoardPanel extends BorderPane implements WorkspacePanel {
    static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault());

    private final PanelKind kind;
    private final MarketDesk desk;
    private final MarketFocus focus;
    private final MarketModel model;
    private final ReadOnlyStringWrapper title;
    private final SectorCompareView sectors;
    private final HeatMapView map;
    private final Node content;
    private final SplitPane split = new SplitPane();
    private final StockDetailPane detail;
    private final VBox emptyState = new VBox(8);
    private final Label emptyText = new Label();
    private final CompactComboBox<MarketUniverse> universeChoice = new CompactComboBox<>(MarketUniverse::label);
    private final ToggleGroup periods = new ToggleGroup();
    private final ProgressIndicator busy = new ProgressIndicator();
    private final Label notice = new Label();
    private final Label status = new Label();
    private final Button clearImport = new Button("Import verwerfen");
    private final Subscription modelEvents;
    private final Subscription focusEvents;
    private boolean detailDismissed;

    /**
     * @param showSectors opens the sector comparison from the detail area of the map; null when there is no way to
     */
    public BoardPanel(PanelKind kind, DesktopContext context, FxWorkspace workspace, MarketModel model, Runnable showSectors) {
        this.kind = kind;
        this.model = model;
        this.desk = model.desk();
        this.focus = model.focus();
        this.title = new ReadOnlyStringWrapper(kind.label());
        getStyleClass().add("market-board");
        setId("market-board-" + kind.id());

        universeChoice.setId("market-universe");
        universeChoice.getItems().setAll(desk.universes());
        universeChoice.setValue(focus.state().universe());
        universeChoice.setTooltip(new Tooltip("Aktienuniversum"));
        universeChoice.valueProperty().addListener((observable, old, value) -> {
            if (value != null) focus.universe(value);
        });
        HBox periodBar = new HBox(2);
        periodBar.getStyleClass().add("market-modes");
        for (ReturnPeriod period : ReturnPeriod.values()) {
            ToggleButton button = new ToggleButton(period.label());
            button.setId("market-period-" + period.name().toLowerCase(Locale.ROOT));
            button.getStyleClass().add("pill");
            button.setToggleGroup(periods);
            button.setUserData(period);
            button.setSelected(period == focus.state().period());
            periodBar.getChildren().add(button);
        }
        periods.selectedToggleProperty().addListener((observable, old, toggle) -> {
            if (toggle == null) {
                old.setSelected(true);
                return;
            }
            focus.period((ReturnPeriod) toggle.getUserData());
        });
        IconButton refresh = new IconButton(Icons.REFRESH, "Jetzt neu lesen");
        refresh.setId("market-board-refresh");
        AdvisorMay.press(refresh).setOnAction(event -> model.load());
        Button importTable = new Button("Tabelle importieren …");
        importTable.setId("market-import");
        importTable.getStyleClass().add("link-button");
        importTable.setOnAction(event -> importTable());
        clearImport.setId("market-import-clear");
        clearImport.getStyleClass().add("link-button");
        clearImport.setOnAction(event -> {
            desk.clearImport(focus.state().universe());
            model.load();
        });
        busy.setPrefSize(14, 14);
        busy.setMaxSize(14, 14);
        FlowPane bar = new FlowPane(6, 4, universeChoice, periodBar, refresh, busy, importTable, clearImport);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(4, 6, 4, 6));
        notice.getStyleClass().add("market-banner");
        notice.setId("market-notice");
        notice.setWrapText(true);
        notice.setMaxWidth(Double.MAX_VALUE);
        notice.setPadding(new Insets(3, 6, 3, 6));
        setTop(new VBox(bar, notice));

        emptyState.setId("market-empty");
        emptyState.getStyleClass().add("market-empty");
        emptyState.setAlignment(Pos.CENTER);
        emptyState.setPadding(new Insets(16));
        emptyText.setId("market-empty-text");
        emptyText.setWrapText(true);
        emptyText.setMaxWidth(420);
        emptyText.setAlignment(Pos.CENTER);
        Button emptyImport = new Button("Tabelle importieren …");
        emptyImport.setOnAction(event -> importTable());
        Button example = new Button("Beispieldaten ansehen");
        example.setId("market-example");
        AdvisorMay.press(example).setOnAction(event -> focus.universe(DemoSectorBoard.UNIVERSE));
        HBox emptyActions = new HBox(8, emptyImport, example);
        emptyActions.setAlignment(Pos.CENTER);
        emptyState.getChildren().addAll(emptyText, emptyActions);

        if (kind == PanelKind.MARKET_MAP) {
            sectors = null;
            map = new HeatMapView(model);
            content = map;
        } else {
            map = null;
            sectors = new SectorCompareView(model);
            content = sectors;
        }
        detail = new StockDetailPane(context, workspace, model, () -> {
            // The industry of the selected stock becomes the selection; from the map the sector comparison opens on it.
            String symbol = focus.state().symbol();
            model.data().board().flatMap(board -> board.stock(symbol)).map(stock -> stock.industry()).ifPresent(industry ->
                    focus.group(com.aresstack.aitrader.domain.research.sectors.GroupLevel.INDUSTRY, industry));
            if (kind == PanelKind.MARKET_MAP && showSectors != null) showSectors.run();
        }, () -> {
            detailDismissed = true;
            updateDetail();
        });
        split.setOrientation(Orientation.VERTICAL);
        split.getItems().add(new StackPane(content, emptyState));
        setCenter(split);
        status.getStyleClass().add("panel-status");
        status.setId("market-board-status");
        status.setMaxWidth(Double.MAX_VALUE);
        setBottom(status);

        modelEvents = model.observe(this::refreshChrome);
        focusEvents = focus.observe(state -> {
            detailDismissed = false;
            refreshChrome();
        });
        // A tab is built when it is first shown, and a window when it opens: load without a click.
        model.ensureLoaded();
        refreshChrome();
        visibleProperty().addListener((observable, was, visible) -> {
            if (visible) shown();
        });
    }

    private void shown() {
        if (map != null) map.shown();
        if (sectors != null) sectors.shown();
        refreshChrome();
    }

    public PanelKind kind() {
        return kind;
    }

    @Override public demo.ui.fx.present.Presentable presentable() {
        return map == null ? null : map.presentation();
    }

    HeatMapView map() {
        return map;
    }

    SectorCompareView sectors() {
        return sectors;
    }

    /** Bar, notice, empty state, detail area and status line for the current data. */
    private void refreshChrome() {
        MarketModel.Data data = model.data();
        MarketFocus.State state = focus.state();
        if (universeChoice.getItems().stream().noneMatch(state.universe()::equals)) universeChoice.getItems().add(state.universe());
        if (!state.universe().equals(universeChoice.getValue())) universeChoice.setValue(state.universe());
        periods.getToggles().stream().filter(toggle -> toggle.getUserData() == state.period()).findFirst()
                .ifPresent(toggle -> toggle.setSelected(true));
        busy.setVisible(model.loading());
        boolean imported = desk.hasImport(state.universe());
        clearImport.setVisible(imported);
        clearImport.setManaged(imported);

        Optional<SectorBoard> board = data.board();
        emptyState.setVisible(board.isEmpty());
        content.setVisible(board.isPresent());
        if (board.isEmpty()) {
            emptyText.setText(model.loading() ? state.universe().label() + " wird geladen …"
                    : data.view().warning() + "\n\nBranchenvergleich und Marktkarte brauchen Renditen und Marktkapitalisierung je Aktie. "
                    + (desk.hasLiveSource() ? "Solange die automatische Quelle nicht antwortet" : "Bis die automatische Quelle angebunden ist")
                    + ", kannst du eine kopierte oder exportierte Tabelle importieren "
                    + "oder dir die Ansichten mit frei erfundenen Beispieldaten ansehen.");
        }
        String text = "";
        if (board.isPresent()) {
            if (board.get().synthetic()) text = "Beispieldaten: frei erfundene Unternehmen und Zahlen, keine Marktdaten.";
            if (data.view().state() == SectorBoards.State.KEPT && data.view().warning() != null && !model.loading()) {
                text = (text.isEmpty() ? "" : text + " ") + data.view().warning();
            }
        }
        notice.setText(text);
        notice.setVisible(!text.isEmpty());
        notice.setManaged(!text.isEmpty());
        status.setText(board.map(value -> "Quelle: " + value.source() + " · Klassifikation: " + value.classification()
                + " · Universum: " + value.universeLabel() + " · Stand " + STAMP.format(value.asOf())
                + (model.pending() > 0 ? " · " + model.pending() + " Mitglieder werden noch gelesen" : "")).orElse(""));
        updateDetail();
    }

    private void updateDetail() {
        boolean wanted = !detailDismissed && focus.state().symbol() != null && detail.show();
        boolean present = split.getItems().contains(detail);
        if (wanted && !present) {
            split.getItems().add(detail);
            split.setDividerPositions(0.62);
        } else if (!wanted && present) {
            split.getItems().remove(detail);
        }
    }

    private void importTable() {
        TableImportDialog.show(getScene() == null ? null : getScene().getWindow(), focus.state().universe(), desk.clock()).ifPresent(result -> {
            try {
                desk.importBoard(result.board());
                model.load();
            } catch (RuntimeException failure) {
                notice.setText(failure.getMessage());
                notice.setVisible(true);
                notice.setManaged(true);
            }
        });
    }

    // ------------------------------------------------------------------------- WorkspacePanel

    @Override public Node node() {
        return this;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public boolean needsInstrument() {
        return false;
    }

    @Override public void refresh() {
        model.load();
    }

    @Override public void apply(PanelState state) {
    }

    /** The windows show a whole universe; the instrument selected elsewhere does not narrow them. */
    @Override public void selectionChanged(Selection selection) {
    }

    @Override public void close() {
        modelEvents.close();
        focusEvents.close();
        detail.close();
        if (map != null) map.close();
        if (sectors != null) sectors.close();
    }
}
