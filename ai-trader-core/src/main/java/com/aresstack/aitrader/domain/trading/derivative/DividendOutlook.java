package com.aresstack.aitrader.domain.trading.derivative;

import com.aresstack.aitrader.domain.trading.DataQuality;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * What an underlying is expected to pay out during a product's remaining term. Either single
 * payments with their ex-days or, when no day is known, an annual yield. An outlook without both
 * says that nothing is known; it never means that nothing will be paid.
 *
 * @param payments dividends with ex-day inside the asked period, in the underlying's currency, oldest first
 * @param yield    annual dividend yield as a fraction, e.g. 0.03; {@code null} unless used instead of payments
 * @param source   where the figures come from, for display
 * @param quality  how far the figures can be trusted; {@link DataQuality#UNAVAILABLE} when nothing is known
 * @param note     what was assumed or why nothing is known
 */
public record DividendOutlook(List<Payment> payments, BigDecimal yield, String source, DataQuality quality, String note) {
    /**
     * @param exDay     first day the underlying trades without the dividend
     * @param amount    dividend per unit of the underlying
     * @param estimated whether day or amount were derived from an earlier year instead of announced
     */
    public record Payment(LocalDate exDay, BigDecimal amount, boolean estimated) {
    }

    public DividendOutlook {
        payments = payments == null ? List.of() : List.copyOf(payments);
        source = source == null ? "" : source;
        quality = quality == null ? DataQuality.UNAVAILABLE : quality;
        note = note == null ? "" : note;
    }

    public static DividendOutlook unknown(String reason) {
        return new DividendOutlook(List.of(), null, "", DataQuality.UNAVAILABLE, reason);
    }

    /** Known that no dividend falls into the period. */
    public static DividendOutlook nothingDue(String source, DataQuality quality, String note) {
        return new DividendOutlook(List.of(), null, source, quality, note);
    }

    public boolean known() {
        return quality != DataQuality.UNAVAILABLE;
    }

    public boolean estimated() {
        return yield != null || payments.stream().anyMatch(Payment::estimated);
    }
}
