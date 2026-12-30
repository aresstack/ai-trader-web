package demo.ui.fx;

import com.aresstack.aitrader.application.OrderFilter;
import com.aresstack.aitrader.application.port.AccountDataPort;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.workspace.CommandResult;
import com.aresstack.aitrader.application.workspace.Workspace;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.ExecutionBookingStatus;
import com.aresstack.aitrader.domain.OrderActionState;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderExecution;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.account.OwnOrdersController;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** Own orders with synthetic data: list, filters, executions, live state change, reconnect. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class OwnOrdersViewTest {
    private static final Instant T0 = Instant.parse("2026-12-18T09:00:00Z");

    private static BrokerOrder order(String id, String instrument, OrderDraft.Side side, OrderLifecycleStatus status,
                                     String quantity, String limit, List<OrderExecution> executions, int minute) {
        return new BrokerOrder(id, instrument, "SYNX", side, limit == null ? "market" : "limit",
                new BigDecimal(quantity), limit == null ? null : new BigDecimal(limit), null, "GTC", status,
                OrderActionState.NONE, null, executions, T0, T0.plusSeconds(60L * minute));
    }

    private static OrderExecution execution(String quantity, String price, int minute, boolean booked) {
        return new OrderExecution(new BigDecimal(quantity), new BigDecimal(price), T0.plusSeconds(60L * minute),
                booked ? ExecutionBookingStatus.BOOKED : ExecutionBookingStatus.NOT_BOOKED);
    }

    private static List<BrokerOrder> first() {
        return List.of(
                order("SYN-1", "SYN_A", OrderDraft.Side.BUY, OrderLifecycleStatus.ACTIVE, "100", "12.5",
                        List.of(execution("25", "12.48", 3, true), execution("15", "12.5", 4, false)), 4),
                order("SYN-2", "SYN_B", OrderDraft.Side.SELL, OrderLifecycleStatus.FILLED, "10", null,
                        List.of(execution("10", "88.1", 2, true)), 2),
                order("SYN-3", "SYN_B", OrderDraft.Side.BUY, OrderLifecycleStatus.CANCELED, "5", "80", List.of(), 1),
                order("SYN-4", "SYN_C", OrderDraft.Side.BUY, OrderLifecycleStatus.REJECTED, "1", "1", List.of(), 0));
    }

    @Test void showsFiltersAndFollowsLiveUpdatesWithoutStaleOrdersAfterReconnect() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        AtomicReference<List<BrokerOrder>> snapshot = new AtomicReference<>(first());
        List<Consumer<List<BrokerOrder>>> streams = new CopyOnWriteArrayList<>();
        List<Consumer<Throwable>> errors = new CopyOnWriteArrayList<>();
        AtomicInteger loads = new AtomicInteger();
        AccountDataPort provider = new AccountDataPort() {
            @Override public List<AccountId> accounts() { return List.of(new AccountId("SYNTHETIC_1234")); }
            @Override public AccountPortfolio portfolio(AccountId account) {
                return new AccountPortfolio(BigDecimal.ZERO, "EUR", Collections.emptyList());
            }
            @Override public List<AccountCash> cash(AccountId account) { return List.of(); }
            @Override public List<BrokerOrder> orders(AccountId account) {
                loads.incrementAndGet();
                return snapshot.get();
            }
            @Override public com.aresstack.aitrader.application.port.Subscription subscribeOrders(AccountId account,
                    Consumer<List<BrokerOrder>> onValue, Consumer<Throwable> onError) {
                streams.add(onValue);
                errors.add(onError);
                return () -> streams.remove(onValue);
            }
        };
        AtomicBoolean connected = new AtomicBoolean();
        BrokerSessionPort broker = new BrokerSessionPort() {
            @Override public void connect() { connected.set(true); }
            @Override public boolean isConnected() { return connected.get(); }
            @Override public void close() { connected.set(false); }
        };
        ConnectionController[] connection = new ConnectionController[1];
        AccountOverviewController[] overview = new AccountOverviewController[1];
        OwnOrdersController[] controller = new OwnOrdersController[1];
        OwnOrdersView[] view = new OwnOrdersView[1];
        Stage[] stage = new Stage[1];
        List<String> picked = new ArrayList<>();
        Workspace desk = new Workspace(WorkspaceState.empty("test", "Test"));
        try {
            onFx(() -> {
                connection[0] = new ConnectionController(broker);
                overview[0] = new AccountOverviewController(provider, connection[0]);
                controller[0] = new OwnOrdersController(provider, overview[0], connection[0]);
                view[0] = new OwnOrdersView(controller[0]);
                view[0].attachPicks(new FxWorkspace(desk, command -> {
                    if (command instanceof WorkspaceCommand.PickInstrument pick) picked.add(pick.instrumentId());
                    return CompletableFuture.completedFuture(CommandResult.ok(desk.state()));
                }));
                stage[0] = new Stage();
                Scene scene = new Scene(view[0], 1180, 460);
                Theme.METAL.apply(scene);
                stage[0].setScene(scene);
                stage[0].show();
                assertEquals("Bitte mit dem Broker verbinden.", status(view[0]));
                connection[0].connect();
                return null;
            });
            await(() -> !streams.isEmpty() && controller[0].orders().size() == 4);
            onFx(() -> {
                TableView<BrokerOrder> table = view[0].table();
                assertEquals(List.of("SYN-1", "SYN-2", "SYN-3", "SYN-4"), ids(table));
                view[0].setFilter(OrderFilter.OPEN);
                assertEquals(List.of("SYN-1"), ids(table));
                view[0].setFilter(OrderFilter.EXECUTED);
                assertEquals(List.of("SYN-1", "SYN-2"), ids(table));
                view[0].setFilter(OrderFilter.CANCELED);
                assertEquals(List.of("SYN-3"), ids(table));
                view[0].setFilter(OrderFilter.REJECTED);
                assertEquals(List.of("SYN-4"), ids(table));
                view[0].setFilter(OrderFilter.ALL);
                view[0].setSelectedInstrument("SYN_B");
                ((javafx.scene.control.ToggleButton) view[0].lookup("#own-orders-only-selected")).setSelected(true);
                assertEquals(List.of("SYN-2", "SYN-3"), ids(table));
                ((javafx.scene.control.ToggleButton) view[0].lookup("#own-orders-only-selected")).setSelected(false);

                table.getSelectionModel().select(0);
                TableView<?> executions = (TableView<?>) view[0].lookup("#own-orders-executions");
                assertEquals(2, executions.getItems().size());
                String detail = ((Label) view[0].lookup("#own-orders-detail")).getText();
                assertTrue(detail.contains("teilweise ausgeführt"), detail);
                assertTrue(detail.contains("40 von 100"), detail);
                assertEquals("zum Teil ausgeführt, Rest wartet", cell(table, 0, "Zustand"));
                assertEquals("12,4875", cell(table, 0, "Ø Ausf.-Preis"));
                assertEquals("Kauf", cell(table, 0, "Seite"));
                // Numbers sort by value, not by their text: 1 < 5 < 10 < 100.
                TableColumn<BrokerOrder, ?> quantity = table.getColumns().stream()
                        .filter(c -> c.getText().equals("Menge")).findFirst().orElseThrow();
                quantity.setSortType(TableColumn.SortType.ASCENDING);
                table.getSortOrder().setAll(quantity);
                assertEquals(List.of("SYN-4", "SYN-3", "SYN-2", "SYN-1"), ids(table));
                table.getSortOrder().clear();
                view[0].setFilter(OrderFilter.OPEN);
                view[0].setFilter(OrderFilter.ALL);
                table.getSelectionModel().select(0);
                table.requestFocus();
                assertEquals(List.of(), picked, "marking an order leaves the other windows alone");
                table.fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "", "",
                        javafx.scene.input.KeyCode.ENTER, false, false, false, false));
                assertEquals(List.of("SYN_A"), picked);
                UiPreview.write(view[0], "orders-metal.png");
                return null;
            });

            // Live: the partially executed order is filled completely.
            List<BrokerOrder> filled = new ArrayList<>(first());
            filled.set(0, order("SYN-1", "SYN_A", OrderDraft.Side.BUY, OrderLifecycleStatus.FILLED, "100", "12.5",
                    List.of(execution("25", "12.48", 3, true), execution("15", "12.5", 4, true),
                            execution("60", "12.5", 6, false)), 6));
            streams.get(0).accept(filled);
            await(() -> controller[0].orders().get(0).status() == OrderLifecycleStatus.FILLED);
            onFx(() -> {
                assertEquals(1, controller[0].changesProperty().get().size());
                assertTrue(controller[0].changesProperty().get().get(0).statusChanged());
                String detail = ((Label) view[0].lookup("#own-orders-detail")).getText();
                assertTrue(detail.contains("vollständig ausgeführt"), detail);
                assertEquals(3, ((TableView<?>) view[0].lookup("#own-orders-executions")).getItems().size());
                view[0].setFilter(OrderFilter.OPEN);
                assertTrue(view[0].table().getItems().isEmpty());
                view[0].setFilter(OrderFilter.ALL);
                return null;
            });

            // The stream breaks off: the orders stay, but panel and chart learn they are outdated.
            AccountId account = new AccountId("SYNTHETIC_1234");
            assertFalse(controller[0].tradeActivity().activity(account).ordersStale());
            errors.get(errors.size() - 1).accept(new IllegalStateException("stream lost"));
            await(() -> "Orderaktualisierung unterbrochen; Stand der letzten Meldung.".equals(status(view[0])));
            onFx(() -> {
                assertEquals(4, controller[0].orders().size());
                assertEquals(com.aresstack.aitrader.application.OwnOrderFeed.Status.INTERRUPTED,
                        controller[0].feedStatusProperty().get());
                return null;
            });
            assertTrue(controller[0].tradeActivity().activity(account).ordersStale());

            // Reconnect: the broker meanwhile has a different list; nothing of the old one may remain.
            onFx(() -> { connection[0].disconnect(); return null; });
            await(() -> controller[0].orders().isEmpty() && streams.isEmpty());
            snapshot.set(List.of(order("SYN-9", "SYN_D", OrderDraft.Side.BUY, OrderLifecycleStatus.ACCEPTED,
                    "3", "7", List.of(), 9)));
            onFx(() -> { connection[0].connect(); return null; });
            await(() -> controller[0].orders().size() == 1 && streams.size() == 1);
            onFx(() -> {
                assertEquals(List.of("SYN-9"), ids(view[0].table()));
                assertTrue(controller[0].changesProperty().get().isEmpty());
                return null;
            });
            assertTrue(loads.get() >= 2);

            // Empty list.
            snapshot.set(List.of());
            onFx(() -> { controller[0].refresh(); return null; });
            await(() -> controller[0].orders().isEmpty() && "Keine Orders.".equals(status(view[0])));
            onFx(() -> {
                view[0].close();
                controller[0].close();
                overview[0].close();
                stage[0].close();
                connection[0].close();
                return null;
            });
        } finally {
            Platform.exit();
        }
    }

    private static String status(OwnOrdersView view) {
        return ((Label) view.lookup("#own-orders-status")).getText();
    }

    private static List<String> ids(TableView<BrokerOrder> table) {
        return table.getItems().stream().map(BrokerOrder::id).toList();
    }

    @SuppressWarnings("unchecked")
    private static String cell(TableView<BrokerOrder> table, int row, String column) {
        return table.getColumns().stream().filter(c -> c.getText().equals(column)).findFirst()
                .map(c -> c.getCellData(row)).map(value -> value instanceof String text ? text
                        : value instanceof BigDecimal number ? demo.ui.fx.account.OrderText.price(number)
                        : String.valueOf(value)).orElseThrow();
    }

    private static void await(java.util.function.BooleanSupplier condition) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (System.nanoTime() < end) {
            if (onFx(condition::getAsBoolean)) return;
            Thread.sleep(20);
        }
        fail("condition not reached");
    }

    private static <T> T onFx(java.util.concurrent.Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<T>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
