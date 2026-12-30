package demo.ui.fx.trading;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.cost.BreakEven;
import com.aresstack.aitrader.domain.trading.cost.Holdings;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.cost.PlannedOrder;
import com.aresstack.aitrader.domain.trading.plan.ExitDecision;
import com.aresstack.aitrader.domain.trading.plan.ExitSignal;
import com.aresstack.aitrader.domain.trading.plan.PositionStatus;
import demo.ui.fx.export.ExportActions;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.ui.Toolbar;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The positions that belong to plans in one window: plan, next review, open limit, free pieces,
 * break-even of the remainder and the result so far. A missing valuation is written as missing
 * and a confirmed empty position as empty; the two never look alike. Exit signals lead to at
 * most one sell draft, which the user may take into the order ticket. Nothing is sent from here.
 */
public final class PositionsView extends BorderPane implements AutoCloseable {
    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final TradingDesk desk;
    private final Async async;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Positionsüberwachung");
    private final TableView<PositionStatus> table = new TableView<>();
    private final Label status = new Label();
    private final Label planLine;
    private final Label holdingsLine;
    private final Label limitsLine;
    private final Label breakEvenLine;
    private final Label resultLine;
    private final Label signalsLine;
    private final Label decisionLine;
    private final VBox findings = TradingUi.findings("positions-findings");
    private final Button emergency = new Button("Notausstieg vorbereiten");
    private final Button refuted = new Button("These widerlegt: Verkauf vorbereiten");
    private final Button toTicket = new Button("Entwurf in die Ordermaske übernehmen");
    private final Subscription changes;
    private final Subscription account;
    /** The products of the positions as the broker knows them, by the key of their reference. */
    private Map<String, Instrument> products = Map.of();
    private PlannedOrder draft;
    private boolean closed;

    public PositionsView(DesktopContext context, FxWorkspace workspace) {
        this.context = context;
        this.workspace = workspace;
        this.desk = context.trading();
        this.async = new Async(context.worker());
        getStyleClass().add("positions-view");
        setId("positions-view");

        Toolbar bar = new Toolbar(TradingUi.caption("Positionen mit Handelsplan"));
        bar.spacer();
        bar.getChildren().add(TradingUi.modeBadge(desk.mode()));
        setTop(bar);

        table.setId("positions-table");
        TradingUi.column(table, "Plan", 150, row -> row.plan().underlyingInstrument().label());
        TradingUi.column(table, "These", 90, row -> row.plan().current().state().label());
        TradingUi.column(table, "Produkt", 160, row -> row.product().label());
        TradingUi.column(table, "Bestand", 210, row -> TradingText.holdings(row.holdings()));
        TradingUi.number(table, "Frei", 70, row -> row.holdings().free().map(TradingText::quantity).orElse(TradingText.UNKNOWN));
        TradingUi.column(table, "Geldkurs", 170, row -> TradingText.sourced(row.bid()));
        TradingUi.column(table, "Nächste Prüfung", 120, row -> row.nextCheck().map(TradingText::stamp).orElse(TradingText.MISSING));
        TradingUi.column(table, "Offenes Limit", 150, PositionsView::limits);
        TradingUi.number(table, "Rest-Gewinnschwelle", 100, row -> row.remainderBreakEven().flatMap(BreakEven::price)
                .map(TradingText::price).orElse(TradingText.UNKNOWN));
        TradingUi.number(table, "Realisiert", 100, row -> TradingText.signed(row.realised()));
        TradingUi.number(table, "Offen zum Geld", 110, row -> row.unrealised().map(TradingText::signed).orElse("nicht bewertet"));
        TradingUi.number(table, "Gesamt", 100, row -> row.total().map(TradingText::signed).orElse("nicht bewertet"));
        TradingUi.column(table, "Signale", 160, row -> row.signals().stream().map(signal -> signal.intent().label())
                .distinct().collect(Collectors.joining(", ")));
        table.setPlaceholder(TradingUi.placeholder("Noch keine Position mit Handelsplan. Sobald ein Plan ein Produkt hat und das Depot"
                + " dazu einen Bestand meldet, erscheint er hier von selbst."));
        table.getSelectionModel().selectedItemProperty().addListener((observable, before, after) -> showDetail(after));
        table.setRowFactory(view -> {
            TableRow<PositionStatus> row = new TableRow<>();
            row.setOnMouseClicked(click -> {
                if (click.getClickCount() == 2 && !row.isEmpty()) openPlan(row.getItem());
            });
            return row;
        });
        MenuItem open = new MenuItem("Handelsplan öffnen");
        open.setOnAction(action -> Optional.ofNullable(table.getSelectionModel().getSelectedItem()).ifPresent(this::openPlan));
        ContextMenu menu = new ContextMenu(open, InstrumentActions.place());
        menu.getItems().addAll(ExportActions.table(table, () -> "Positionsüberwachung"));
        InstrumentActions.attach(context.research(), menu, () -> Optional.ofNullable(table.getSelectionModel().getSelectedItem())
                .flatMap(row -> Optional.ofNullable(products.get(row.product().key())))
                .map(product -> new InstrumentActions.Target(product, null, null, PanelKind.POSITIONS, this)));
        table.setContextMenu(menu);

        GridPane detail = TradingUi.form();
        planLine = TradingUi.value(detail, "Plan", "positions-plan");
        holdingsLine = TradingUi.value(detail, "Bestand", "positions-holdings");
        limitsLine = TradingUi.value(detail, "Offene Limits", "positions-limits");
        breakEvenLine = TradingUi.value(detail, "Gewinnschwelle Rest", "positions-break-even");
        resultLine = TradingUi.value(detail, "Ergebnis", "positions-result");
        signalsLine = TradingUi.value(detail, "Ausstiegssignale", "positions-signals");
        decisionLine = TradingUi.value(detail, "Verkaufsentwurf", "positions-decision");
        emergency.setId("positions-emergency");
        emergency.setOnAction(action -> raise(OrderIntent.RISK_EXIT, "Notausstieg vom Nutzer ausgelöst"));
        refuted.setId("positions-refuted");
        refuted.setOnAction(action -> raise(OrderIntent.THESIS_EXIT, "These vom Nutzer als widerlegt gemeldet"));
        toTicket.setId("positions-to-ticket");
        toTicket.setOnAction(action -> takeToTicket());
        VBox lower = new VBox(6, detail, new HBox(8, emergency, refuted, toTicket), findings,
                TradingUi.muted("Risikoverkäufe bleiben immer möglich, auch unter der Gebührenschwelle und ohne Kostenauskunft."
                        + " Gesendet wird von hier aus nichts."));
        lower.setPadding(new Insets(8));
        SplitPane split = new SplitPane(table, TradingUi.scroll(lower));
        split.setOrientation(Orientation.VERTICAL);
        split.setDividerPositions(0.55);
        setCenter(split);
        status.getStyleClass().add("panel-status");
        status.setId("positions-status");
        status.setMaxWidth(Double.MAX_VALUE);
        setBottom(status);

        changes = desk.monitor().onChange(changed -> Async.onFx(this::reload));
        account = desk.data().followAccount(state -> Async.onFx(this::reload));
        showDetail(null);
        reload();
    }

    public ObservableValue<String> titleProperty() {
        return title.getReadOnlyProperty();
    }

    private static String limits(PositionStatus row) {
        if (row.openLimits().isEmpty()) return "keines";
        return row.openLimits().stream().map(order -> TradingText.quantity(order.quantity()) + " zu "
                + TradingText.price(order.draft().limit())).collect(Collectors.joining(", "));
    }

    /** Read the positions again; the selection stays on the same plan. */
    public void reload() {
        if (closed) return;
        String selected = Optional.ofNullable(table.getSelectionModel().getSelectedItem())
                .map(row -> row.plan().id().value()).orElse(null);
        async.run(this::read, read -> {
            List<PositionStatus> positions = read.positions();
            products = read.products();
            table.getItems().setAll(positions);
            PositionStatus again = positions.stream().filter(row -> row.plan().id().value().equals(selected)).findFirst()
                    .orElse(positions.isEmpty() ? null : positions.get(0));
            if (again != null) table.getSelectionModel().select(again);
            else showDetail(null);
            status.setText(positions.isEmpty() ? "" : positions.size() + (positions.size() == 1 ? " Position" : " Positionen")
                    + " · Stand " + TradingText.stamp(desk.environment().clock().instant()));
        }, failure -> status.setText(failure.getMessage() == null ? "Die Positionen konnten nicht gelesen werden." : failure.getMessage()));
    }

    private record Read(List<PositionStatus> positions, Map<String, Instrument> products) {
    }

    private Read read() {
        List<PositionStatus> positions = desk.monitor().positions();
        Map<String, Instrument> found = new HashMap<>();
        for (PositionStatus row : positions) {
            Optional.ofNullable(products.get(row.product().key())).or(() -> desk.data().instrument(row.product()))
                    .ifPresent(product -> found.put(row.product().key(), product));
        }
        return new Read(positions, found);
    }

    private void showDetail(PositionStatus row) {
        draft = null;
        boolean none = row == null;
        emergency.setDisable(none);
        refuted.setDisable(none);
        toTicket.setDisable(true);
        decisionLine.setText("keiner");
        if (none) {
            for (Label label : List.of(planLine, holdingsLine, limitsLine, breakEvenLine, resultLine, signalsLine)) label.setText(TradingText.MISSING);
            TradingUi.show(findings, List.of());
            return;
        }
        planLine.setText(row.plan().underlyingInstrument().label() + " · These " + row.plan().current().state().label()
                + " · Frist " + TradingText.date(row.plan().current().thesis().deadline())
                + row.nextCheck().map(at -> " · nächste Prüfung " + TradingText.stamp(at)).orElse(""));
        holdingsLine.setText(TradingText.holdings(row.holdings()) + " · Geld " + TradingText.sourced(row.bid()));
        limitsLine.setText(limits(row));
        breakEvenLine.setText(row.remainderBreakEven().map(found -> found.price().map(TradingText::price).orElse("nicht bestimmbar")
                + found.surplus().map(surplus -> " · ergibt " + TradingText.signed(surplus)).orElse("")
                + " · Gebühr " + TradingText.fee(found.fee())).orElse(TradingText.UNKNOWN));
        resultLine.setText("realisiert " + TradingText.signed(row.realised()) + " · offen zum Geld "
                + row.unrealised().map(TradingText::signed).orElse("nicht bewertet (kein frischer Geldkurs oder Gebühr unbekannt)")
                + " · gesamt " + row.total().map(TradingText::signed).orElse("nicht bewertet"));
        signalsLine.setText(row.signals().isEmpty() ? "keine" : row.signals().stream().map(PositionsView::signalText)
                .collect(Collectors.joining("\n")));
        List<Finding> all = new ArrayList<>(row.findings());
        row.signals().forEach(signal -> all.addAll(signal.findings()));
        TradingUi.show(findings, all);
        // A position with pending signals shows what they resolve to without a click.
        if (!row.signals().isEmpty()) decide(row, row.signals());
    }

    private static String signalText(ExitSignal signal) {
        return signal.intent().label() + (signal.forced() ? " (zwingend)" : "") + " seit " + TradingText.stamp(signal.confirmedAt())
                + (signal.explanation().isEmpty() ? "" : ": " + String.join("; ", signal.explanation()));
    }

    private void decide(PositionStatus row, List<ExitSignal> signals) {
        try {
            showDecision(desk.monitor().decide(row.plan().id(), signals));
        } catch (RuntimeException failure) {
            decisionLine.setText(failure.getMessage() == null ? "nicht verfügbar" : failure.getMessage());
        }
    }

    private void raise(OrderIntent intent, String explanation) {
        PositionStatus row = table.getSelectionModel().getSelectedItem();
        if (row == null) return;
        try {
            showDecision(desk.monitor().raise(new ExitSignal(row.plan().id(), null, "", intent, null,
                    desk.environment().clock().instant(), true, List.of(explanation), List.of())));
        } catch (RuntimeException failure) {
            decisionLine.setText(failure.getMessage() == null ? "nicht verfügbar" : failure.getMessage());
        }
    }

    private void showDecision(ExitDecision decision) {
        draft = decision.draft().orElse(null);
        toTicket.setDisable(draft == null);
        StringBuilder text = new StringBuilder();
        decision.winner().ifPresent(winner -> text.append(winner.intent().label()).append(": "));
        if (draft != null) {
            text.append(TradingText.quantity(draft.quantity())).append(" Stück verkaufen")
                    .append(draft.draft().limit() == null ? " (ohne Limit)" : " zu " + TradingText.price(draft.draft().limit()))
                    .append(" · Entwurf, nicht gesendet");
        } else {
            text.append("kein Entwurf");
            if (decision.holdings() != null && decision.holdings().status() != Holdings.Status.RECONCILED) {
                text.append(" · ").append(TradingText.holdings(decision.holdings()));
            }
        }
        if (!decision.superseded().isEmpty()) {
            text.append("\nZurückgestellt: ").append(decision.superseded().stream().map(signal -> signal.intent().label())
                    .collect(Collectors.joining(", ")));
        }
        if (decision.ambiguous()) text.append("\nReihenfolge innerhalb der Kerze unklar: beide Ausgänge sind ausgewiesen.");
        decisionLine.setText(text.toString());
        if (!decision.findings().isEmpty()) TradingUi.show(findings, decision.findings());
    }

    /** Fill the order ticket with the sell draft. The ticket shows it for review; sending stays with the user. */
    private void takeToTicket() {
        if (draft == null || workspace == null) return;
        PlannedOrder order = draft;
        String instrumentId = order.draft().listing().instrumentId();
        BigDecimal limit = order.draft().limit();
        workspace.execute(WorkspaceCommand.SelectInstrument.byId(WorkspaceState.DEFAULT_GROUP, instrumentId)).thenAccept(selected -> {
            if (!selected.ok()) return;
            workspace.execute(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true));
            workspace.execute(new WorkspaceCommand.PrepareOrder(WorkspaceState.DEFAULT_GROUP, OrderDraft.Side.SELL,
                    order.draft().type(), order.quantity(), limit, order.draft().stop(), null));
        });
    }

    private void openPlan(PositionStatus row) {
        TradingWorkbench.of(context).activePlanProperty().set(row.plan().id());
        if (workspace != null) workspace.execute(new WorkspaceCommand.OpenPanel(PanelKind.TRADE_PLAN, null, null, true));
    }

    @Override public void close() {
        closed = true;
        changes.close();
        account.close();
        async.close();
    }
}
