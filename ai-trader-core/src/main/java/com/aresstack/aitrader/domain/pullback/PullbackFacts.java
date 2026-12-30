package com.aresstack.aitrader.domain.pullback;

import java.time.LocalDate;

/**
 * What is known about the company beyond its price. Everything may be missing.
 *
 * @param nextReport      day of the next quarterly figures; null when unknown
 * @param reportConfirmed whether the company confirmed that day
 * @param equityRatio     equity in percent of the balance sheet total; null when unknown or, as for
 *                        banks and insurers, without meaning
 * @param equityPeriod    the period that figure belongs to, e.g. "2025"
 * @param insiders        reported insider trades of the last months; null when none are known
 */
public record PullbackFacts(LocalDate nextReport, boolean reportConfirmed, Double equityRatio, String equityPeriod, Insiders insiders) {
    public static final PullbackFacts NONE = new PullbackFacts(null, false, null, "", null);

    /**
     * Trades of a company's own managers on the open market.
     *
     * @param since    first day looked at
     * @param bought   what the buyers paid; 0 when nobody bought
     * @param sold     what the sellers received; 0 when nobody sold
     */
    public record Insiders(LocalDate since, int buyers, double bought, int sellers, double sold, String currency) { }

    public PullbackFacts {
        equityPeriod = equityPeriod == null ? "" : equityPeriod;
    }
}
