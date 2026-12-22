package com.aresstack.aitrader.domain.events;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Optional;

/**
 * A price drop on an ex-dividend day next to the dividend. Shows the two figures side by side; it
 * does not claim that the dividend explains the drop.
 *
 * @param changePercent        the day's change as delivered, in percent
 * @param basis                whether the delivered prices already have the dividend taken out
 * @param dividend             dividend per share; null when unknown
 * @param dividendPercent      dividend in percent of the previous close; empty when either is unknown
 * @param changeExDividend     the change with the dividend added back, in percent; only for unadjusted
 *                             prices, so an adjusted series is never corrected a second time
 */
public record ExDividendEffect(BigDecimal changePercent, PriceBasis basis, BigDecimal dividend, String currency,
                               Optional<BigDecimal> dividendPercent, Optional<BigDecimal> changeExDividend) {
    /** How the delivered prices treat dividends. */
    public enum PriceBasis {
        /** Prices as traded; the ex-day drop contains the dividend. */
        UNADJUSTED("unbereinigt"),
        /** The provider already took the dividend out of earlier prices. */
        ADJUSTED("bereinigt"),
        /** Not documented; nothing is corrected. */
        UNKNOWN("Bereinigung unbekannt");

        private final String label;

        PriceBasis(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /**
     * @param previousClose close of the day before the ex day in the dividend's currency; null when unknown
     * @param close         close or last price on the ex day; null when unknown
     */
    public static ExDividendEffect of(BigDecimal previousClose, BigDecimal close, BigDecimal dividend, String currency, PriceBasis basis) {
        PriceBasis effectiveBasis = basis == null ? PriceBasis.UNKNOWN : basis;
        boolean prices = previousClose != null && close != null && previousClose.signum() > 0;
        BigDecimal change = prices ? percent(close.subtract(previousClose), previousClose) : null;
        Optional<BigDecimal> dividendPercent = dividend != null && previousClose != null && previousClose.signum() > 0
                ? Optional.of(percent(dividend, previousClose)) : Optional.empty();
        Optional<BigDecimal> exDividend = prices && dividend != null && effectiveBasis == PriceBasis.UNADJUSTED
                ? Optional.of(percent(close.add(dividend).subtract(previousClose), previousClose)) : Optional.empty();
        return new ExDividendEffect(change, effectiveBasis, dividend, currency == null ? "" : currency, dividendPercent, exDividend);
    }

    private static BigDecimal percent(BigDecimal part, BigDecimal whole) {
        return part.multiply(BigDecimal.valueOf(100)).divide(whole, MathContext.DECIMAL64).setScale(2, RoundingMode.HALF_UP);
    }

    /** One line for the list; never a statement about the cause of the drop. */
    public String describe() {
        StringBuilder text = new StringBuilder("Ex-Tag");
        if (dividend != null) text.append(": Dividende ").append(dividend.toPlainString()).append(currency.isEmpty() ? "" : " " + currency);
        dividendPercent.ifPresent(value -> text.append(" (").append(value.toPlainString()).append(" % vom Vortagesschluss)"));
        if (changePercent != null) text.append(", Veränderung ").append(basis.label()).append(' ').append(changePercent.toPlainString()).append(" %");
        changeExDividend.ifPresent(value -> text.append(", mit Dividende ").append(value.toPlainString()).append(" %"));
        if (basis == PriceBasis.ADJUSTED) text.append(", Kurse bereits bereinigt, keine weitere Korrektur");
        if (basis == PriceBasis.UNKNOWN && changePercent != null) text.append(", keine Korrektur");
        return text.toString();
    }
}
