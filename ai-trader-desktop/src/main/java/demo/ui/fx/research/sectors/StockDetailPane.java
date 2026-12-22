package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.analysis.research.sectors.Breadth;
import com.aresstack.aitrader.analysis.research.sectors.GroupReference;
import com.aresstack.aitrader.analysis.research.sectors.RelativePerformance.Comparison;
import com.aresstack.aitrader.analysis.research.sectors.SectorComparison;
import com.aresstack.aitrader.analysis.research.sectors.SectorText;
import com.aresstack.aitrader.application.research.sectors.MarketFocus;
import com.aresstack.aitrader.application.research.sectors.UpcomingEvents;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.research.sectors.GroupLevel;
import com.aresstack.aitrader.domain.research.sectors.PeriodReturn;
import com.aresstack.aitrader.domain.research.sectors.SectorBoard;
import com.aresstack.aitrader.domain.research.sectors.SectorStock;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.geometry.HPos;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The detail area shared by sector comparison and market map: the selected stock next to its
 * industry, its sector and the index, the breadth of its industry, the median of the other
 * members, the next known event, and the way on to chart and news. It only reads and opens
 * views; it prepares no order.
 */
final class StockDetailPane extends ScrollPane {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEEE, dd.MM.yyyy", Locale.GERMANY);

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final MarketModel model;
    private final Runnable showIndustry;
    private final Runnable closeDetail;
    private final VBox content = new VBox(6);
    private final Label status = new Label();
    private boolean closed;

    StockDetailPane(DesktopContext context, FxWorkspace workspace, MarketModel model, Runnable showIndustry, Runnable closeDetail) {
        this.context = context;
        this.workspace = workspace;
        this.model = model;
        this.showIndustry = showIndustry;
        this.closeDetail = closeDetail;
        getStyleClass().add("market-detail");
        setId("market-detail");
        setFitToWidth(true);
        setMinHeight(0);
        content.setPadding(new Insets(6, 8, 8, 8));
        setContent(content);
        status.getStyleClass().add("caption");
        status.setId("market-detail-status");
        status.setWrapText(true);
    }

    /** Rebuild for the focused stock; returns false when there is nothing to show. */
    boolean show() {
        return show(model.focus().state().symbol());
    }

    /** Rebuild for a stock of the focused universe; returns false when the board does not hold it. */
    boolean show(String symbol) {
        MarketFocus.State state = model.focus().state();
        Optional<SectorBoard> board = model.data().board();
        Optional<SectorComparison.StockView> view = board.flatMap(value -> SectorComparison.stock(value, symbol, state.period()));
        content.getChildren().clear();
        if (view.isEmpty()) return false;
        SectorComparison.StockView stockView = view.get();
        SectorStock stock = stockView.stock();

        Label title = new Label(stock.symbol() + " · " + stock.name());
        title.getStyleClass().add("market-detail-title");
        title.setId("market-detail-title");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button chart = action("Chart", "market-detail-chart", () -> open(stock, PanelKind.CHART));
        Button news = action("Nachrichten", "market-detail-news", () -> open(stock, PanelKind.NEWS));
        Button company = action("Unternehmen", "market-detail-company", () -> open(stock, PanelKind.COMPANY));
        Button industry = action("Branche zeigen", "market-detail-industry", showIndustry);
        industry.setDisable(stock.industry() == null);
        Button close = action("✕", "market-detail-close", closeDetail);
        HBox header = new HBox(6, title, spacer, chart, news, company, industry, close);
        if (showIndustry == null) header.getChildren().removeAll(chart, news, company, industry, close);
        header.setAlignment(Pos.CENTER_LEFT);

        GridPane grid = new GridPane();
        grid.setId("market-detail-grid");
        grid.setHgap(14);
        grid.setVgap(2);
        for (int i = 0; i < 5; i++) {
            ColumnConstraints column = new ColumnConstraints();
            if (i > 0) column.setHalignment(HPos.RIGHT);
            grid.getColumnConstraints().add(column);
        }
        String benchmark = stockView.benchmarkName() == null ? "Index" : stockView.benchmarkName();
        addRow(grid, 0, "caption", "", "Aktie", "Branche", "Sektor", benchmark);
        addRow(grid, 1, null, "", stock.symbol(), text(stock.industry()), text(stock.sector()), "");
        addRow(grid, 2, "market-detail-number", "Rendite " + state.period().label(), percent(stockView.performance()),
                percent(stockView.industry().value()), percent(stockView.sector().value()), percent(stockView.benchmark()));
        addRow(grid, 3, "market-detail-number", "Abstand der Aktie", "", gap(stockView.vsIndustry()), gap(stockView.vsSector()),
                gap(stockView.vsBenchmark()));
        addRow(grid, 4, "caption", "Herkunft", "", origin(stockView.industry()), origin(stockView.sector()), "");

        content.getChildren().addAll(header, grid);
        for (String reason : reasons(stockView)) content.getChildren().add(line(reason, "market-detail-reason"));
        content.getChildren().add(line(breadthText(stockView.breadth(), stock.industry()), null));
        content.getChildren().add(line(othersText(stockView), null));
        if (stockView.hint() != SectorComparison.NewsHint.NONE) content.getChildren().add(line(stockView.hint().text(), "market-detail-hint"));
        UpcomingEvents.Event event = model.data().events().next(stock.symbol(), model.data().today()).orElse(null);
        content.getChildren().add(line("Nächstes Ereignis: " + (event == null ? "keines bekannt (das heißt nicht: keines geplant)"
                : DAY.format(event.date()) + ", " + event.label() + (event.timing().isEmpty() ? "" : ", " + event.timing())), null));
        if (model.data().hits().contains(stock.symbol())) {
            String profile = model.data().hits().profile();
            content.getChildren().add(line("Screener-Treffer" + (profile.isEmpty() ? "" : " im Profil „" + profile + "“"), null));
        }
        board.ifPresent(value -> content.getChildren().add(line("Quelle " + value.source() + " · Klassifikation " + value.classification()
                + " · Stand " + BoardPanel.STAMP.format(value.asOf())
                + " · Die Abstände beschreiben, sie begründen nichts und sind keine Empfehlung.", "caption")));
        status.setText("");
        content.getChildren().add(status);
        return true;
    }

    private static List<String> reasons(SectorComparison.StockView view) {
        java.util.LinkedHashSet<String> reasons = new java.util.LinkedHashSet<>();
        addReason(reasons, "Branche", view.vsIndustry());
        addReason(reasons, "Sektor", view.vsSector());
        addReason(reasons, "Index", view.vsBenchmark());
        return List.copyOf(reasons);
    }

    private static void addReason(java.util.Set<String> reasons, String name, Comparison comparison) {
        if (comparison.points().isEmpty()) reasons.add("Kein Vergleich mit " + name + ": " + comparison.reason() + ".");
    }

    private static String breadthText(Breadth breadth, String industry) {
        if (industry == null) return "Marktbreite: Die Quelle nennt keine Branche für diese Aktie.";
        return breadth.fallingShare().map(share -> "Marktbreite " + industry + ": " + breadth.falling() + " von " + breadth.comparable()
                        + " vergleichbaren Werten fallen (" + SectorText.share(share) + "), Median " + SectorText.percent(breadth.median())
                        + ", Abdeckung " + breadth.comparable() + " von " + breadth.members() + " Mitgliedern.")
                .orElse("Marktbreite " + industry + ": offen, es liegen keine vergleichbaren Mitgliederdaten vor.");
    }

    private static String othersText(SectorComparison.StockView view) {
        Breadth others = view.others();
        if (others.median() == null) return "Median der übrigen Branchenmitglieder: offen.";
        return "Median der übrigen " + others.comparable() + " Branchenmitglieder (ohne " + view.stock().symbol() + "): "
                + SectorText.percent(others.median()) + view.vsOthersMedian().map(gap -> ", Abstand der Aktie " + SectorText.points(gap)).orElse("")
                + ". Aus den Mitgliedern berechnet, nicht die gelieferte Gruppenrendite.";
    }

    private static String origin(GroupReference reference) {
        return reference.scope().isEmpty() ? reference.origin().label() : reference.origin().label() + ", " + reference.scope();
    }

    private static String percent(PeriodReturn value) {
        return SectorText.percent(value == null ? null : value.percent());
    }

    private static String gap(Comparison comparison) {
        return comparison.points().map(SectorText::points).orElse("–");
    }

    private static String text(String value) {
        return value == null ? "–" : value;
    }

    private static void addRow(GridPane grid, int row, String style, String... cells) {
        for (int column = 0; column < cells.length; column++) {
            Label label = new Label(cells[column]);
            if (column == 0) label.getStyleClass().add("caption");
            else if (style != null) label.getStyleClass().add(style);
            if ("market-detail-number".equals(style) && column > 0) {
                if (cells[column].startsWith("−")) label.getStyleClass().add("market-down");
                if (cells[column].startsWith("+")) label.getStyleClass().add("market-up");
            }
            label.setId("market-detail-" + row + "-" + column);
            grid.add(label, column, row);
        }
    }

    private static Label line(String text, String style) {
        Label label = new Label(text);
        label.setWrapText(true);
        if (style != null) label.getStyleClass().add(style);
        return label;
    }

    private static Button action(String text, String id, Runnable action) {
        Button button = new Button(text);
        button.setId(id);
        button.getStyleClass().add("link-button");
        button.setFocusTraversable(false);
        button.setOnAction(event -> action.run());
        return button;
    }

    /**
     * Find the stock at the broker and open it in a new window. Without an ISIN the name is
     * searched and only a single match is taken: an ambiguous short symbol is never forced onto
     * an instrument.
     */
    private void open(SectorStock stock, PanelKind kind) {
        if (model.data().board().map(SectorBoard::synthetic).orElse(false)) {
            status.setText("Beispieldaten: Diese Aktie ist frei erfunden und hat kein Instrument beim Broker.");
            return;
        }
        if (context == null || context.connection() == null || context.connection().state() != ConnectionController.State.CONNECTED) {
            status.setText("Für " + kind.label() + " mit dem Broker verbinden.");
            return;
        }
        String query = stock.isin() != null ? stock.isin() : stock.name();
        status.setText(stock.name() + " wird beim Broker gesucht …");
        context.worker().execute(() -> {
            try {
                List<Instrument> found = context.overview().findInstruments(query).instruments();
                Platform.runLater(() -> {
                    if (closed) return;
                    if (found.isEmpty()) {
                        status.setText(stock.name() + ": beim Broker nicht gefunden.");
                    } else if (stock.isin() == null && found.size() > 1) {
                        status.setText(stock.name() + ": " + found.size() + " mögliche Instrumente beim Broker, keine eindeutige Zuordnung. "
                                + "Bitte über die Suche auswählen.");
                    } else {
                        status.setText("");
                        workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(kind, found.getFirst(), null));
                    }
                });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> status.setText(failure.getMessage() == null ? "Suche fehlgeschlagen." : failure.getMessage()));
            }
        });
    }

    void close() {
        closed = true;
    }
}
