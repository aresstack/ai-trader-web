package com.aresstack.aitrader.application.currency;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.PositionValuation;
import com.aresstack.aitrader.domain.trading.FifoLots;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.history.ImportedTrade;
import com.aresstack.aitrader.domain.trading.history.PositionGroup;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * The purchases of the bank's depots, from the trades the user has imported: the bank itself does not say when a
 * position was bought. They count only when they explain every piece in the depot.
 *
 * <p>The history lies on the disk, so it is read in the background and again when it is asked for a minute later.
 */
public final class ImportedPurchases implements DepotCurrency.Purchases {
    private static final System.Logger LOG = System.getLogger(ImportedPurchases.class.getName());
    private static final Duration LASTS = Duration.ofMinutes(1);

    private final Supplier<List<PositionGroup>> history;
    private final Executor worker;
    private final Clock clock;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private volatile List<PositionGroup> open = List.of();
    private Instant asked;

    /** @param history the imported trades grouped to positions; may block and fail */
    public ImportedPurchases(Supplier<List<PositionGroup>> history, Executor worker, Clock clock) {
        this.history = Objects.requireNonNull(history, "history");
        this.worker = Objects.requireNonNull(worker, "worker");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override public List<CurrencySplit.Purchase> of(AccountId account, PositionValuation position) {
        refresh();
        InstrumentRef security = DepotCurrency.reference(position);
        BigDecimal quantity = position.position().quantity();
        List<PositionGroup> same = open.stream().filter(group -> group.instrument().sameInstrument(security)).toList();
        // One account of the import explains the position alone, or the depot holds what all of them bought.
        List<PositionGroup> fitting = same.stream().filter(group -> group.openQuantity().compareTo(quantity) == 0).findFirst().map(List::of).orElse(same);
        BigDecimal explained = fitting.stream().map(PositionGroup::openQuantity).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (fitting.isEmpty() || explained.compareTo(quantity) != 0) return List.of();
        List<CurrencySplit.Purchase> purchases = new ArrayList<>();
        Set<String> currencies = new HashSet<>();
        for (PositionGroup group : fitting) {
            for (FifoLots.Lot lot : group.openLots()) {
                ImportedTrade trade = group.legs().stream().map(PositionGroup.Leg::trade).filter(leg -> leg.id().equals(lot.reference())).findFirst().orElseThrow();
                Optional<LocalDate> day = Stream.of(trade.tradeDate(), trade.bookingDate(), trade.taxDate()).filter(Objects::nonNull).findFirst();
                // Several purchases are weighed by their money, so all of it has to be stated, and in one currency.
                if (day.isEmpty() || lot.cost().signum() <= 0 || trade.turnover() != null && currencies.add(trade.turnover().currency()) && currencies.size() > 1) return List.of();
                purchases.add(new CurrencySplit.Purchase(day.get(), lot.quantity(), lot.cost()));
            }
        }
        return purchases;
    }

    private void refresh() {
        synchronized (this) {
            Instant now = clock.instant();
            if (asked != null && Duration.between(asked, now).compareTo(LASTS) < 0) return;
            asked = now;
        }
        worker.execute(() -> {
            List<PositionGroup> read;
            try {
                read = history.get().stream().filter(group -> !group.closed()).toList();
            } catch (RuntimeException failure) {
                LOG.log(System.Logger.Level.WARNING, "Eingelesene Umsätze lassen sich nicht lesen, der Währungsanteil im Depot bleibt offen.", failure);
                return;
            }
            if (read.equals(open)) return;
            open = read;
            listeners.forEach(Runnable::run);
        });
    }

    @Override public Subscription onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }
}
