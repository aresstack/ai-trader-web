package demo.ui.fx;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.application.OrderFilter;
import com.aresstack.aitrader.application.OrderWaiting;
import com.aresstack.aitrader.application.OwnOrderBook;
import com.aresstack.aitrader.application.today.cards.TodayInstruments;
import com.aresstack.aitrader.application.today.cards.TodayQuotes;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.OrderExecution;
import com.aresstack.aitrader.domain.practice.PracticeOrder;
import demo.ui.fx.account.AccountChooser;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.account.InstrumentNames;
import demo.ui.fx.account.OrderPrices;
import demo.ui.fx.account.OrderText;
import demo.ui.fx.account.OwnOrdersController;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.InstrumentColumns;
import demo.ui.fx.ui.TableColumns;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.ListChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The user's own orders of the chosen depot. Filters by state and, optionally, by the instrument
 * selected in the workspace. Double-click or Enter selects the order's instrument. Selecting an order
 * shows its executions below, and what can be done with it: changing and cancelling go through the
 * {@link OrderDesk} and its question, and stay greyed out where the depot takes no orders.
 */
public final class OwnOrdersView extends BorderPane implements AutoCloseable {
    private final OwnOrdersController controller;
    private final demo.ui.fx.ui.CompactComboBox<OrderFilter> filter =
            new demo.ui.fx.ui.CompactComboBox<OrderFilter>(OrderFilter::label);
    private final demo.ui.fx.ui.ToggleIconButton onlySelected = new demo.ui.fx.ui.ToggleIconButton(
            demo.ui.fx.toolwindow.Icons.FILTER, "Nur Orders des ausgewählten Wertpapiers");
    private final TableView<BrokerOrder> table = new TableView<BrokerOrder>();
    private final TableView<OrderExecution> executions = new TableView<OrderExecution>();
    private final Label detail = new Label();
    private final IconButton changeButton = new IconButton(Icons.SLIDERS, "Order ändern");
    private final IconButton cancelButton = new IconButton(Icons.CLOSE, "Order streichen");
    /** Say why a button is greyed out; a disabled button itself shows no tooltip. */
    private final Tooltip locked = new Tooltip();
    private final IconButton cancelAll = new IconButton(Icons.TRASH, "Alle offenen Orders streichen");
    private final HBox buttons = new HBox(2, changeButton, cancelButton);
    private final HBox about = new HBox(8, detail, buttons);
    private final VBox details = new VBox(2, about, executions);
    private final SplitPane split = new SplitPane(table);
    private final Label status = new Label();
    private final Set<String> changed = new HashSet<String>();
    private final ListChangeListener<BrokerOrder> orderListener = change -> show();
    private final javafx.beans.value.ChangeListener<List<OwnOrderBook.Change>> changeListener =
            (observable, oldValue, value) -> markChanged(value);
    private final Label actionStatus = new Label();
    private final javafx.beans.property.ObjectProperty<OrderDesk> desk = new javafx.beans.property.SimpleObjectProperty<>();
    private final java.util.concurrent.ExecutorService actions = java.util.concurrent.Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "own-orders-actions");
        thread.setDaemon(true);
        return thread;
    });
    private OrderFlow.Asker asker = new FxOrderAsker(() -> getScene() == null ? null : getScene().getWindow());
    private final InstrumentNames names;
    private final ResearchServices services;
    /** The practice orders by id, for what the bank's form of an order cannot say. */
    private Map<String, PracticeOrder> practiceOrders = Map.of();
    private final InstrumentColumns<BrokerOrder> instruments = new InstrumentColumns<>(this::instrument, this::name, () -> links());
    private Subscription linkNews = () -> { };
    private TableColumns columns;
    private TableColumn<BrokerOrder, String> hint;
    private OrderPrices prices;
    /** While the list is being filled anew, the marks in between mean nothing. */
    private boolean filling;
    private Consumer<String> onInstrument = id -> { };
    private String selectedInstrument;
    private final demo.ui.fx.ui.Toolbar top;
    private AccountChooser accounts;

    public OwnOrdersView(OwnOrdersController controller) {
        this(controller, null, null);
    }

    /**
     * @param names    of the instruments; without it the orders show the ids the broker sent
     * @param services with what the program offers for every security, for the menu of an order; may be null
     */
    public OwnOrdersView(OwnOrdersController controller, InstrumentNames names, ResearchServices services) {
        this.controller = controller;
        this.names = names;
        this.services = services;
        if (names != null) names.onChange(this::namesArrived);
        setId("own-orders");
        filter.setId("own-orders-filter");
        filter.setAccessibleText("Welche Orders gezeigt werden");
        filter.getItems().setAll(OrderFilter.values());
        filter.setValue(OrderFilter.ALL);
        filter.valueProperty().addListener((observable, oldValue, value) -> show());
        onlySelected.setId("own-orders-only-selected");
        onlySelected.selectedProperty().addListener((observable, oldValue, value) -> show());
        IconButton refresh = demo.ui.fx.present.AdvisorMay.press(new IconButton(Icons.REFRESH, "Orders neu laden"));
        refresh.setOnAction(event -> controller.refresh());
        top = new demo.ui.fx.ui.Toolbar(filter, onlySelected).spacer();
        cancelAll.setId("own-orders-cancel-all");
        cancelAll.managedProperty().bind(cancelAll.visibleProperty());
        cancelAll.setVisible(false);
        cancelAll.setOnAction(event -> cancel(controller.orders().stream().filter(OrderFilter.OPEN::matches).toList()));
        top.getChildren().add(refresh);
        setTop(top);
        configureTable();
        configureExecutions();
        detail.setId("own-orders-detail");
        detail.setWrapText(true);
        detail.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(detail, Priority.ALWAYS);
        about.setPadding(new Insets(4, 6, 2, 6));
        about.setAlignment(Pos.TOP_LEFT);
        changeButton.setId("own-orders-change");
        cancelButton.setId("own-orders-cancel");
        changeButton.setOnAction(event -> change(table.getSelectionModel().getSelectedItem()));
        cancelButton.setOnAction(event -> cancel(marked()));
        buttons.setMinWidth(Region.USE_PREF_SIZE);
        VBox.setVgrow(executions, Priority.ALWAYS);
        split.setOrientation(Orientation.VERTICAL);
        setCenter(split);
        status.setId("own-orders-status");
        status.getStyleClass().add("panel-status");
        status.setWrapText(true);
        status.textProperty().bind(controller.statusProperty());
        actionStatus.setId("own-orders-action-status");
        actionStatus.getStyleClass().add("panel-status");
        actionStatus.setWrapText(true);
        actionStatus.setVisible(false);
        actionStatus.managedProperty().bind(actionStatus.visibleProperty());
        // At the lower edge: the row above needs its room for whose orders these are.
        HBox foot = new HBox(status, cancelAll);
        foot.setAlignment(Pos.CENTER_LEFT);
        status.setMaxWidth(Double.MAX_VALUE);
        status.setMinWidth(0);
        HBox.setHgrow(status, Priority.ALWAYS);
        setBottom(new VBox(actionStatus, foot));
        linkNews = links().onChange(link -> javafx.application.Platform.runLater(this::namesArrived));
        controller.orders().addListener(orderListener);
        controller.changesProperty().addListener(changeListener);
        show();
    }

    /** Say whose orders these are, and let the user look at those of another depot. */
    public void attachAccounts(AccountOverviewController overview) {
        if (accounts != null || overview == null) return;
        accounts = new AccountChooser(overview, "own-orders-accounts");
        accounts.setPrefWidth(200);
        // It takes the room between the filters and the edge, as in the depot window.
        top.getChildren().removeIf(node -> HBox.getHgrow(node) == Priority.ALWAYS);
        top.getChildren().addFirst(accounts);
        top.grow(accounts);
    }

    /** Called with the instrument id when the user picks an order (double-click, Enter, menu). */
    public void setOnInstrument(Consumer<String> handler) {
        onInstrument = handler == null ? id -> { } : handler;
    }

    /** Instrument of the workspace selection, used by the "only selected instrument" filter. */
    public void setSelectedInstrument(String instrumentId) {
        selectedInstrument = instrumentId;
        if (onlySelected.isSelected()) show();
    }

    public void setFilter(OrderFilter value) {
        filter.setValue(value);
    }

    TableView<BrokerOrder> table() {
        return table;
    }

    private void configureTable() {
        table.setId("own-orders-table");
        TableColumn<BrokerOrder, java.math.BigDecimal> quantity = typed("Menge", BrokerOrder::quantity, OrderText::quantity, 64);
        TableColumn<BrokerOrder, String> side = column("Seite", order -> OrderText.side(order.side()), 72);
        TableColumn<BrokerOrder, String> type = column("Typ", order -> OrderText.text(order.type()), 60);
        TableColumn<BrokerOrder, java.math.BigDecimal> limit = typed("Limit", BrokerOrder::limit, OrderText::price, 64);
        TableColumn<BrokerOrder, java.math.BigDecimal> stop = typed("Stopp", BrokerOrder::stop, OrderText::price, 64);
        TableColumn<BrokerOrder, String> state = column("Zustand", this::state, 200);
        // Without the column of the state, the price says that an order is over; otherwise it would look like a waiting one.
        TableColumn<BrokerOrder, String> price = column("Preis",
                order -> state.isVisible() || !over(order) ? OrderText.condition(order) : OrderText.status(order.status()), 90);
        state.visibleProperty().addListener((observable, before, visible) -> table.refresh());
        TableColumn<BrokerOrder, java.math.BigDecimal> average = typed("Ø Ausf.-Preis", BrokerOrder::averageExecutionPrice, OrderText::price, 100);
        hint = column("Hinweis", this::hint, 200);
        TableColumn<BrokerOrder, java.time.Instant> created = typed("Erstellt", BrokerOrder::created, OrderText::time, 128);
        TableColumn<BrokerOrder, String> venue = column("Handelsplatz", this::venue, 100);
        TableColumn<BrokerOrder, String> validity = column("Gültigkeit", order -> OrderText.text(order.validity()), 80);
        TableColumn<BrokerOrder, java.math.BigDecimal> executed = typed("Ausgeführt", BrokerOrder::executedQuantity, OrderText::quantity, 92);
        TableColumn<BrokerOrder, java.time.Instant> modified = typed("Geändert", BrokerOrder::modified, OrderText::time, 128);
        TableColumn<BrokerOrder, String> id = column("Order-Nr.", BrokerOrder::id, 80);
        table.getColumns().addAll(instruments.columns());
        table.getColumns().addAll(List.of(side, state, quantity, price, hint, type, created, venue, validity, limit, stop, average, executed, modified, id));
        // The same rules as in the depot: what is switched on can be reached, a narrow window is scrolled.
        columns = instruments.install(TableColumns.of(table, "orders")).fills(state, 260)
                .numbers(quantity, price, limit, stop, average, executed).offAtFirst(limit, stop, average, executed, modified, id)
                .explain(price, "Der Preis, zu dem die Order ausgeführt wurde, oder der, auf den sie wartet.")
                .explain(stop, "Preis, ab dem die Order auslöst.")
                .explain(average, "Durchschnittlicher Preis der Ausführungen.")
                .explain(hint, "Worauf die Order gerade wartet, oder woher die Idee kam.")
                .explain(id, "Nummer der Order bei der Bank.");
        columns.show(hint, false);
        columns.install();
        table.getSelectionModel().setSelectionMode(javafx.scene.control.SelectionMode.MULTIPLE);
        table.setRowFactory(ignored -> {
            TableRow<BrokerOrder> row = new TableRow<BrokerOrder>() {
                @Override protected void updateItem(BrokerOrder item, boolean empty) {
                    super.updateItem(item, empty);
                    getStyleClass().removeAll("order-changed", "order-over");
                    if (!empty && item != null && !OrderFilter.OPEN.matches(item)) getStyleClass().add("order-over");
                    setTooltip(empty || item == null ? null : tooltip(item));
                    if (!empty && item != null && changed.contains(item.id())) getStyleClass().add("order-changed");
                }
            };
            row.setOnMouseClicked(event -> {
                if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2 && !row.isEmpty()) {
                    pick(row.getItem());
                }
            });
            MenuItem select = new MenuItem("Wertpapier auswählen");
            select.setOnAction(event -> pick(row.getItem()));
            MenuItem change = new MenuItem("Ändern…");
            change.setOnAction(event -> change(row.getItem()));
            MenuItem cancel = new MenuItem("Streichen…");
            cancel.setOnAction(event -> cancel(several(row.getItem()) ? marked() : List.of(row.getItem())));
            ContextMenu menu = new ContextMenu(select, change, cancel);
            // Greyed out where it cannot work: a depot that takes no orders, or an order that is no longer open.
            menu.setOnShowing(event -> {
                boolean several = several(row.getItem());
                change.setDisable(several || !modifiable(row.getItem()));
                cancel.setDisable(several ? !practising() || marked().isEmpty() : !modifiable(row.getItem()));
                cancel.setText(several ? marked().size() + " Orders streichen…" : "Streichen…");
            });
            InstrumentActions.attach(services, menu, () -> Optional.ofNullable(row.getItem()).filter(order -> names != null)
                    .flatMap(order -> names.instrument(order.instrumentId()))
                    .map(instrument -> new InstrumentActions.Target(instrument, null, null, PanelKind.ORDERS, this)));
            row.contextMenuProperty().bind(javafx.beans.binding.Bindings.when(row.emptyProperty())
                    .then((ContextMenu) null).otherwise(menu));
            return row;
        });
        table.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) pick(table.getSelectionModel().getSelectedItem());
        });
        table.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, value) -> showDetail(value));
        table.getSelectionModel().getSelectedItems().addListener((ListChangeListener<BrokerOrder>) change -> {
            if (!filling) showDetail(table.getSelectionModel().getSelectedItem());
        });
    }

    private void configureExecutions() {
        executions.setId("own-orders-executions");
        executions.getColumns().add(typedExecution("Zeit", OrderExecution::time, OrderText::time));
        executions.getColumns().add(typedExecution("Menge", OrderExecution::quantity, OrderText::quantity));
        executions.getColumns().add(typedExecution("Preis", OrderExecution::price, OrderText::price));
        executions.getColumns().add(executionColumn("Buchung", value -> OrderText.booking(value.bookingStatus())));
        executions.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        executions.setPlaceholder(new Label("Keine Ausführungen gemeldet."));
        executions.setPrefHeight(110);
    }

    /** Whether the order ended without being executed. */
    private static boolean over(BrokerOrder order) {
        return switch (order.status()) {
            case CANCELED, REJECTED, EXPIRED, EXPIRED_IMMEDIATE -> true;
            default -> false;
        };
    }

    /** Let the list change and cancel open orders through the order desk; locked desks leave both greyed out. */
    public void attachOrderDesk(OrderDesk value) {
        desk.set(value);
        show();
    }

    private ProductLinks links() {
        return services == null ? ProductLinks.none() : services.findOr(ProductLinks.class, ProductLinks.none());
    }

    private void namesArrived() {
        table.refresh();
        columns.refresh();
        showDetail(table.getSelectionModel().getSelectedItem());
    }

    /** Read when it is about to appear, because the name may arrive after the order. */
    private Tooltip tooltip(BrokerOrder order) {
        Tooltip tip = new Tooltip(instruments.describe(order));
        tip.setOnShowing(event -> tip.setText(instruments.describe(order)));
        return tip;
    }

    private Optional<Instrument> instrument(BrokerOrder order) {
        if (names == null) return Optional.empty();
        // Asking for the name is what fetches the instrument.
        names.name(order.instrumentId());
        return names.instrument(order.instrumentId());
    }

    private String name(BrokerOrder order) {
        return names == null ? OrderText.text(order.instrumentId()) : names.name(order.instrumentId());
    }

    private String venue(BrokerOrder order) {
        PracticeOrder practice = practiceOrders.get(order.id());
        return OrderText.text(practice == null ? order.exchangeId() : practice.terms().listing().venue());
    }

    private String hint(BrokerOrder order) {
        PracticeOrder practice = practiceOrders.get(order.id());
        return practice == null ? "" : practice.waitingFor().isBlank() ? practice.origin() : practice.waitingFor();
    }

    /** What the practice account knows about its orders beyond the common form. */
    private void readPracticeOrders() {
        OrderDesk current = desk.get();
        boolean practising = current != null && current.practising();
        columns.show(hint, practising);
        Map<String, PracticeOrder> found = new HashMap<>();
        if (practising) {
            try {
                current.practiceBroker().orElseThrow().practiceOrders(current.account()).forEach(order -> found.put(order.id(), order));
            } catch (IllegalArgumentException deleted) {
                // The account has just been deleted; the list is on its way.
            }
        }
        practiceOrders = found;
    }

    /** How the list asks before sending; tests answer without a dialog. */
    void setOrderAsker(OrderFlow.Asker value) {
        asker = value;
    }

    boolean modifiable(BrokerOrder order) {
        if (order == null || desk.get() == null || !desk.get().open()) return false;
        return OrderFilter.OPEN.matches(order);
    }

    void change(BrokerOrder order) {
        if (modifiable(order)) flow().change(order);
    }

    void cancel(BrokerOrder order) {
        if (modifiable(order)) flow().cancel(order);
    }

    /** Several at once with one question; in a practice account only. */
    void cancel(List<BrokerOrder> orders) {
        if (orders.size() == 1) cancel(orders.getFirst());
        else if (practising()) flow().cancelAll(orders);
    }

    /** The marked orders that can still be cancelled. */
    private List<BrokerOrder> marked() {
        return table.getSelectionModel().getSelectedItems().stream().filter(this::modifiable).toList();
    }

    private boolean several(BrokerOrder order) {
        return table.getSelectionModel().getSelectedItems().size() > 1 && table.getSelectionModel().getSelectedItems().contains(order);
    }

    private boolean practising() {
        return desk.get() != null && desk.get().open() && desk.get().practising();
    }

    private String state(BrokerOrder order) {
        PracticeOrder practice = practiceOrders.get(order.id());
        if (practice != null && practice.state() == PracticeOrder.State.DORMANT) return "wartet auf den Kauf davor";
        return OrderWaiting.sentence(order, prices == null ? null : prices.of(order.id()));
    }

    private void followPrices() {
        if (services == null || prices != null) return;
        TodayQuotes quotes = services.find(TodayQuotes.class).orElse(null);
        TodayInstruments known = services.find(TodayInstruments.class).orElse(null);
        if (quotes == null || known == null) return;
        prices = new OrderPrices(quotes, known, () -> controller.orders().stream()
                .filter(order -> OrderFilter.OPEN.matches(order) && (order.limit() != null || order.stop() != null))
                .map(order -> new OrderPrices.Wanted(order.id(), order.instrumentId(), Optional.ofNullable(practiceOrders.get(order.id())).map(kept -> kept.terms().listing()).orElse(null))).toList(),
                () -> getScene() != null && getScene().getWindow() != null && getScene().getWindow().isShowing(), table::refresh);
    }

    private OrderFlow flow() {
        return new OrderFlow(desk.get(), asker, actions, javafx.application.Platform::runLater, text -> {
            actionStatus.setText(text);
            actionStatus.setVisible(!text.isBlank());
        });
    }

    private void pick(BrokerOrder order) {
        if (order != null && order.instrumentId() != null) onInstrument.accept(order.instrumentId());
    }

    private void show() {
        followPrices();
        readPracticeOrders();
        cancelAll.setVisible(practising() && controller.orders().stream().filter(OrderFilter.OPEN::matches).count() > 1);
        Set<String> marked = new HashSet<>();
        table.getSelectionModel().getSelectedItems().forEach(order -> marked.add(order.id()));
        filling = true;
        String instrument = onlySelected.isSelected() ? selectedInstrument : null;
        if (onlySelected.isSelected() && instrument == null) {
            table.getItems().clear();
        } else {
            // What still waits comes first, then what is over, the newest on top of each.
            List<BrokerOrder> found = new java.util.ArrayList<>(OwnOrderBook.filter(controller.orders(), filter.getValue(), instrument));
            found.sort(java.util.Comparator.comparing(order -> !OrderFilter.OPEN.matches(order)));
            table.getItems().setAll(found);
            if (!table.getSortOrder().isEmpty()) table.sort();
        }
        table.setPlaceholder(placeholder());
        table.getSelectionModel().clearSelection();
        for (int row = 0; row < table.getItems().size(); row++) if (marked.contains(table.getItems().get(row).id())) table.getSelectionModel().select(row);
        filling = false;
        showDetail(table.getSelectionModel().getSelectedItem());
    }

    private EmptyState placeholder() {
        if (!controller.orders().isEmpty()) return new EmptyState(Icons.FILTER, "Keine Orders für diesen Filter.");
        EmptyState empty = new EmptyState(Icons.LIST, "Keine Orders.");
        return desk.get() != null && desk.get().practising() && desk.get().open()
                ? empty.reason("Rechtsklick auf ein Wertpapier, dann „Im Übungskonto kaufen“.") : empty;
    }

    private void showDetail(BrokerOrder order) {
        if (order == null) {
            split.getItems().remove(details);
            executions.getItems().clear();
            return;
        }
        if (!split.getItems().contains(details)) {
            split.getItems().add(details);
            split.setDividerPositions(0.66);
        }
        boolean open = OrderFilter.OPEN.matches(order);
        buttons.setVisible(open);
        buttons.setManaged(open);
        int several = table.getSelectionModel().getSelectedItems().size();
        changeButton.setDisable(several > 1 || !modifiable(order));
        cancelButton.setDisable(several > 1 ? !practising() || marked().isEmpty() : !modifiable(order));
        if (several > 1) {
            buttons.setVisible(true);
            buttons.setManaged(true);
            locked.setText(!modifiable(order) && !practising() && desk.get() != null ? desk.get().lockReason() : "Mehrere Orders auf einmal streichen geht nur im Übungskonto.");
            if (practising()) Tooltip.uninstall(buttons, locked);
            else Tooltip.install(buttons, locked);
            detail.setText(several + " Orders markiert, davon " + table.getSelectionModel().getSelectedItems().stream().filter(OrderFilter.OPEN::matches).count() + " offen");
            executions.getItems().clear();
            executions.setVisible(false);
            return;
        }
        locked.setText(desk.get() == null ? "Orderaufgabe gesperrt" : desk.get().lockReason());
        if (open && changeButton.isDisabled()) Tooltip.install(buttons, locked);
        else Tooltip.uninstall(buttons, locked);
        BrokerOrder.FillState fill = order.fillState();
        String state = switch (fill) {
            case FULL -> "vollständig ausgeführt";
            case PARTIAL -> "teilweise ausgeführt";
            case NONE -> "nicht ausgeführt";
            case UNKNOWN -> "Ausführungsstand unbekannt";
        };
        boolean practice = practiceOrders.containsKey(order.id());
        String title = practice ? "Übung: " + OrderText.side(order.side()) + " " + name(order) : "Order " + order.id();
        String hint = hint(order);
        detail.setText(title + " · " + OrderText.status(order.status()) + " · " + state + " · "
                + OrderText.quantity(order.executedQuantity()) + " von " + OrderText.quantity(order.quantity())
                + (hint.isBlank() ? "" : "\n" + hint));
        executions.getItems().setAll(order.executions());
        executions.setVisible(!order.executions().isEmpty());
    }

    private void markChanged(List<OwnOrderBook.Change> value) {
        changed.clear();
        for (OwnOrderBook.Change change : value) changed.add(change.orderId());
        table.refresh();
    }

    private static TableColumn<BrokerOrder, String> column(String title, Function<BrokerOrder, String> value,
                                                           double width) {
        TableColumn<BrokerOrder, String> column = new TableColumn<BrokerOrder, String>(title);
        column.setCellValueFactory(cell -> new SimpleStringProperty(value.apply(cell.getValue())));
        column.setCellFactory(ignored -> new OrderCell<String>(Function.identity()));
        column.setPrefWidth(width);
        return column;
    }

    /** Sorts by the underlying value (numbers, times); missing values last, shown as a dash. */
    private static <T extends Comparable<? super T>> TableColumn<BrokerOrder, T> typed(String title,
            Function<BrokerOrder, T> value, Function<T, String> format, double width) {
        TableColumn<BrokerOrder, T> column = new TableColumn<BrokerOrder, T>(title);
        column.setCellValueFactory(cell -> new javafx.beans.property.SimpleObjectProperty<T>(value.apply(cell.getValue())));
        column.setCellFactory(ignored -> new OrderCell<T>(format));
        column.setComparator(java.util.Comparator.nullsLast(java.util.Comparator.<T>naturalOrder()));
        column.setPrefWidth(width);
        return column;
    }

    private static final class OrderCell<T> extends javafx.scene.control.TableCell<BrokerOrder, T> {
        private final Function<T, String> format;

        private OrderCell(Function<T, String> format) {
            this.format = format;
        }

        @Override protected void updateItem(T item, boolean empty) {
            super.updateItem(item, empty);
            setText(empty ? null : format.apply(item));
        }
    }

    private static <T extends Comparable<? super T>> TableColumn<OrderExecution, T> typedExecution(String title,
            Function<OrderExecution, T> value, Function<T, String> format) {
        TableColumn<OrderExecution, T> column = new TableColumn<OrderExecution, T>(title);
        column.setCellValueFactory(cell -> new javafx.beans.property.SimpleObjectProperty<T>(value.apply(cell.getValue())));
        column.setCellFactory(ignored -> new javafx.scene.control.TableCell<OrderExecution, T>() {
            @Override protected void updateItem(T item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : format.apply(item));
            }
        });
        column.setComparator(java.util.Comparator.nullsLast(java.util.Comparator.<T>naturalOrder()));
        return column;
    }

    private static TableColumn<OrderExecution, String> executionColumn(String title,
                                                                       Function<OrderExecution, String> value) {
        TableColumn<OrderExecution, String> column = new TableColumn<OrderExecution, String>(title);
        column.setCellValueFactory(cell -> new SimpleStringProperty(value.apply(cell.getValue())));
        return column;
    }

    @Override public void close() {
        if (accounts != null) accounts.close();
        if (prices != null) prices.close();
        status.textProperty().unbind();
        actions.shutdown();
        linkNews.close();
        controller.orders().removeListener(orderListener);
        controller.changesProperty().removeListener(changeListener);
    }
}
