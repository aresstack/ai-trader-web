package com.aresstack.aitrader.domain.practice;

import com.aresstack.aitrader.domain.AccountId;

/**
 * Tells practice accounts from real ones by their id alone. Every place that routes an account
 * asks here, so a practice account can never be taken for a depot of the bank and the other way
 * round: the bank's ids never carry this prefix, and no practice account exists without it.
 */
public final class PracticeAccounts {
    private static final String PREFIX = "UEBUNG-";

    private PracticeAccounts() {
    }

    public static boolean isPractice(AccountId account) {
        return account != null && isPractice(account.value());
    }

    public static boolean isPractice(String accountId) {
        return accountId != null && accountId.startsWith(PREFIX);
    }

    /** The id of the practice account with this running number, starting at 1. */
    public static AccountId numbered(int number) {
        if (number < 1) throw new IllegalArgumentException("Practice accounts are numbered from 1.");
        return new AccountId(PREFIX + number);
    }

    /** The running number inside an id; 0 for an id that is no practice account. */
    public static int numberOf(AccountId account) {
        if (!isPractice(account)) return 0;
        try {
            return Integer.parseInt(account.value().substring(PREFIX.length()));
        } catch (NumberFormatException foreign) {
            return 0;
        }
    }
}
