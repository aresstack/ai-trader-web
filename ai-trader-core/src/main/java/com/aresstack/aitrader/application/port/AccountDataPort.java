package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import java.util.List;

public interface AccountDataPort {
    List<AccountId> accounts();
    AccountPortfolio portfolio(AccountId account);
    List<AccountCash> cash(AccountId account);
}
