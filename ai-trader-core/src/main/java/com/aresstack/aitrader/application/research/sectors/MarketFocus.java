package com.aresstack.aitrader.application.research.sectors;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.research.sectors.GroupLevel;
import com.aresstack.aitrader.domain.research.sectors.ReturnPeriod;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * What the market overview currently looks at: universe, period and the selected group and stock.
 * Sectors, map, calendar and screener share one focus, so switching between them keeps all of it.
 * Not thread-safe; views change it on their UI thread.
 */
public final class MarketFocus {
    /**
     * @param group  selected sector or industry, null for none
     * @param level  level of {@code group}
     * @param symbol selected stock, null for none
     */
    public record State(MarketUniverse universe, ReturnPeriod period, GroupLevel level, String group, String symbol) {
        public State {
            Objects.requireNonNull(universe, "universe");
            Objects.requireNonNull(period, "period");
            level = level == null ? GroupLevel.INDUSTRY : level;
        }
    }

    private State state = new State(MarketUniverse.SP500, ReturnPeriod.DAY, GroupLevel.INDUSTRY, null, null);
    private final List<Consumer<State>> listeners = new CopyOnWriteArrayList<>();

    public State state() {
        return state;
    }

    public Subscription observe(Consumer<State> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /** A new universe clears group and stock, which belong to the old one. */
    public void universe(MarketUniverse universe) {
        if (universe == null || universe.equals(state.universe())) return;
        set(new State(universe, state.period(), state.level(), null, null));
    }

    public void period(ReturnPeriod period) {
        if (period == null || period == state.period()) return;
        set(new State(state.universe(), period, state.level(), state.group(), state.symbol()));
    }

    /** Select a sector or industry; the selected stock stays only while it is chosen together with it. */
    public void group(GroupLevel level, String group) {
        set(new State(state.universe(), state.period(), level, group, null));
    }

    /** Select a stock within its industry; both may be null to clear. */
    public void stock(String symbol, GroupLevel level, String group) {
        set(new State(state.universe(), state.period(), level, group, symbol));
    }

    private void set(State next) {
        if (next.equals(state)) return;
        state = next;
        for (Consumer<State> listener : listeners) listener.accept(next);
    }
}
