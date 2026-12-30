package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.OrderDraft.Side;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * What the user has chosen in the windows about venues, the order book and trades. There is one choice for all of these
 * windows, whatever security they show, and it is there again after a restart.
 *
 * <p>Thread-safe. Listeners are called on the changing thread and must hand over quickly.
 */
public final class QuoteChoices {
    /**
     * @param side        whether the order in question is a purchase or a sale
     * @param amount      what the order is about; empty until the user names an amount, then the usual stake applies
     * @param currentOnly only venues with a current price are listed
     * @param depthSums   the order book also shows how many pieces there are from the best price up to each one
     * @param depthOrders the order book also shows how many orders stand behind each price
     * @param depthTimes  the order book also shows when each price was made
     */
    public record Values(Side side, Optional<OrderAmount> amount, boolean currentOnly, boolean depthSums, boolean depthOrders, boolean depthTimes) {
        public static final Values FIRST = new Values(Side.BUY, Optional.empty(), false, false, false, false);

        public Values {
            side = side == null ? Side.BUY : side;
            amount = amount == null ? Optional.empty() : amount;
        }

        public Values withSide(Side changed) {
            return new Values(changed, amount, currentOnly, depthSums, depthOrders, depthTimes);
        }

        public Values withAmount(OrderAmount changed) {
            return new Values(side, Optional.ofNullable(changed), currentOnly, depthSums, depthOrders, depthTimes);
        }

        public Values withCurrentOnly(boolean changed) {
            return new Values(side, amount, changed, depthSums, depthOrders, depthTimes);
        }

        public Values withDepthSums(boolean changed) {
            return new Values(side, amount, currentOnly, changed, depthOrders, depthTimes);
        }

        public Values withDepthOrders(boolean changed) {
            return new Values(side, amount, currentOnly, depthSums, changed, depthTimes);
        }

        public Values withDepthTimes(boolean changed) {
            return new Values(side, amount, currentOnly, depthSums, depthOrders, changed);
        }
    }

    /** Where the choices are kept between two runs. */
    public interface Store {
        /** Empty when nothing was kept or it cannot be read. */
        Optional<Values> load();

        void save(Values values);
    }

    private final Store store;
    private final Executor writer;
    private final List<Consumer<Values>> listeners = new CopyOnWriteArrayList<>();
    private Values current;

    /** @param writer runs the saving, so that a click never waits for the disk */
    public QuoteChoices(Store store, Executor writer) {
        this.store = Objects.requireNonNull(store, "store");
        this.writer = Objects.requireNonNull(writer, "writer");
        current = store.load().orElse(Values.FIRST);
    }

    /** Keeps nothing beyond this run. */
    public static QuoteChoices fresh() {
        return new QuoteChoices(new Store() {
            @Override public Optional<Values> load() { return Optional.empty(); }
            @Override public void save(Values values) { }
        }, Runnable::run);
    }

    public synchronized Values current() {
        return current;
    }

    /** Applies a change, tells every window and keeps it. */
    public void change(UnaryOperator<Values> change) {
        Values after;
        synchronized (this) {
            after = Objects.requireNonNull(change.apply(current), "values");
            if (after.equals(current)) return;
            current = after;
        }
        writer.execute(this::save);
        listeners.forEach(listener -> listener.accept(after));
    }

    /** Called with the new choices after every change, until closed. */
    public Subscription onChange(Consumer<Values> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /** Always writes the latest state, so two quick changes cannot overtake each other. */
    private void save() {
        Values latest = current();
        try {
            store.save(latest);
        } catch (RuntimeException failure) {
            System.getLogger(QuoteChoices.class.getName()).log(System.Logger.Level.WARNING, "Auswahl der Kursfenster nicht gespeichert", failure);
        }
    }
}
