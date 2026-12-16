package demo.ui.fx.account;

import com.aresstack.aitrader.domain.AccountId;

/** Format the account identifier for local presentation only. */
public final class AccountDisplay {
    private AccountDisplay() {}

    public static String identifier(AccountId account) {
        return account == null ? "-" : account.value();
    }
}