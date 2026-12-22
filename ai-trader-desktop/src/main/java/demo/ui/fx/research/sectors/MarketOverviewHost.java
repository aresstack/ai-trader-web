package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.adapter.demo.research.sectors.DemoSectorBoard;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.sectors.MarketFocus;
import com.aresstack.aitrader.application.research.sectors.MarketUniverse;
import com.aresstack.aitrader.application.research.sectors.SectorBoards;
import com.aresstack.aitrader.domain.research.sectors.ReturnPeriod;
import com.aresstack.aitrader.domain.research.sectors.SectorBoard;
import demo.ui.fx.informer.IndexBrowserView;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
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
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The market overview: one window that switches between the index browser, the sector
 * comparison, the market map, the event calendar and the screener. Universe, period and the
 * selected group and stock belong to the window, not to one view, so they survive every switch.
 * Each view is created on first use and on its own: one that cannot be created shows a hint in
 * its place while the others, and everything outside this window, keep working.
 */
public final class MarketOverviewHost extends BorderPane implements AutoCloseable {
    static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault());

    /** The switchable views, in the order of the switch. */
    public enum Section {
        INDEXES("Indizes"), SECTORS("Branchen"), MAP("Karte"), CALENDAR("Kalender"), SCREENER("Screener");

        private final String label;

        Section(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        /** Views that show the shared sector board and therefore the shared bar and detail area. */
        boolean board() {
            return this == SECTORS || this == MAP;
        }
    }

    /** Where the views that other packages own come from; a supplier may return empty or throw. */
    public record Sources(Supplier<Optional<MarketSection>> indexes, Supplier<Optional<MarketSection>> calendar,
                          Supplier<Optional<MarketSection>> screener) { }

    private final DesktopContext context;
    private final MarketDesk desk;
    private final MarketFocus focus = new MarketFocus();
    private final MarketModel model;
    private final Sources sources;
    private final Map<Section, MarketSection> sections = new EnumMap<>(Section.class);
    private final ToggleGroup switcher = new ToggleGroup();
    private final StackPane stack = new StackPane();
    private final SplitPane split = new SplitPane();
    private final StockDetailPane detail;
    private final VBox emptyState = new VBox(8);
    private final Label emptyText = new Label();
    private final FlowPane sharedBar = new FlowPane(6, 4);
    private final CompactComboBox<MarketUniverse> universeChoice = new CompactComboBox<>(MarketUniverse::label);
    private final ToggleGroup periods = new ToggleGroup();
    private final ProgressIndicator busy = new ProgressIndicator();
    private final Label notice = new Label();
    private final Label status = new Label();
    private final Button clearImport = new Button("Import verwerfen");
    private final Subscription modelEvents;
    private final Subscription focusEvents;
    private Section current = Section.INDEXES;
    private boolean detailDismissed;

    public MarketOverviewHost(DesktopContext context, FxWorkspace workspace) {
        this(context, workspace, MarketDesk.of(context), new Sources(
                () -> {
                    IndexBrowserView view = new IndexBrowserView(context, workspace);
                    return Optional.of(MarketSection.of(view, view::close));
                },
                () -> MarketSeams.calendar(context, workspace, null),
                () -> MarketSeams.screener(context, workspace, null)));
    }

    public MarketOverviewHost(DesktopContext context, FxWorkspace workspace, MarketDesk desk, Sources sources) {
        this.context = context;
        this.desk = desk;
        this.sources = sources;
        this.model = new MarketModel(desk, focus);
        getStyleClass().add("market-host");
        getStylesheets().add(MarketOverviewHost.class.getResource("/demo/ui/fx/market/market.css").toExternalForm());

        HBox switchBar = new HBox(4);
        switchBar.getStyleClass().addAll("market-modes", "market-switch");
        switchBar.setPadding(new Insets(4, 6, 4, 6));
        for (Section section : Section.values()) {
            ToggleButton button = new ToggleButton(section.label());
            button.setId("market-section-" + section.name().toLowerCase(Locale.ROOT));
            button.getStyleClass().add("pill");
            button.setToggleGroup(switcher);
            button.setUserData(section);
            button.setMaxWidth(Double.MAX_VALUE);
            button.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
            HBox.setHgrow(button, Priority.ALWAYS);
            button.setSelected(section == current);
            switchBar.getChildren().add(button);
        }
        switcher.selectedToggleProperty().addListener((observable, old, toggle) -> {
            if (toggle == null) {
                old.setSelected(true);
                return;
            }
            show((Section) toggle.getUserData());
        });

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
        refresh.setOnAction(event -> model.load());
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
        sharedBar.setId("market-shared-bar");
        sharedBar.setAlignment(Pos.CENTER_LEFT);
        sharedBar.setPadding(new Insets(0, 6, 4, 6));
        sharedBar.getChildren().addAll(universeChoice, periodBar, refresh, busy, importTable, clearImport);
        notice.getStyleClass().add("market-banner");
        notice.setId("market-notice");
        notice.setWrapText(true);
        notice.setMaxWidth(Double.MAX_VALUE);
        notice.setPadding(new Insets(3, 6, 3, 6));
        setTop(new VBox(switchBar, sharedBar, notice));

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
        example.setOnAction(event -> universeChoice.setValue(DemoSectorBoard.UNIVERSE));
        emptyState.getChildren().addAll(emptyText, new HBox(8, emptyImport, example) {{ setAlignment(Pos.CENTER); }});

        detail = new StockDetailPane(context, workspace, model, () -> select(Section.SECTORS), () -> {
            detailDismissed = true;
            updateDetail();
        });
        split.setOrientation(Orientation.VERTICAL);
        split.getItems().add(stack);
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
        show(current);
    }

    /** Switch to a view, as a click on the switch does. */
    public void select(Section section) {
        switcher.getToggles().stream().filter(toggle -> toggle.getUserData() == section).findFirst()
                .ifPresent(toggle -> toggle.setSelected(true));
    }

    public Section section() {
        return current;
    }

    public MarketFocus focus() {
        return focus;
    }

    /** The created view of a section, null before its first use. */
    MarketSection view(Section section) {
        return sections.get(section);
    }

    private void show(Section section) {
        current = section;
        MarketSection shown = sections.computeIfAbsent(section, this::create);
        if (!stack.getChildren().contains(shown.node())) stack.getChildren().add(shown.node());
        if (!stack.getChildren().contains(emptyState)) stack.getChildren().add(emptyState);
        for (Node child : stack.getChildren()) child.setVisible(child == shown.node());
        sharedBar.setVisible(section.board());
        sharedBar.setManaged(section.board());
        status.setVisible(section.board());
        status.setManaged(section.board());
        try {
            shown.shown();
        } catch (RuntimeException | LinkageError failure) {
            sections.put(section, unavailable(section, failure));
            show(section);
            return;
        }
        refreshChrome();
    }

    /** Create one view; whatever goes wrong stays inside this one view. */
    private MarketSection create(Section section) {
        try {
            Optional<MarketSection> created = switch (section) {
                case INDEXES -> sources.indexes().get();
                case SECTORS -> Optional.of(new SectorCompareView(model));
                case MAP -> Optional.of(new HeatMapView(model));
                case CALENDAR -> sources.calendar().get();
                case SCREENER -> sources.screener().get();
            };
            return created.orElseGet(() -> hint(section, switch (section) {
                case CALENDAR -> "Der Ereigniskalender ist in dieser Version noch nicht eingebunden.";
                case SCREENER -> "Der Screener ist in dieser Version noch nicht eingebunden.";
                default -> section.label() + " ist in dieser Umgebung nicht verfügbar.";
            }));
        } catch (RuntimeException | LinkageError failure) {
            return unavailable(section, failure);
        }
    }

    private static MarketSection unavailable(Section section, Throwable failure) {
        String reason = failure.getMessage() == null || failure.getMessage().isBlank() ? failure.getClass().getSimpleName() : failure.getMessage();
        return hint(section, section.label() + " ist gerade nicht verfügbar: " + reason
                + "\nDie übrigen Ansichten und alle anderen Fenster funktionieren weiter.");
    }

    private static MarketSection hint(Section section, String text) {
        Label label = new Label(text);
        label.setId("market-section-hint-" + section.name().toLowerCase(Locale.ROOT));
        label.getStyleClass().add("placeholder");
        label.setWrapText(true);
        label.setMaxWidth(420);
        StackPane pane = new StackPane(label);
        pane.setPadding(new Insets(16));
        return MarketSection.of(pane, () -> { });
    }

    /** Bar, notice, empty state, detail area and status line for the current view and data. */
    private void refreshChrome() {
        MarketModel.Data data = model.data();
        MarketFocus.State state = focus.state();
        if (!state.universe().equals(universeChoice.getValue())) universeChoice.setValue(state.universe());
        periods.getToggles().stream().filter(toggle -> toggle.getUserData() == state.period()).findFirst()
                .ifPresent(toggle -> toggle.setSelected(true));
        busy.setVisible(model.loading());
        boolean imported = desk.hasImport(state.universe());
        clearImport.setVisible(imported);
        clearImport.setManaged(imported);

        Optional<SectorBoard> board = data.board();
        boolean boardSection = current.board();
        boolean empty = boardSection && board.isEmpty();
        emptyState.setVisible(empty);
        if (empty) {
            MarketSection shown = sections.get(current);
            if (shown != null) shown.node().setVisible(false);
            emptyText.setText(model.loading() ? state.universe().label() + " wird geladen …"
                    : data.view().warning() + "\n\nBranchenvergleich und Marktkarte brauchen Renditen und Marktkapitalisierung je Aktie. "
                    + (desk.hasLiveSource() ? "Solange die automatische Quelle nicht antwortet" : "Bis die automatische Quelle angebunden ist")
                    + ", kannst du eine kopierte oder exportierte Tabelle importieren "
                    + "oder dir die Ansichten mit frei erfundenen Beispieldaten ansehen.");
        } else if (boardSection) {
            MarketSection shown = sections.get(current);
            if (shown != null) shown.node().setVisible(true);
        }
        String text = "";
        if (boardSection && board.isPresent()) {
            if (board.get().synthetic()) text = "Beispieldaten: frei erfundene Unternehmen und Zahlen, keine Marktdaten.";
            if (data.view().state() == SectorBoards.State.KEPT && data.view().warning() != null && !model.loading()) {
                text = (text.isEmpty() ? "" : text + " ") + data.view().warning();
            }
        }
        notice.setText(text);
        notice.setVisible(!text.isEmpty());
        notice.setManaged(!text.isEmpty());
        status.setText(board.map(value -> "Quelle: " + value.source() + " · Klassifikation: " + value.classification()
                + " · Universum: " + value.universeLabel() + " · Stand " + STAMP.format(value.asOf())).orElse(""));
        updateDetail();
    }

    private void updateDetail() {
        boolean wanted = current.board() && !detailDismissed && focus.state().symbol() != null && detail.show();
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

    @Override public void close() {
        modelEvents.close();
        focusEvents.close();
        model.close();
        detail.close();
        for (MarketSection section : sections.values()) {
            try {
                section.close();
            } catch (RuntimeException ignored) {
                // Closing is best effort.
            }
        }
    }
}
