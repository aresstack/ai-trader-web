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
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import java.util.stream.Collectors;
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
    private volatile Imported imported = new Imported(Set.of(), List.of());
    private Instant asked;

    /**
     * What the import knows.
     *
     * @param accounts the names of all accounts in the files, as {@link #name(String)} writes them
     * @param open     the positions with pieces left
     */
    private record Imported(Set<String> accounts, List<PositionGroup> open) {
    }

    /** @param history the imported trades grouped to positions, their amounts converted where that is possible; may block and fail */
    public ImportedPurchases(Supplier<List<PositionGroup>> history, Executor worker, Clock clock) {
        this.history = Objects.requireNonNull(history, "history");
        this.worker = Objects.requireNonNull(worker, "worker");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override public List<CurrencySplit.Purchase> of(AccountId account, PositionValuation position) {
        refresh();
        List<CurrencySplit.Purchase> purchases = new ArrayList<>();
        boolean comparable = true;
        for (PositionGroup group : explaining(account, DepotCurrency.reference(position), position.position().quantity())) {
            for (FifoLots.Lot lot : group.openLots()) {
                ImportedTrade trade = group.legs().stream().map(PositionGroup.Leg::trade).filter(leg -> leg.id().equals(lot.reference())).findFirst().orElseThrow();
                Optional<LocalDate> day = Stream.of(trade.tradeDate(), trade.bookingDate(), trade.taxDate()).filter(Objects::nonNull).findFirst();
                if (day.isEmpty() || lot.cost().signum() <= 0) return List.of();
                comparable &= trade.turnover() != null && trade.turnover().currency().equals(position.currency());
                purchases.add(new CurrencySplit.Purchase(day.get(), lot.quantity(), lot.cost()));
            }
        }
        // One purchase has the rate of its day. Several are weighed by their money, so all of it has to be stated, in the currency of the depot.
        return purchases.size() > 1 && !comparable ? List.of() : purchases;
    }

    /**
     * The imported positions that explain every piece in the depot, none when that is not certain. Where the files
     * name this depot, trades of another one do not count. A file may name none, and the bank may name its depots
     * differently than its files do; then the number of pieces decides, unless it fits more than one.
     */
    private List<PositionGroup> explaining(AccountId account, InstrumentRef security, BigDecimal quantity) {
        Imported known = imported;
        String depot = account == null ? "" : name(account.value());
        boolean named = known.accounts().contains(depot);
        List<PositionGroup> same = known.open().stream().filter(group -> group.instrument().sameInstrument(security))
                .filter(group -> !named || group.account().isBlank() || name(group.account()).equals(depot)).toList();
        List<PositionGroup> alone = same.stream().filter(group -> group.openQuantity().compareTo(quantity) == 0).toList();
        if (alone.size() > 1 && named) alone = alone.stream().filter(group -> name(group.account()).equals(depot)).toList();
        if (alone.size() == 1) return alone;
        // The depot may hold what all of them bought: its files need not all name it.
        BigDecimal together = same.stream().map(PositionGroup::openQuantity).reduce(BigDecimal.ZERO, BigDecimal::add);
        return alone.isEmpty() && together.compareTo(quantity) == 0 ? same : List.of();
    }

    /** The name of an account without the blanks and signs that one place writes and another leaves out. */
    private static String name(String account) {
        return account.replaceAll("[^\\p{L}\\p{N}]", "").toUpperCase(Locale.ROOT);
    }

    /** New trades were imported: read them now, not only after the usual minute. */
    public void readAgain() {
        synchronized (this) {
            asked = null;
        }
        refresh();
    }

    private void refresh() {
        synchronized (this) {
            Instant now = clock.instant();
            if (asked != null && Duration.between(asked, now).compareTo(LASTS) < 0) return;
            asked = now;
        }
        worker.execute(() -> {
            Imported read;
            try {
                List<PositionGroup> all = history.get();
                read = new Imported(all.stream().map(group -> name(group.account())).filter(name -> !name.isEmpty()).collect(Collectors.toUnmodifiableSet()),
                        all.stream().filter(group -> !group.closed()).toList());
            } catch (RuntimeException failure) {
                LOG.log(System.Logger.Level.WARNING, "Eingelesene Umsätze lassen sich nicht lesen, der Währungsanteil im Depot bleibt offen.", failure);
                return;
            }
            if (read.equals(imported)) return;
            imported = read;
            listeners.forEach(Runnable::run);
        });
    }

    @Override public Subscription onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }
}
