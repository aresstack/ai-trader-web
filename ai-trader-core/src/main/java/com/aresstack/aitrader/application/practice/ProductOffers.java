package com.aresstack.aitrader.application.practice;

import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.application.finder.FittingProducts.Request;
import com.aresstack.aitrader.application.finder.UsualExpectation;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Which products on a share are offered for the practice account, and with which entries one of them goes into the
 * order ticket. Nobody has to fill in anything: kinds, money and time come from "Mein Handel", and a price pointed at
 * in a chart says where the user expects the share to go.
 */
public final class ProductOffers {
    /** Nobody reads more in a menu, and every kind is another question to the provider. */
    private static final int KINDS = 3;
    /** Nearer than this, the difference between ask and bid eats what the move brings. */
    private static final double NEAREST = 0.02;
    /** Further away than this nobody expects a share within weeks; the chart was only zoomed out. */
    private static final double FURTHEST = 0.40;

    /**
     * Where somebody expects the share to go: the target entered for the share itself, or a price {@link #meant} in a chart.
     *
     * @param now  what the share costs at the moment, in the same currency
     * @param stop where the user gives up; {@code null} when nothing was said about it
     */
    public record Pointed(BigDecimal price, BigDecimal now, String currency, BigDecimal stop) {
        public Pointed(BigDecimal price, BigDecimal now, String currency) {
            this(price, now, currency, null);
        }

        private double move() {
            return price.doubleValue() / now.doubleValue() - 1;
        }

        /** Whether it says something about the way the share takes. */
        private boolean target() {
            double size = now.signum() <= 0 ? 0 : Math.abs(move());
            return size >= NEAREST && size <= FURTHEST;
        }

        /** The stop of the user where it lies on the other side, else half as far away as the target, as for the usual expectation. */
        private BigDecimal giveUp() {
            if (stop != null && stop.signum() > 0 && stop.compareTo(now) == (move() > 0 ? -1 : 1)) return stop;
            BigDecimal half = UsualExpectation.round(now.doubleValue() * (1 - move() / 2));
            return half.compareTo(now) == 0 ? null : half;
        }
    }

    /**
     * What goes into the order ticket besides the product itself.
     *
     * @param quantity pieces for the usual stake that lose no more than the usual loss at the stop
     * @param target   price of the product to sell at when the share gets where it is expected; {@code null} for none
     * @param stop     price of the product to sell at when it goes wrong; {@code null} for none
     */
    public record Entries(BigDecimal quantity, BigDecimal target, BigDecimal stop) {
    }

    private ProductOffers() {
    }

    /** The price somebody means who points here in a chart: nobody points to the cent. */
    public static BigDecimal meant(BigDecimal price) {
        return UsualExpectation.round(price.doubleValue());
    }

    /** Whether the user buys products at all. */
    public static boolean wanted(TraderProfile profile) {
        return !kinds(profile, View.RISES).isEmpty();
    }

    /**
     * What to look for, the likeliest first: products for a rise, and for a fall as well when the user trades those.
     * A price pointed at decides the way and is the target.
     *
     * @param pointed {@code null} when nobody points at a price
     */
    public static List<Request> requests(Instrument underlying, TraderProfile profile, Pointed pointed) {
        if (pointed != null && pointed.target() && (pointed.move() > 0 || !profile.risingOnly())) {
            View view = pointed.move() > 0 ? View.RISES : View.FALLS;
            return List.of(Request.of(underlying, towards(pointed, view, profile)).in(pointed.currency()).of(kinds(profile, view).toArray(ProductFamily[]::new)));
        }
        List<Request> usual = new ArrayList<>();
        for (View view : profile.risingOnly() ? List.of(View.RISES) : List.of(View.RISES, View.FALLS)) {
            usual.add(Request.usual(underlying, view).of(kinds(profile, view).toArray(ProductFamily[]::new)));
        }
        return usual;
    }

    private static Expectation towards(Pointed pointed, View view, TraderProfile profile) {
        return new Expectation(view, pointed.price(), UsualExpectation.days(profile.horizon()),
                profile.stakePerTrade(), profile.lossPerTrade(), pointed.giveUp());
    }

    /** What the user buys, the preferred kind first. */
    static List<ProductFamily> kinds(TraderProfile profile, View view) {
        return ProductFamily.suitedTo(view).stream()
                .filter(family -> family.product().derivative() && family != ProductFamily.BASKET && profile.products().contains(family.product()))
                .sorted(Comparator.comparing(family -> family.product() != profile.preferred())).limit(KINDS).toList();
    }

    public static Entries entries(FittingProduct product) {
        ProductAnswer answer = product.answer();
        int digits = answer.ask() == null ? 2 : Math.clamp(answer.ask().stripTrailingZeros().scale(), 2, 3);
        BigDecimal target = answer.atTarget().price().setScale(digits, RoundingMode.HALF_UP);
        BigDecimal stop = answer.atStop().map(outcome -> outcome.price().setScale(digits, RoundingMode.HALF_UP)).orElse(null);
        return new Entries(answer.quantity(), answer.ask() == null || target.compareTo(answer.ask()) <= 0 ? null : target,
                stop == null || stop.signum() <= 0 || answer.bid() == null || stop.compareTo(answer.bid()) >= 0 ? null : stop);
    }
}
