package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Something a plan can be carried out with: the share itself, or a product on it together with what one piece
 * costs and brings at any price of the share.
 *
 * @param product  what is bought; {@code null} for a {@link Source#CALCULATED} product, which nobody issues
 * @param name     short, e.g. "Call 180" or the name of the share
 * @param terms    {@code null} for the share
 * @param ask      what one piece costs now, in {@code currency}
 * @param leverage by how many percent it moves with the next percent of the share; 1 for the share itself
 * @param concerns what speaks against it by the rules of thumb, each a few words; empty for a good choice
 */
public record PlanProduct(Source source, TraderProfile.Product kind, InstrumentRef product, String name, DerivativeTerms terms, BigDecimal ask,
                          String currency, double leverage, List<String> concerns, PlanOutlook.Piece piece, PlanOutlook.Fees fees) {
    public enum Source {
        /** The share the plan is about. */
        SHARE,
        /** The search found it for this plan. */
        FOUND,
        /** The user or the plan named it. */
        KNOWN,
        /** A typical product as it would be; issued by nobody, only to see what one would do. */
        CALCULATED
    }

    public PlanProduct {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(piece, "piece");
        Objects.requireNonNull(fees, "fees");
        name = name == null ? "" : name;
        currency = currency == null ? "" : currency;
        concerns = concerns == null ? List.of() : List.copyOf(concerns);
        if ((product == null) != (source == Source.CALCULATED)) throw new IllegalArgumentException("Only a calculated product has no name to order it by.");
    }

    /** Whether it can be bought. */
    public boolean real() {
        return source != Source.CALCULATED;
    }

    /** The last day it is traded; empty for the share and for a product without end. */
    public Optional<LocalDate> lastDay() {
        return terms == null ? Optional.empty() : Optional.ofNullable(terms.valuationDate() == null ? terms.maturity() : terms.valuationDate());
    }

    /** The strike of a warrant, the threshold of a knock-out, the cap of a discount certificate; empty without one. */
    public Optional<BigDecimal> level() {
        return level(terms);
    }

    private static Optional<BigDecimal> level(DerivativeTerms terms) {
        if (terms == null) return Optional.empty();
        BigDecimal level = terms.type().hasBarrier() ? terms.barrier() : terms.strike() != null ? terms.strike() : terms.cap() != null ? terms.cap() : terms.barrier();
        return Optional.ofNullable(level);
    }

    /** Price of the share at which it ends early and is worth nothing or next to it; empty when there is none. */
    public Optional<BigDecimal> knockOut() {
        return terms != null && terms.type().hasBarrier() ? Optional.ofNullable(terms.barrier()) : Optional.empty();
    }

    /** Kind and level, e.g. "Call 180" or "Turbo Long 162,5". */
    public static String name(DerivativeTerms terms) {
        DecimalFormat format = new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.GERMANY));
        return terms.type().label() + level(terms).map(level -> " " + format.format(level)).orElse("");
    }

    /** What a plan with these prices gains and loses with it. */
    public PlanOutlook outlook(PlanLevels levels, int days, TraderProfile limits, BigDecimal chosen) {
        return PlanOutlook.of(levels, days, piece, limits, chosen, fees);
    }

    /** Whether both stand for the same security. */
    public boolean same(PlanProduct other) {
        return other != null && (product == null ? other.product == null && kind == other.kind : other.product != null && product.sameInstrument(other.product));
    }
}
