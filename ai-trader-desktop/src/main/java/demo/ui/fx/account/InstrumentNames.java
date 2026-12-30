package demo.ui.fx.account;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.practice.PracticeInstrument;
import javafx.application.Platform;

import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

/**
 * Names for lists that only know the id of an instrument, such as the orders of the bank. A practice
 * account knows its instruments itself; the others are asked for once, and the list is told when a name
 * has arrived. Used on the FX thread.
 */
public final class InstrumentNames {
    private final AccountOverviewController accounts;
    private final MarketOverview market;
    private final Executor worker;
    /** What was asked for, empty where the market knows no such instrument. */
    private final Map<String, Optional<Instrument>> known = new ConcurrentHashMap<>();
    private final Set<String> asked = new HashSet<>();
    /** What could not be reached is tried again after a while. */
    private static final long AGAIN_NANOS = 60_000_000_000L;
    private final Map<String, Long> unreachable = new ConcurrentHashMap<>();
    private Runnable changed = () -> { };

    /** @param market asked for the names; null when only practice accounts are to be named */
    public InstrumentNames(AccountOverviewController accounts, MarketOverview market, Executor worker) {
        this.accounts = accounts;
        this.market = market;
        this.worker = worker;
    }

    /** Called on the FX thread when names have arrived that were not known when they were asked for. */
    public void onChange(Runnable handler) {
        changed = handler;
    }

    /** The name, or a dash while it is on its way; the id only when nobody knows a name. */
    public String name(String instrumentId) {
        if (instrumentId == null || instrumentId.isBlank()) return OrderText.MISSING;
        Optional<Instrument> practice = practised(instrumentId);
        if (practice.isPresent()) return practice.get().name();
        Optional<Instrument> found = known.get(instrumentId);
        if (found != null) return found.map(Instrument::name).filter(text -> !text.isBlank()).orElse(instrumentId);
        if (market == null) return instrumentId;
        Long failed = unreachable.get(instrumentId);
        if (failed != null && System.nanoTime() - failed > AGAIN_NANOS) asked.remove(instrumentId);
        if (asked.add(instrumentId)) worker.execute(() -> ask(instrumentId));
        return failed == null ? "…" : instrumentId;
    }

    /** The instrument itself, once its name is known. */
    public Optional<Instrument> instrument(String instrumentId) {
        if (instrumentId == null || instrumentId.isBlank()) return Optional.empty();
        return practised(instrumentId).or(() -> known.getOrDefault(instrumentId, Optional.empty()));
    }

    private Optional<Instrument> practised(String instrumentId) {
        return accounts == null ? Optional.empty() : accounts.practiceInstrument(instrumentId).map(PracticeInstrument::instrument);
    }

    private void ask(String instrumentId) {
        try {
            known.put(instrumentId, market.instrument(instrumentId));
            unreachable.remove(instrumentId);
        } catch (RuntimeException failure) {
            unreachable.put(instrumentId, System.nanoTime());
        }
        Platform.runLater(() -> changed.run());
    }
}
