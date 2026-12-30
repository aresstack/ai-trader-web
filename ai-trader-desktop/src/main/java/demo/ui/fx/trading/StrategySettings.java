package demo.ui.fx.trading;

import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/**
 * The numbers the user has changed in the rules of the strategies. There is one set of them, so two windows never
 * check the same strategy with different numbers. Used on the JavaFX thread.
 */
final class StrategySettings {
    private static final String KEY = "strategies.settings";

    private final WindowMemory memory;
    private final Function<String, Optional<StrategySpec>> standards;
    private final Map<String, StrategySpec> changed = new LinkedHashMap<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    /** @param standards the usual numbers of a strategy; empty for one that is gone */
    StrategySettings(WindowMemory memory, Function<String, Optional<StrategySpec>> standards) {
        this.memory = memory;
        this.standards = standards;
        for (StrategySpec kept : memory.read(KEY, StrategySpec[].class).orElse(new StrategySpec[0])) {
            if (standards.apply(kept.strategyId()).isPresent()) changed.put(kept.strategyId(), kept);
        }
    }

    /** What differs from the usual numbers, by strategy. */
    Map<String, StrategySpec> changed() {
        return Map.copyOf(changed);
    }

    Optional<StrategySpec> standard(String strategyId) {
        return standards.apply(strategyId);
    }

    Optional<StrategySpec> of(String strategyId) {
        return Optional.ofNullable(changed.get(strategyId)).or(() -> standard(strategyId));
    }

    void change(StrategySpec spec) {
        boolean usual = standard(spec.strategyId()).filter(standard -> standard.parameters().equals(spec.parameters())).isPresent();
        if (usual) changed.remove(spec.strategyId());
        else changed.put(spec.strategyId(), spec);
        keep();
    }

    /** Back to the usual numbers everywhere. */
    void reset() {
        changed.clear();
        keep();
    }

    private void keep() {
        memory.keep(KEY, changed.isEmpty() ? null : changed.values().toArray(new StrategySpec[0]));
        listeners.forEach(Runnable::run);
    }

    /** @return what ends the listening */
    Runnable onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }
}
