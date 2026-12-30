package com.aresstack.aitrader.application.trading.cost;

import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * The orders that come up most. Side by side they show what the choice of a product, of its issuer or of an exchange costs,
 * before there is a security to ask about.
 */
public enum UsualOrder {
    PARTNERS_WARRANT("Optionsschein oder Zertifikat von BNP Paribas, Morgan Stanley oder Société Générale", DirectTrading.NAME, "BNP Paribas", "WARRANT"),
    OTHER_WARRANT("Optionsschein oder Zertifikat von einer anderen Bank", DirectTrading.NAME, "andere Bank", "WARRANT"),
    KNOCK_OUT("Turbo, Knock-out oder Mini-Future", DirectTrading.NAME, "BNP Paribas", "KNOCK_OUT"),
    SHARE("Aktie oder ETF, direkt gehandelt", DirectTrading.NAME, "", "SHARE"),
    SHARE_AT_EXCHANGE("Aktie oder ETF bei Xetra, Tradegate oder gettex", "Xetra", "", "SHARE"),
    SHARE_ABROAD("Aktie in New York", "New York", "", "SHARE");

    /**
     * What such an order costs at one amount.
     *
     * @param one  the fee of one order; {@link FeeQuote#complete()} says whether foreign costs come on top of it
     * @param both the fees of buying and selling for this amount; empty when unknown
     * @param rise by how many percent the price has to rise before both are back in; empty when unknown
     */
    public record Cost(UsualOrder order, FeeQuote one, Optional<Money> both, Optional<BigDecimal> rise) {
    }

    private final String what;
    private final String venue;
    private final String issuer;
    private final String productGroup;

    UsualOrder(String what, String venue, String issuer, String productGroup) {
        this.what = what;
        this.venue = venue;
        this.issuer = issuer;
        this.productGroup = productGroup;
    }

    /** What is bought and where, as the user reads it. */
    public String what() {
        return what;
    }

    /** All of them at one amount, in the order they are shown. */
    public static List<Cost> costs(FeeTariff tariff, Money amount, Instant at) {
        TariffFees fees = new TariffFees(tariff);
        return Arrays.stream(values()).map(order -> order.cost(fees, amount, at)).toList();
    }

    private Cost cost(TariffFees fees, Money amount, Instant at) {
        FeeQuote purchase = quote(fees, OrderDraft.Side.BUY, amount, at);
        Optional<Money> both = purchase.total().flatMap(buy -> quote(fees, OrderDraft.Side.SELL, amount, at).total().map(buy::plus));
        Optional<BigDecimal> rise = both.map(sum -> sum.amount().multiply(BigDecimal.valueOf(100)).divide(amount.amount(), 2, RoundingMode.HALF_UP));
        return new Cost(this, purchase, both, rise);
    }

    private FeeQuote quote(TariffFees fees, OrderDraft.Side side, Money amount, Instant at) {
        return fees.quote(new FeeRequest("", "", venue, issuer, productGroup, side, OrderDraft.Type.LIMIT, BigDecimal.ONE, amount, at, 1));
    }
}
