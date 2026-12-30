package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * The running price of one listing for as long as somebody follows it. After an interruption it is asked for again
 * by itself, and the last price stays until then. FX thread only; the broker is asked in the background.
 */
final class LiveQuote implements AutoCloseable {
    private final DesktopContext context;
    private final Consumer<MarketDataSnapshot> changed;
    private final ChangeListener<ConnectionController.State> connected = (property, before, state) -> {
        if (state == ConnectionController.State.CONNECTED) subscribe();
    };
    private final AtomicReference<Arrived> arrived = new AtomicReference<>();

    /** A price on its way to the FX thread and the subscription it belongs to. */
    private record Arrived(MarketDataSnapshot snapshot, long version) {
    }

    private Listing listing;
    private MarketDataSnapshot last;
    private Subscription subscription;
    private long version;
    private boolean closed;

    /** @param changed told on the FX thread about every new price; several that come at once count as one */
    LiveQuote(DesktopContext context, Consumer<MarketDataSnapshot> changed) {
        this.context = context;
        this.changed = changed;
        context.connection().stateProperty().addListener(connected);
    }

    /** Null follows nothing. */
    void follow(Listing next) {
        if (next == null ? listing == null : next.equals(listing)) return;
        listing = next;
        last = null;
        subscribe();
    }

    Listing listing() {
        return listing;
    }

    /** The last price of the followed listing; null while there is none. */
    MarketDataSnapshot last() {
        return last;
    }

    private void subscribe() {
        retire();
        long wanted = ++version;
        Listing target = listing;
        if (closed || target == null || context.connection().state() != ConnectionController.State.CONNECTED) return;
        context.worker().execute(() -> {
            Subscription created;
            try {
                created = context.overview().subscribeMarketData(target, snapshot -> arrive(snapshot, wanted), failure -> { });
            } catch (RuntimeException unavailable) {
                return;
            }
            Platform.runLater(() -> {
                if (closed || version != wanted) context.worker().execute(created::close);
                else subscription = created;
            });
        });
    }

    private void arrive(MarketDataSnapshot snapshot, long wanted) {
        Arrived next = new Arrived(snapshot, wanted);
        // A straggler of the listing before must not push aside the first price of this one.
        if (arrived.getAndUpdate(before -> before != null && before.version() > wanted ? before : next) != null) return;
        Platform.runLater(() -> {
            Arrived newest = arrived.getAndSet(null);
            if (closed || newest == null || newest.version() != version) return;
            last = newest.snapshot();
            changed.accept(last);
        });
    }

    private void retire() {
        Subscription previous = subscription;
        subscription = null;
        if (previous != null) context.worker().execute(previous::close);
    }

    @Override public void close() {
        closed = true;
        version++;
        context.connection().stateProperty().removeListener(connected);
        retire();
    }
}
