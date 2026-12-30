package com.aresstack.aitrader.application.pullback;

import com.aresstack.aitrader.domain.pullback.PullbackFacts;
import com.aresstack.aitrader.domain.pullback.PullbackStock;

import java.time.LocalDate;
import java.util.List;

/** What is known about a company besides its prices. */
public interface PullbackCompanies {
    /**
     * A dividend that was paid out: from this day on a share is worth that much less.
     *
     * @param amount   per share, in {@code currency}
     */
    record ExDividend(LocalDate day, double amount, String currency, String source, String url) { }

    /** The dividends that went off between the two days, both included; from memory, at once. */
    List<ExDividend> dividends(PullbackStock stock, LocalDate from, LocalDate to);

    /**
     * Next figures, balance sheet and insider trades.
     *
     * @param thorough true to ask the sources, which may take a while; false for what is in memory
     */
    PullbackFacts facts(PullbackStock stock, boolean thorough);

    static PullbackCompanies none() {
        return new PullbackCompanies() {
            @Override public List<ExDividend> dividends(PullbackStock stock, LocalDate from, LocalDate to) {
                return List.of();
            }

            @Override public PullbackFacts facts(PullbackStock stock, boolean thorough) {
                return PullbackFacts.NONE;
            }
        };
    }
}
