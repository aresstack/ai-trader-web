package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.livetrading.AcceptanceResult;
import com.aresstack.aitrader.domain.livetrading.BankApproval;
import com.aresstack.aitrader.domain.livetrading.BankChallenge;
import com.aresstack.aitrader.domain.livetrading.TradeQuote;

/**
 * Binding acceptance of a LiveTrading quote. Only {@code LiveTrading} calls this port, and only
 * after an explicit preview, the user's confirmation and the bank's approval. No adapter ships
 * with an enabled implementation until the broker contract has been verified.
 */
public interface QuoteAcceptancePort {
    boolean available();

    /** Ask the bank for an approval challenge (e.g. photoTAN) for accepting this quote. */
    BankChallenge requestApproval(TradeQuote quote);

    AcceptanceResult accept(TradeQuote quote, BankChallenge challenge, BankApproval approval);

    static QuoteAcceptancePort disabled() {
        return new QuoteAcceptancePort() {
            @Override public boolean available() { return false; }
            @Override public BankChallenge requestApproval(TradeQuote quote) {
                throw new UnsupportedOperationException("Annahme von Quotes ist nicht freigeschaltet.");
            }
            @Override public AcceptanceResult accept(TradeQuote quote, BankChallenge challenge, BankApproval approval) {
                throw new UnsupportedOperationException("Annahme von Quotes ist nicht freigeschaltet.");
            }
        };
    }
}
