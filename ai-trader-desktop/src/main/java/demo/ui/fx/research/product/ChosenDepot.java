package demo.ui.fx.research.product;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.application.practice.PracticePosition;
import com.aresstack.aitrader.application.product.Holdings;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import com.aresstack.aitrader.domain.product.Holding;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import demo.ui.fx.account.AccountOverviewController;
import javafx.beans.property.ReadOnlyObjectProperty;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

/**
 * What lies in the account the windows show: the practice account while the user practises, else the depot of the
 * bank. Never both added up, for they are different money.
 */
final class ChosenDepot implements Holdings {
    private final Holdings bank;
    private final PracticeBroker practice;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private volatile AccountId account;
    /** What the practice account holds; null while a depot of the bank is chosen. */
    private volatile List<Held> practised;
    private final AtomicLong turns = new AtomicLong();
    private long latest;

    private ChosenDepot(Holdings bank, PracticeBroker practice, ReadOnlyObjectProperty<AccountId> chosen) {
        this.bank = bank;
        this.practice = practice;
        account = chosen.get();
        practised = read(account);
        chosen.addListener((observable, before, now) -> {
            account = now;
            refresh();
        });
        practice.onReport(reported -> {
            if (reported.equals(account)) refresh();
        });
    }

    /** @param accounts called on the FX thread; without practice accounts there is only the bank */
    static Holdings of(Holdings bank, AccountOverviewController accounts) {
        return accounts == null || accounts.practice().isEmpty() ? bank : new ChosenDepot(bank, accounts.practice().get(), accounts.selectedProperty());
    }

    /** With the fee of the purchase, as the depot window counts; that sum is in euros and says nothing about another currency. */
    static Held held(PracticePosition position) {
        BigDecimal cost = "EUR".equals(position.listing().currency()) ? position.averageCost() : position.entry();
        return new Held(InstrumentRef.of(position.instrument()), new Holding(position.quantity(), Optional.ofNullable(cost)));
    }

    private List<Held> read(AccountId chosen) {
        if (!PracticeAccounts.isPractice(chosen)) return null;
        return practice.accounts().contains(chosen) ? practice.positions(chosen).stream().map(ChosenDepot::held).toList() : List.of();
    }

    /**
     * A new price is no new holding: listeners hear only when pieces or their cost have changed. The practice account
     * is asked without a lock of our own, for it may be holding its own while it reports to another thread.
     */
    private void refresh() {
        long turn = turns.incrementAndGet();
        List<Held> now = read(account);
        synchronized (this) {
            if (turn < latest) return;
            latest = turn;
            if (Objects.equals(now, practised)) return;
            practised = now;
        }
        listeners.forEach(Runnable::run);
    }

    @Override public List<Held> all() {
        List<Held> mine = practised;
        return mine == null ? bank.all() : mine;
    }

    @Override public Optional<String> account() {
        AccountId chosen = account;
        return practised == null ? bank.account() : Optional.ofNullable(chosen).map(AccountId::value);
    }

    @Override public Subscription onChange(Runnable listener) {
        listeners.add(listener);
        Subscription bankToo = bank.onChange(() -> {
            if (practised == null) listener.run();
        });
        return () -> {
            listeners.remove(listener);
            bankToo.close();
        };
    }
}
