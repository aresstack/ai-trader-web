package com.aresstack.aitrader.adapter.demo.trading.cost;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.chart.TradeActivity;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.cost.BrokerOrderState;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.cost.PlannedOrder;
import com.aresstack.aitrader.domain.trading.cost.PriceGrid;
import com.aresstack.aitrader.domain.trading.cost.SalePlanRequest;
import com.aresstack.aitrader.domain.trading.cost.VolumeOperator;
import com.aresstack.aitrader.domain.trading.data.AccountState;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static com.aresstack.aitrader.adapter.demo.trading.TradingFixtures.n;

/**
 * The synthetic fee case end to end, ready for a preview, a demo panel or a test: the reference
 * position of {@link TradingFixtures}, exits planned against the demo tariff with the personal
 * rule "above 1,000 EUR", and account readings for the reservation cases. Nothing here is a real
 * security, tariff or trade.
 */
public final class DemoCostCase {
    /** The user's own planning rule: strictly more than the tariff's threshold. */
    public static final String PERSONAL_THRESHOLD = TradingFixtures.FEE_THRESHOLD;
    public static final String FIRST_LIMIT = "2.12";
    public static final String STRESS_PRICE = "1.92";
    public static final String BID = "2.05";
    public static final Listing SECOND_LISTING = new Listing(new ListingId("DEMO-DC2." + TradingFixtures.VENUE), "DEMO-DC2",
            TradingFixtures.VENUE, "Demo Stuttgart", "EUR", BigDecimal.ONE);

    private DemoCostCase() {
    }

    public static SalePlanRequest.Leg leg(String quantity, String price) {
        return new SalePlanRequest.Leg(n(quantity), n(price), OrderIntent.PARTIAL_PROFIT);
    }

    public static SalePlanRequest.Leg leg(String quantity, String price, OrderIntent intent) {
        return new SalePlanRequest.Leg(n(quantity), n(price), intent);
    }

    /** An exit of the reference position on the cent grid at the fixture time. */
    public static SalePlanRequest exit(List<SalePlanRequest.Leg> executed, List<SalePlanRequest.Leg> planned, String stressPrice) {
        return exit(executed, planned, stressPrice, null, TradingFixtures.centGrid(), TradingFixtures.NOW);
    }

    public static SalePlanRequest exit(List<SalePlanRequest.Leg> executed, List<SalePlanRequest.Leg> planned, String stressPrice,
                                       Money netTarget, PriceGrid grid, Instant at) {
        return new SalePlanRequest(TradingFixtures.PRODUCT_LISTING, TradingFixtures.ISSUER, TradingFixtures.PRODUCT_GROUP,
                TradingFixtures.referenceLots(), executed, planned, stressPrice == null ? null : n(stressPrice), TradingFixtures.price(BID),
                n(PERSONAL_THRESHOLD), VolumeOperator.GT, null, netTarget, TradingFixtures.VENUE, grid, at);
    }

    /** The demo preview: half the position at the first limit, the remainder valued at the stress price. */
    public static SalePlanRequest referenceExit() {
        return exit(List.of(), List.of(leg("500", FIRST_LIMIT)), STRESS_PRICE, Money.eur("50"), TradingFixtures.centGrid(), TradingFixtures.NOW);
    }

    /** A fee request for an order of the reference product at the demo venue. */
    public static FeeRequest feeRequest(OrderDraft.Side side, String quantity, String price, Instant at, int execution) {
        return new FeeRequest(TradingFixtures.BROKER, "", TradingFixtures.VENUE, TradingFixtures.ISSUER, TradingFixtures.PRODUCT_GROUP, side,
                OrderDraft.Type.LIMIT, n(quantity), new Money(n(quantity).multiply(n(price)), "EUR"), at, execution);
    }

    /** A current account reading with the reference product held and the given own orders. */
    public static AccountState account(String heldQuantity, BrokerOrderState... orders) {
        return account(TradeActivity.OrderState.CURRENT, List.of(position(TradingFixtures.PRODUCT, heldQuantity, TradingFixtures.REFERENCE_PRICE)), orders);
    }

    public static AccountState account(TradeActivity.OrderState orderState, List<AccountPosition> positions, BrokerOrderState... orders) {
        return new AccountState(TradingFixtures.ACCOUNT, true, positions, orderState, List.of(orders), TradingFixtures.NOW, 1);
    }

    public static AccountPosition position(InstrumentRef product, String quantity, String averageCost) {
        BigDecimal value = n(quantity).multiply(n(averageCost));
        return new AccountPosition(product.instrumentId(), n(quantity), n(averageCost), value);
    }

    public static BrokerOrderState buyOrder(String id, InstrumentRef product, String quantity, String executed) {
        return new BrokerOrderState(id, product.instrumentId(), OrderDraft.Side.BUY, n(quantity), n(executed),
                com.aresstack.aitrader.domain.OrderLifecycleStatus.ACTIVE, false);
    }

    /** Both demo products resolve to the one demo underlying. */
    public static List<UnderlyingLink> links() {
        return List.of(TradingFixtures.link(TradingFixtures.PRODUCT), TradingFixtures.link(TradingFixtures.SECOND_PRODUCT));
    }

    public static PlannedOrder draft(String id, Listing listing, OrderDraft.Side side, String quantity, String limit, OrderIntent intent) {
        return new PlannedOrder(id, null, TradingFixtures.ACCOUNT,
                new OrderDraft(listing, side, OrderDraft.Type.LIMIT, n(quantity), n(limit), null, null), intent, TradingMode.DEMO, "demo",
                TradingFixtures.NOW);
    }
}
