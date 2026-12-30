package com.aresstack.aitrader.application.practice;

import com.aresstack.aitrader.application.port.AccountDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * The depots of the bank and the practice accounts behind one port. The account's id alone decides
 * who answers, so the bank is never asked about a practice account and learns nothing of it.
 */
public final class RoutedAccounts implements AccountDataPort {
    private final AccountDataPort bank;
    private final AccountDataPort practice;

    public RoutedAccounts(AccountDataPort bank, AccountDataPort practice) {
        this.bank = Objects.requireNonNull(bank, "bank");
        this.practice = Objects.requireNonNull(practice, "practice");
    }

    private AccountDataPort of(AccountId account) {
        return PracticeAccounts.isPractice(account) ? practice : bank;
    }

    /** The depots of the bank first, then the practice accounts. Fails when the bank cannot be asked. */
    @Override public List<AccountId> accounts() {
        List<AccountId> all = new ArrayList<>(bank.accounts());
        all.removeIf(PracticeAccounts::isPractice);
        all.addAll(practice.accounts());
        return List.copyOf(all);
    }

    @Override public AccountPortfolio portfolio(AccountId account) {
        return of(account).portfolio(account);
    }

    @Override public List<AccountCash> cash(AccountId account) {
        return of(account).cash(account);
    }

    @Override public Subscription subscribePortfolio(AccountId account, Consumer<AccountPortfolio> onValue, Consumer<Throwable> onError) {
        return of(account).subscribePortfolio(account, onValue, onError);
    }

    @Override public Subscription subscribeCash(AccountId account, Consumer<List<AccountCash>> onValue, Consumer<Throwable> onError) {
        return of(account).subscribeCash(account, onValue, onError);
    }

    @Override public List<BrokerOrder> orders(AccountId account) {
        return of(account).orders(account);
    }

    @Override public Subscription subscribeOrders(AccountId account, Consumer<List<BrokerOrder>> onValue, Consumer<Throwable> onError) {
        return of(account).subscribeOrders(account, onValue, onError);
    }
}
