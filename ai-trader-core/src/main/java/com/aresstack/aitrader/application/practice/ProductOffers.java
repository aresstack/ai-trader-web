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
     * A price somebody points at in a chart.
     *
     * @param now what the share costs at the moment, in the same currency
     */
    public record Pointed(BigDecimal price, BigDecimal now, String currency) {
        private double move() {
            return price.doubleValue() / now.doubleValue() - 1;
        }

        /** Whether it says something about the way the share takes. */
        private boolean target() {
            double size = now.signum() <= 0 ? 0 : Math.abs(move());
            return size >= NEAREST && size <= FURTHEST;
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

    /** The stop is half as far away on the other side, as for the usual expectation. */
    private static Expectation towards(Pointed pointed, View view, TraderProfile profile) {
        BigDecimal stop = UsualExpectation.round(pointed.now().doubleValue() * (1 - pointed.move() / 2));
        return new Expectation(view, UsualExpectation.round(pointed.price().doubleValue()), UsualExpectation.days(profile.horizon()),
                profile.stakePerTrade(), profile.lossPerTrade(), stop.compareTo(pointed.now()) == 0 ? null : stop);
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
