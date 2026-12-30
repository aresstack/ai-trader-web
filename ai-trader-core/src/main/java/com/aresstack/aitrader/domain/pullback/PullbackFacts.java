package com.aresstack.aitrader.domain.pullback;

import java.time.LocalDate;
import java.util.Objects;

/**
 * What is known about the company beyond its price. Everything may be missing.
 *
 * @param nextReport      day of the next quarterly figures; null when unknown
 * @param reportConfirmed whether the company confirmed that day
 * @param equityRatio     equity in percent of the balance sheet total; null when unknown or, as for
 *                        banks and insurers, without meaning
 * @param equityPeriod    the period that figure belongs to, e.g. "2025"
 * @param insiders        reported insider trades of the last months; null when none are known
 * @param business        what the company earned lately; null when unknown
 */
public record PullbackFacts(LocalDate nextReport, boolean reportConfirmed, Double equityRatio, String equityPeriod, Insiders insiders, Business business) {
    public static final PullbackFacts NONE = new PullbackFacts(null, false, null, "", null);

    /**
     * Trades of a company's own managers on the open market.
     *
     * @param since    first day looked at
     * @param bought   what the buyers paid; 0 when nobody bought
     * @param sold     what the sellers received; 0 when nobody sold
     */
    public record Insiders(LocalDate since, int buyers, double bought, int sellers, double sold, String currency) { }

    /**
     * Profit of the last twelve months.
     *
     * @param profit negative for a loss
     * @param growth of the newest profit against the one a year earlier, in percent; null when unknown
     * @param until  last day the figures cover; null when the source names none
     */
    public record Business(double profit, String currency, Double growth, LocalDate until, String source) {
        public Business {
            currency = currency == null ? "" : currency;
            source = Objects.requireNonNullElse(source, "");
        }
    }

    public PullbackFacts {
        equityPeriod = equityPeriod == null ? "" : equityPeriod;
    }

    public PullbackFacts(LocalDate nextReport, boolean reportConfirmed, Double equityRatio, String equityPeriod, Insiders insiders) {
        this(nextReport, reportConfirmed, equityRatio, equityPeriod, insiders, null);
    }

    /** The same with a day for the next figures. */
    public PullbackFacts reporting(LocalDate day, boolean confirmed) {
        return new PullbackFacts(day, confirmed, equityRatio, equityPeriod, insiders, business);
    }
}
