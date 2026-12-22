package com.aresstack.aitrader.application.research.sectors;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.ResearchFocus;
import com.aresstack.aitrader.domain.research.sectors.GroupLevel;
import com.aresstack.aitrader.domain.research.sectors.ReturnPeriod;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The sector views' reading of the focus all research views share ({@link ResearchFocus}):
 * universe, period, selected group and stock, plus the level (sector or industry) the group
 * belongs to. Sectors, map, calendar and screener read and write the same focus, so switching
 * between them keeps all of it. A change made here reaches the listeners once, however many
 * fields of the shared focus it touches. Not thread-safe; views change it on their UI thread.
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

    private final ResearchFocus shared;
    private final Supplier<List<MarketUniverse>> universes;
    private final List<Consumer<State>> listeners = new CopyOnWriteArrayList<>();
    private GroupLevel level = GroupLevel.INDUSTRY;
    private State announced;
    private int batching;

    /** A focus of its own, e.g. for tests. */
    public MarketFocus() {
        this(new ResearchFocus(), MarketUniverse::defaults);
    }

    /**
     * @param universes the universes that can be shown, to give the shared universe id its name
     */
    public MarketFocus(ResearchFocus shared, Supplier<List<MarketUniverse>> universes) {
        this.shared = Objects.requireNonNull(shared, "shared");
        this.universes = Objects.requireNonNull(universes, "universes");
        this.announced = state();
        shared.listen(ignored -> announce());
    }

    public State state() {
        ResearchFocus.State value = shared.state();
        MarketUniverse universe = universes.get().stream().filter(known -> known.id().equals(value.universe())).findFirst()
                .orElseGet(() -> new MarketUniverse(value.universe(), value.universe()));
        return new State(universe, ReturnPeriod.valueOf(value.period().name()), level,
                value.group().isEmpty() ? null : value.group(), value.symbol().isEmpty() ? null : value.symbol());
    }

    public Subscription observe(Consumer<State> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /** A new universe clears group and stock, which belong to the old one. */
    public void universe(MarketUniverse universe) {
        if (universe == null || universe.id().equals(shared.state().universe())) return;
        batch(() -> {
            shared.symbol("");
            shared.group("");
            shared.universe(universe.id());
        });
    }

    public void period(ReturnPeriod period) {
        if (period != null) shared.period(ResearchFocus.Period.valueOf(period.name()));
    }

    /** Select a sector or industry; the selected stock stays only while it is chosen together with it. */
    public void group(GroupLevel groupLevel, String group) {
        batch(() -> {
            level = groupLevel == null ? GroupLevel.INDUSTRY : groupLevel;
            shared.symbol("");
            shared.group(group);
        });
    }

    /** Select a stock within its group; both may be null to clear. */
    public void stock(String symbol, GroupLevel groupLevel, String group) {
        batch(() -> {
            level = groupLevel == null ? GroupLevel.INDUSTRY : groupLevel;
            shared.group(group);
            shared.symbol(symbol);
        });
    }

    private void batch(Runnable change) {
        batching++;
        try {
            change.run();
        } finally {
            batching--;
        }
        announce();
    }

    private void announce() {
        if (batching > 0) return;
        State next = state();
        if (next.equals(announced)) return;
        announced = next;
        for (Consumer<State> listener : listeners) listener.accept(next);
    }
}
