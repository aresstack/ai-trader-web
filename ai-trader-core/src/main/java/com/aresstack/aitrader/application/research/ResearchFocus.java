package com.aresstack.aitrader.application.research;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * What the research views look at together: universe, period and the selected stock. Switching
 * between sectors, map, calendar and screener keeps these, because every view reads and writes
 * the same focus. Free of any UI toolkit; listeners are called on the thread that made the change.
 */
public final class ResearchFocus {
    /** Periods every research view offers; a view that cannot serve one says so instead of guessing. */
    public enum Period {
        DAY("1 Tag"), WEEK("1 Woche"), MONTH("1 Monat");

        private final String label;

        Period(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /**
     * @param universe identifier of the stock universe, e.g. {@code "sp500"}
     * @param symbol   ticker of the selected stock in that universe; empty when none is selected
     * @param group    selected sector or industry; empty when none is selected
     */
    public record State(String universe, Period period, String symbol, String group) {
        public State {
            universe = universe == null || universe.isBlank() ? DEFAULT_UNIVERSE : universe;
            period = period == null ? Period.DAY : period;
            symbol = symbol == null ? "" : symbol.trim();
            group = group == null ? "" : group.trim();
        }
    }

    @FunctionalInterface
    public interface Listener {
        void focusChanged(State state);
    }

    public static final String DEFAULT_UNIVERSE = "sp500";

    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private volatile State state = new State(DEFAULT_UNIVERSE, Period.DAY, "", "");

    public State state() {
        return state;
    }

    public void universe(String universe) {
        change(new State(universe, state.period(), state.symbol(), state.group()));
    }

    public void period(Period period) {
        change(new State(state.universe(), period, state.symbol(), state.group()));
    }

    public void symbol(String symbol) {
        change(new State(state.universe(), state.period(), symbol, state.group()));
    }

    public void group(String group) {
        change(new State(state.universe(), state.period(), state.symbol(), group));
    }

    private void change(State next) {
        if (next.equals(state)) return;
        state = next;
        for (Listener listener : listeners) listener.focusChanged(next);
    }

    /** @return call it to stop listening */
    public Runnable listen(Listener listener) {
        listeners.add(Objects.requireNonNull(listener, "listener"));
        return () -> listeners.remove(listener);
    }
}
