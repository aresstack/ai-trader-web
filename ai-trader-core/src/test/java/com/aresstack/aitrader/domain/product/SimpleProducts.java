package com.aresstack.aitrader.domain.product;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.product.ProductSituation.Prices;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductCurve;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;

/** For tests: a share at 100, products with a tenth of it and a curve simple enough to check every figure in the head. */
public final class SimpleProducts {
    public static final LocalDate TODAY = LocalDate.of(2026, 3, 2);
    public static final Instrument PRODUCT = new Instrument("DEMO-W", "Demo W", "", "EUR", "", "", null, List.of(), "", "Optionsschein");
    public static final Instrument SHARE = new Instrument("DEMO-A", "Demo Industrie AG", "", "EUR", "", "", null, List.of(), "", "Aktie");
    public static final double START = 100;
    /** Time value of one piece, gone on the last day. */
    public static final double TIME = 0.5;

    public static DerivativeTerms terms(ProductType type, String strike, String cap, String barrier, Integer days) {
        LocalDate end = days == null ? null : TODAY.plusDays(days);
        return new DerivativeTerms(InstrumentRef.of(PRODUCT), type, Optional.empty(), "EUR", "EUR", number(strike), number(cap), number(barrier), new BigDecimal("0.1"),
                end, end, null, false, false, "", null, "Test", Instant.EPOCH);
    }

    public static BigDecimal number(String text) {
        return text == null ? null : new BigDecimal(text);
    }

    /** The payout plus a time value that fades evenly. */
    public static ProductCurve curve(DerivativeTerms terms, Integer days) {
        return new ProductCurve() {
            @Override public DerivativeTerms terms() { return terms; }
            @Override public double start() { return START; }
            @Override public double price() { return worth(START, 0, 0, false); }
            @Override public double spread() { return 0.02; }
            @Override public OptionalInt days() { return days == null ? OptionalInt.empty() : OptionalInt.of(days); }
            @Override public OptionalDouble volatility() { return OptionalDouble.empty(); }
            @Override public boolean volatilityFitted() { return false; }
            @Override public double worth(double underlying, int day, double shift, boolean touched) {
                if (terms.type().hasBarrier() && (touched || beyondBarrier(underlying))) return 0;
                double sign = terms.type().gainsWhenUnderlyingRises() ? 1 : -1;
                double reached = terms.cap() == null ? underlying : sign > 0 ? Math.min(underlying, terms.cap().doubleValue()) : Math.max(underlying, terms.cap().doubleValue());
                double inner = Math.max(0, sign * (reached - terms.strike().doubleValue())) / 10;
                return inner + (days == null || day >= days ? 0 : TIME * (1 - day / (double) days));
            }
        };
    }

    public static ProductSituation situation(DerivativeTerms terms, Integer days, Holding holding) {
        ProductLink link = ProductLink.searching(PRODUCT).withTerms(terms, Optional.empty(), Instant.EPOCH).to(SHARE, Optional.empty());
        ProductCurve curve = curve(terms, days);
        return new ProductSituation(link, holding, new Prices(BigDecimal.valueOf(curve.price() - 0.01), BigDecimal.valueOf(curve.price() + 0.01), new BigDecimal("100"), null), curve, "", TODAY);
    }

    public static Holding pieces(int quantity, String cost) {
        return new Holding(BigDecimal.valueOf(quantity), Optional.ofNullable(number(cost)));
    }

    private SimpleProducts() {
    }
}
