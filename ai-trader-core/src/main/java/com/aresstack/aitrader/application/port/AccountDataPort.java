package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import java.util.List;

public interface AccountDataPort {
    List<AccountId> accounts();
    AccountPortfolio portfolio(AccountId account);
    List<AccountCash> cash(AccountId account);

    default Subscription subscribePortfolio(AccountId account,
            java.util.function.Consumer<AccountPortfolio> onValue,
            java.util.function.Consumer<Throwable> onError) {
        throw new UnsupportedOperationException("Portfolio updates are not available.");
    }

    default Subscription subscribeCash(AccountId account,
            java.util.function.Consumer<List<AccountCash>> onValue,
            java.util.function.Consumer<Throwable> onError) {
        throw new UnsupportedOperationException("Cash updates are not available.");
    }
}
