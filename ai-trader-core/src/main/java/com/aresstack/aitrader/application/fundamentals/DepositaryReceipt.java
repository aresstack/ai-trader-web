package com.aresstack.aitrader.application.fundamentals;

import java.util.Locale;

/**
 * Tells a depositary receipt from a share. A foreign company with an American ISIN trades as a receipt, which may stand
 * for several of its shares or for a part of one (one receipt of TSMC for five shares). The number of its shares and what
 * it states per share then say nothing about the price of the receipt; only totals of the whole company compare.
 */
public final class DepositaryReceipt {
    private DepositaryReceipt() {
    }

    /**
     * @param isin     of the security; empty or null when unknown
     * @param reported currency the company states its figures in; empty when unknown
     */
    public static boolean of(String isin, String reported) {
        return isin != null && isin.strip().toUpperCase(Locale.ROOT).startsWith("US") && !reported.isEmpty() && !reported.equals("USD");
    }
}
