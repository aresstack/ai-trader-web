package demo.ui.fx.account;

import com.aresstack.aitrader.application.chart.TradeActivity;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.port.TradeActivityPort;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.AccountPosition;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Own trading activity of the selected account for the charts: positions from the shared
 * account overview, orders and executions from a read-only {@link TradeActivityPort}.
 * Follows account changes, portfolio updates and order streams; never changes an order.
 */
public final class TradeActivityController implements AutoCloseable {
    private final AccountOverviewController accounts;
    private final TradeActivityPort orders;
    private final ReadOnlyObjectWrapper<TradeActivity> activity = new ReadOnlyObjectWrapper<>(TradeActivity.EMPTY);
    private final javafx.beans.value.ChangeListener<AccountId> accountListener =
            (observable, oldValue, value) -> loadOrders(value);
    private final javafx.beans.value.ChangeListener<AccountPortfolio> portfolioListener =
            (observable, oldValue, value) -> publish();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "trade-activity");
        thread.setDaemon(true);
        return thread;
    });
    private TradeActivity orderActivity = TradeActivity.EMPTY;
    private Subscription stream;
    private long version;
    private boolean closed;

    public TradeActivityController(AccountOverviewController accounts, TradeActivityPort orders) {
        this.accounts = accounts;
        this.orders = orders == null ? TradeActivityPort.none() : orders;
        accounts.selectedProperty().addListener(accountListener);
        accounts.portfolioProperty().addListener(portfolioListener);
        loadOrders(accounts.selectedProperty().get());
    }

    /** Orders, executions and positions of the selected account; never {@code null}. */
    public ReadOnlyObjectProperty<TradeActivity> activityProperty() {
        return activity.getReadOnlyProperty();
    }

    private void loadOrders(AccountId account) {
        retireStream();
        long request = ++version;
        orderActivity = TradeActivity.EMPTY;
        publish();
        if (account == null) return;
        worker.submit(() -> {
            try {
                TradeActivity loaded = orders.activity(account);
                Platform.runLater(() -> accept(request, loaded));
            } catch (RuntimeException failure) {
                // Without order data the chart shows positions only.
                Platform.runLater(() -> accept(request, TradeActivity.UNAVAILABLE));
            }
            try {
                Subscription created = orders.subscribe(account,
                        value -> Platform.runLater(() -> accept(request, value)),
                        failure -> Platform.runLater(() -> accept(request, TradeActivity.UNAVAILABLE)));
                Platform.runLater(() -> {
                    if (closed || version != request) worker.submit(created::close);
                    else stream = created;
                });
            } catch (RuntimeException unsupported) {
                // One snapshot per account selection is all this broker offers.
            }
        });
    }

    private void accept(long request, TradeActivity value) {
        if (closed || version != request) return;
        orderActivity = value == null ? TradeActivity.EMPTY : value;
        publish();
    }

    private void publish() {
        if (accounts.practising()) {
            // Its orders and positions are lines that say so and can be moved (PracticeLines); here only the executions.
            List<TradeActivity.Execution> executions = orderActivity.executions().stream().map(fill -> new TradeActivity.Execution(null,
                    fill.instrumentId(), fill.exchangeId(), fill.currency(), fill.side(), fill.quantity(), fill.price(), fill.time(), null)).toList();
            activity.set(new TradeActivity(List.of(), executions, List.of(), orderActivity.orderState()));
            return;
        }
        activity.set(orderActivity.withPositions(positions(accounts.portfolioProperty().get())));
    }

    /** Average cost is taken in the portfolio currency; without one no entry line is drawn. */
    static List<TradeActivity.Position> positions(AccountPortfolio portfolio) {
        if (portfolio == null) return List.of();
        List<TradeActivity.Position> result = new ArrayList<>();
        for (AccountPosition position : portfolio.positions()) {
            if (position == null || position.instrumentId() == null || position.quantity() == null) continue;
            result.add(new TradeActivity.Position(position.instrumentId(), position.quantity(),
                    position.averageCost(), portfolio.currency()));
        }
        return result;
    }

    private void retireStream() {
        Subscription previous = stream;
        stream = null;
        if (previous != null) worker.submit(previous::close);
    }

    @Override public void close() {
        closed = true;
        version++;
        accounts.selectedProperty().removeListener(accountListener);
        accounts.portfolioProperty().removeListener(portfolioListener);
        retireStream();
        worker.shutdown();
    }
}
