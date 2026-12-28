package demo.ui.fx;

import com.aresstack.aitrader.application.OrderFilter;
import com.aresstack.aitrader.application.OwnOrderBook;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.OrderExecution;
import demo.ui.fx.account.OrderText;
import demo.ui.fx.account.OwnOrdersController;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.ListChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Read-only list of the user's own orders with a detail area for the single executions. Filters
 * by state and, optionally, by the instrument selected in the workspace. Double-click or Enter
 * selects the order's instrument; nothing here changes an order.
 */
public final class OwnOrdersView extends BorderPane implements AutoCloseable {
    private final OwnOrdersController controller;
    private final demo.ui.fx.ui.CompactComboBox<OrderFilter> filter =
            new demo.ui.fx.ui.CompactComboBox<OrderFilter>(OrderFilter::label);
    private final demo.ui.fx.ui.ToggleIconButton onlySelected = new demo.ui.fx.ui.ToggleIconButton(
            demo.ui.fx.toolwindow.Icons.FILTER, "Nur Orders des ausgewählten Instruments");
    private final TableView<BrokerOrder> table = new TableView<BrokerOrder>();
    private final TableView<OrderExecution> executions = new TableView<OrderExecution>();
    private final Label detail = new Label();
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
    private Consumer<String> onInstrument = id -> { };
    private String selectedInstrument;

    public OwnOrdersView(OwnOrdersController controller) {
        this.controller = controller;
        setId("own-orders");
        filter.setId("own-orders-filter");
        filter.getItems().setAll(OrderFilter.values());
        filter.setValue(OrderFilter.ALL);
        filter.valueProperty().addListener((observable, oldValue, value) -> show());
        onlySelected.setId("own-orders-only-selected");
        onlySelected.selectedProperty().addListener((observable, oldValue, value) -> show());
        demo.ui.fx.ui.IconButton refresh = new demo.ui.fx.ui.IconButton(
                demo.ui.fx.toolwindow.Icons.REFRESH, "Orders neu laden");
        refresh.setOnAction(event -> controller.refresh());
        demo.ui.fx.ui.Toolbar top = new demo.ui.fx.ui.Toolbar(filter, onlySelected).spacer();
        top.getChildren().add(refresh);
        setTop(top);
        configureTable();
        configureExecutions();
        detail.setId("own-orders-detail");
        detail.setWrapText(true);
        detail.setPadding(new Insets(4, 6, 2, 6));
        VBox details = new VBox(2, detail, executions);
        VBox.setVgrow(executions, javafx.scene.layout.Priority.ALWAYS);
        SplitPane split = new SplitPane(table, details);
        split.setOrientation(Orientation.VERTICAL);
        split.setDividerPositions(0.66);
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
        setBottom(new VBox(actionStatus, status));
        controller.orders().addListener(orderListener);
        controller.changesProperty().addListener(changeListener);
        show();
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
        table.getColumns().add(column("Order-ID", order -> order.id(), 80));
        table.getColumns().add(column("Instrument", order -> OrderText.text(order.instrumentId()), 100));
        table.getColumns().add(column("Seite", order -> OrderText.side(order.side()), 72));
        table.getColumns().add(column("Typ", order -> OrderText.text(order.type()), 60));
        table.getColumns().add(typed("Menge", BrokerOrder::quantity, OrderText::quantity, 64));
        table.getColumns().add(typed("Limit", BrokerOrder::limit, OrderText::price, 64));
        table.getColumns().add(typed("Stop", BrokerOrder::stop, OrderText::price, 64));
        table.getColumns().add(column("Handelsplatz", order -> OrderText.text(order.exchangeId()), 100));
        table.getColumns().add(column("Gültigkeit", order -> OrderText.text(order.validity()), 80));
        table.getColumns().add(column("Zustand", OrderText::state, 170));
        table.getColumns().add(typed("Ausgeführt", BrokerOrder::executedQuantity, OrderText::quantity, 92));
        table.getColumns().add(typed("Ø Ausf.-Preis", BrokerOrder::averageExecutionPrice, OrderText::price, 100));
        table.getColumns().add(typed("Erstellt", BrokerOrder::created, OrderText::time, 128));
        table.getColumns().add(typed("Geändert", BrokerOrder::modified, OrderText::time, 128));
        table.setPlaceholder(new Label("Keine Orders."));
        table.setRowFactory(ignored -> {
            TableRow<BrokerOrder> row = new TableRow<BrokerOrder>() {
                @Override protected void updateItem(BrokerOrder item, boolean empty) {
                    super.updateItem(item, empty);
                    getStyleClass().remove("order-changed");
                    if (!empty && item != null && changed.contains(item.id())) getStyleClass().add("order-changed");
                }
            };
            row.setOnMouseClicked(event -> {
                if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2 && !row.isEmpty()) {
                    pick(row.getItem());
                }
            });
            MenuItem select = new MenuItem("Instrument auswählen");
            select.setOnAction(event -> pick(row.getItem()));
            MenuItem change = new MenuItem("Ändern…");
            change.setOnAction(event -> change(row.getItem()));
            MenuItem cancel = new MenuItem("Streichen…");
            cancel.setOnAction(event -> cancel(row.getItem()));
            // Greyed out where it cannot work: a locked desk, or an order that is no longer open.
            javafx.beans.binding.BooleanBinding notPossible = javafx.beans.binding.Bindings.createBooleanBinding(
                    () -> !modifiable(row.getItem()), desk, row.itemProperty());
            change.disableProperty().bind(notPossible);
            cancel.disableProperty().bind(notPossible);
            row.contextMenuProperty().bind(javafx.beans.binding.Bindings.when(row.emptyProperty())
                    .then((ContextMenu) null).otherwise(new ContextMenu(select, change, cancel)));
            return row;
        });
        table.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) pick(table.getSelectionModel().getSelectedItem());
        });
        table.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, value) -> showDetail(value));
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

    /** Let the list change and cancel open orders through the order desk; locked desks leave both greyed out. */
    public void attachOrderDesk(OrderDesk value) {
        desk.set(value);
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
        BrokerOrder previous = table.getSelectionModel().getSelectedItem();
        String instrument = onlySelected.isSelected() ? selectedInstrument : null;
        if (onlySelected.isSelected() && instrument == null) {
            table.getItems().clear();
        } else {
            table.getItems().setAll(OwnOrderBook.filter(controller.orders(), filter.getValue(), instrument));
        }
        table.setPlaceholder(new Label(controller.orders().isEmpty() ? "Keine Orders."
                : "Keine Orders für diesen Filter."));
        if (previous != null) {
            table.getItems().stream().filter(order -> order.id().equals(previous.id())).findFirst()
                    .ifPresent(order -> table.getSelectionModel().select(order));
        }
        showDetail(table.getSelectionModel().getSelectedItem());
    }

    private void showDetail(BrokerOrder order) {
        if (order == null) {
            detail.setText("Order auswählen, um die Ausführungen zu sehen.");
            executions.getItems().clear();
            return;
        }
        BrokerOrder.FillState fill = order.fillState();
        String state = switch (fill) {
            case FULL -> "vollständig ausgeführt";
            case PARTIAL -> "teilweise ausgeführt";
            case NONE -> "nicht ausgeführt";
            case UNKNOWN -> "Ausführungsstand unbekannt";
        };
        detail.setText("Order " + order.id() + " · " + OrderText.status(order.status()) + " · " + state + " · "
                + OrderText.quantity(order.executedQuantity()) + " von " + OrderText.quantity(order.quantity())
                + " · " + order.executions().size()
                + (order.executions().size() == 1 ? " Ausführung" : " Ausführungen"));
        executions.getItems().setAll(order.executions());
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
        column.setPrefWidth(width);
        return column;
    }

    /** Sorts by the underlying value (numbers, times); missing values last, shown as a dash. */
    private static <T extends Comparable<? super T>> TableColumn<BrokerOrder, T> typed(String title,
            Function<BrokerOrder, T> value, Function<T, String> format, double width) {
        TableColumn<BrokerOrder, T> column = new TableColumn<BrokerOrder, T>(title);
        column.setCellValueFactory(cell -> new javafx.beans.property.SimpleObjectProperty<T>(value.apply(cell.getValue())));
        column.setCellFactory(ignored -> new javafx.scene.control.TableCell<BrokerOrder, T>() {
            @Override protected void updateItem(T item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : format.apply(item));
            }
        });
        column.setComparator(java.util.Comparator.nullsLast(java.util.Comparator.<T>naturalOrder()));
        column.setPrefWidth(width);
        return column;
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
        status.textProperty().unbind();
        actions.shutdown();
        controller.orders().removeListener(orderListener);
        controller.changesProperty().removeListener(changeListener);
    }
}
