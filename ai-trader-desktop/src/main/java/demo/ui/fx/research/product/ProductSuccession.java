package demo.ui.fx.research.product;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductSuccessors;
import com.aresstack.aitrader.application.product.ProductSuccessors.Answer;
import com.aresstack.aitrader.application.product.ProductSuccessors.Successor;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.finder.ProductRules;
import com.aresstack.aitrader.domain.product.ProductFigures;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.ProductSituation.Level;
import com.aresstack.aitrader.domain.product.ProductSwitch;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.product.SwitchText;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.research.finder.FinderDesk;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.TableColumns;
import demo.ui.fx.ui.Ui;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.PopupWindow;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * What can take the place of a product that runs out: up to three successors, what the change costs and when keeping
 * the old one brings more. It unfolds and looks for itself when it is time; otherwise a click does it.
 */
final class ProductSuccession extends VBox {
    private static final String FOLDED = "M9 6 L15 12 L9 18";
    private static final double HEADER = 26;

    private static final String NOT_SENT = " Gesendet wird sie erst, wenn du es dort sagst.";
    private static final Answer SEARCHING = new Answer(false, List.of(), "Sucht einen Nachfolger …");

    private final ProductDesk desk;
    private final ResearchServices services;
    private final Consumer<ProductSwitch> onChange;
    private final Button head = new Button("Nachfolger");
    private final Label message = new Label();
    private final TableView<Successor> table = new TableView<>();
    private final TableColumn<Successor, String> decay = column("Je Tag", ProductSuccession::decay);
    private final TableColumn<Successor, String> distance = column("Abstand", ProductSuccession::distance);
    private final TableColumn<Successor, String> cost = column("Kosten", one -> one.change().map(change -> ProductText.about(change.cost())).orElse("–"));
    private final TableColumn<Successor, String> price = column("Preis", one -> ProductFigures.quoted(one.situation().prices().ask(), one.situation()));
    private final TableColumns columns;
    private final Label comparison = new Label();
    private final Button sell = new Button("Verkaufen");
    private final Button buy = new Button("Kaufen");
    private final Button more = new Button("Mehr …");
    private final HBox orders = new HBox(8);
    private ProductSituation situation;
    private String about = "";
    private boolean unfolded;
    /** Whether the user decided for this product; then nothing unfolds by itself. */
    private boolean decided;
    /** Whether the next product is opened unfolded, because the user came for its successors. */
    private boolean wanted;
    private Subscription search;
    /** Whether the search began before anybody knew what a sale brings. */
    private boolean blind;
    private int searches;
    private ProductSwitch told;
    private boolean filling;

    /** @param onChange hears which change the user looks at; null for none */
    ProductSuccession(ProductDesk desk, ResearchServices services, Consumer<ProductSwitch> onChange) {
        super(4);
        this.desk = desk;
        this.services = services;
        this.onChange = onChange;
        getStyleClass().add("product-succession");
        head.setId("product-successors");
        head.getStyleClass().addAll("link-button", "product-fold");
        head.setTooltip(new Tooltip("Was an seine Stelle treten kann und was der Wechsel kostet."));
        head.setOnAction(event -> {
            decided = true;
            unfold(!unfolded);
        });
        message.getStyleClass().add("muted");
        message.setWrapText(true);
        table.setId("product-successor-table");
        table.setAccessibleText("Nachfolger");
        TableColumn<Successor, String> name = column("Papier", one -> ProductText.kind(one.situation().link()));
        TableColumn<Successor, String> number = column("WKN", one -> number(one));
        TableColumn<Successor, String> end = column("Läuft bis", one -> one.situation().lastDay().map(ProductPicture::date).orElse("ohne Ende"));
        TableColumn<Successor, String> leverage = column("Hebel", one -> one.situation().leverage().map(times -> AlertText.number(times.abs())).orElse("–"));
        table.getColumns().addAll(List.of(name, number, end, leverage, decay, distance, cost, price));
        columns = TableColumns.of(table, "product-successors").always(name, end, cost, price).fills(name).optional(leverage, decay, distance, number)
                .numbers(end, leverage, decay, distance, cost, price)
                .explain(leverage, "Bewegt sich der Basiswert um 1 %, bewegt sich das Papier um etwa so viel Prozent.")
                .explain(decay, "So viel verliert das Papier an jedem Tag, an dem sich der Basiswert nicht bewegt.")
                .explain(distance, "So weit darf sich der Basiswert bis zur Knock-out-Schwelle bewegen.")
                .explain(cost, "Was der Wechsel kostet: Gebühren für Verkauf und Kauf und die Spanne des neuen Papiers.")
                .explain(price, "So viel kostet ein Stück jetzt.");
        columns.install();
        table.fixedCellSizeProperty().bind(ThemeManager.get().row(24));
        table.fixedCellSizeProperty().addListener((observable, before, height) -> measure());
        table.setMinWidth(0);
        table.setRowFactory(view -> new TableRow<>() {
            @Override protected void updateItem(Successor one, boolean empty) {
                super.updateItem(one, empty);
                setTooltip(empty || one == null ? null : tip(about(one)));
            }
        });
        table.getSelectionModel().selectedItemProperty().addListener((observable, before, now) -> {
            if (!filling) compare(now);
        });
        table.setOnContextMenuRequested(event -> {
            Successor one = table.getSelectionModel().getSelectedItem();
            if (one != null) desk.orders().found(one, instrument -> InstrumentActions.show(services,
                    new InstrumentActions.Target(instrument, null, null, null, table), event.getScreenX(), event.getScreenY()));
            event.consume();
        });
        comparison.setId("product-comparison");
        comparison.setWrapText(true);
        for (Label label : List.of(message, comparison)) label.setMinHeight(Region.USE_PREF_SIZE);
        sell.setId("product-sell");
        buy.setId("product-buy");
        sell.setOnAction(event -> chosen().ifPresent(one -> desk.orders().sell(situation, one)));
        buy.setOnAction(event -> chosen().ifPresent(one -> desk.orders().buy(one, situation.link())));
        more.setId("product-more");
        more.getStyleClass().add("link-button");
        more.setTooltip(tip("Zeigt alle Papiere, die passen. Dort lassen sich auch die Grenzen ändern."));
        more.setOnAction(event -> search());
        Region between = new Region();
        HBox.setHgrow(between, Priority.ALWAYS);
        orders.getChildren().addAll(more, between, sell, buy);
        orders.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(head, message, table, comparison, orders);
        paint(null);
    }

    // ── What it is about ────────────────────────────────────────

    /** Called for every new price of the old product. */
    void show(ProductSituation next) {
        String product = next.link().instrument().id();
        if (!product.equals(about)) {
            situation = next;
            about = product;
            decided = wanted;
            unfold(wanted);
            wanted = false;
        }
        situation = next;
        visible(this, ProductSuccessors.possible(next));
        if (!decided && !unfolded && ProductSuccessors.due(next)) unfold(true);
        if (unfolded && (search == null || blind && next.gap().isEmpty())) look();
        sell(next);
    }

    /** The user comes for the successors of what is shown next, whether or not it is time. */
    void open() {
        wanted = true;
    }

    /** Ends the search; what is shown next starts anew. */
    void close() {
        stop();
        about = "";
    }

    private void stop() {
        end();
        paint(null);
    }

    private void end() {
        if (search != null) search.close();
        search = null;
        searches++;
    }

    private void unfold(boolean open) {
        unfolded = open;
        head.setGraphic(Icons.of(open ? Icons.CHEVRON_DOWN : FOLDED, 11));
        stop();
        if (!open) return;
        paint(SEARCHING);
        look();
    }

    /** Begins once the prices of the old product are there or known to be missing: they tell what a change costs. */
    private void look() {
        if (situation.isLoading() || situation.link().state() == ProductLink.State.SEARCHING) return;
        end();
        blind = !situation.gap().isEmpty();
        int mine = searches;
        search = desk.successors().find(situation, answer -> Platform.runLater(() -> {
            if (mine == searches) paint(answer);
        }));
    }

    /** The window of the search with the same limits. It takes the place of the card. */
    private void search() {
        ProductSuccessors.request(situation).ifPresent(request -> services.find(FinderDesk.class).ifPresent(finder -> {
            finder.open(request, InstrumentRef.of(situation.link().instrument()));
            if (getScene() != null && getScene().getWindow() instanceof PopupWindow card) card.hide();
        }));
    }

    // ── What was found ──────────────────────────────────────────

    private void paint(Answer answer) {
        List<Successor> found = answer == null ? List.of() : answer.successors();
        String text = answer == null ? "" : answer.message();
        message.setText(text);
        visible(message, !text.isEmpty());
        visible(table, !found.isEmpty());
        String kept = chosen().map(ProductSuccession::key).orElse("");
        filling = true;
        try {
            table.getItems().setAll(found);
            table.getSelectionModel().select(found.stream().filter(one -> key(one).equals(kept)).findFirst().orElse(found.isEmpty() ? null : found.getFirst()));
        } finally {
            filling = false;
        }
        if (!found.isEmpty()) {
            boolean barrier = found.getFirst().situation().link().type().hasBarrier();
            boolean held = situation.holding().isPresent();
            columns.show(decay, !barrier);
            columns.show(distance, barrier);
            columns.show(cost, held);
            columns.show(price, !held);
            measure();
        }
        // Also where nothing fits: with other limits there may be something.
        visible(orders, answer != null && (answer.finished() || !found.isEmpty()));
        visible(more, services.find(FinderDesk.class).isPresent());
        compare(chosen().orElse(null));
    }

    private void measure() {
        double height = HEADER + table.getFixedCellSize() * table.getItems().size() + 2;
        table.setMinHeight(height);
        table.setPrefHeight(height);
        table.setMaxHeight(height);
    }

    /** The sentence about the chosen one, and its half of the change. */
    private void compare(Successor one) {
        visible(comparison, one != null);
        visible(buy, one != null);
        sell(situation);
        ProductSwitch change = one == null ? null : one.change().orElse(null);
        if (change != told) onChange.accept(change);
        told = change;
        if (one == null) return;
        String text = one.change().map(made -> SwitchText.cost(made) + " " + SwitchText.keepOrChange(made))
                .orElseGet(() -> one.gap().isEmpty() ? ProductText.sentence(one.situation()) : one.gap());
        comparison.setText(Ui.unitsKept(text.strip()));
        explain(buy, "Füllt die Order mit dem Kauf von " + ProductOrders.pieces(one).map(pieces -> AlertText.number(pieces) + " Stück ").orElse("")
                + ProductText.kind(one.situation().link()) + "." + NOT_SENT);
    }

    private void sell(ProductSituation old) {
        visible(sell, old != null && old.holding().isPresent() && chosen().isPresent());
        if (old != null) old.holding().ifPresent(holding -> explain(sell, "Füllt die Order mit dem Verkauf deiner " + AlertText.number(holding.quantity()) + " Stück." + NOT_SENT));
    }

    private static void explain(Button button, String text) {
        if (button.getTooltip() == null) button.setTooltip(tip(text));
        else if (!text.equals(button.getTooltip().getText())) button.getTooltip().setText(text);
    }

    private Optional<Successor> chosen() {
        return Optional.ofNullable(table.getSelectionModel().getSelectedItem());
    }

    private static String key(Successor one) {
        return one.product().product().key();
    }

    // ── Words ───────────────────────────────────────────────────

    /** Its terms and the rules of thumb it does not keep. */
    private static String about(Successor one) {
        String broken = one.product().broken().stream().map(ProductRules.Check::text).collect(Collectors.joining("\n"));
        return ProductText.describe(one.situation().link()) + "\nWKN " + number(one) + (broken.isEmpty() ? "" : "\n" + broken);
    }

    private static String number(Successor one) {
        return one.product().product().wkn().isBlank() ? one.product().product().isin() : one.product().product().wkn();
    }

    private static String decay(Successor one) {
        return one.situation().lossPerDayShare().map(loss -> AlertText.signedPercent(-loss.doubleValue() * 100)).orElse("–");
    }

    private static String distance(Successor one) {
        return one.situation().barrier().map(Level::move).map(move -> ProductText.percent(move.doubleValue())).orElse("–");
    }

    private static TableColumn<Successor, String> column(String title, Function<Successor, String> text) {
        TableColumn<Successor, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new SimpleStringProperty(text.apply(cell.getValue())));
        column.setSortable(false);
        return column;
    }

    private static Tooltip tip(String text) {
        Tooltip tooltip = new Tooltip(text);
        tooltip.setWrapText(true);
        tooltip.setMaxWidth(420);
        return tooltip;
    }

    private static void visible(Node node, boolean value) {
        node.setVisible(value);
        node.setManaged(value);
    }
}
