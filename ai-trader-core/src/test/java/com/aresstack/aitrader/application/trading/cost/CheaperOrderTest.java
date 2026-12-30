package com.aresstack.aitrader.application.trading.cost;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderDraft.Side;
import com.aresstack.aitrader.domain.OrderDraft.Type;
import com.aresstack.aitrader.domain.TrailingOffset;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.FeeSchedule;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import com.aresstack.aitrader.domain.trading.cost.VolumeOperator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An invented price list: warrants of one bank cost nothing from 1,000 euros on, everything else 4.90 euros and 0.25 %, at least 9.90 euros. */
class CheaperOrderTest {
    private static final Instant NOW = Instant.parse("2026-03-02T09:30:00Z");
    private static final Listing WARRANT = new Listing(new ListingId("DEMO-W@LT"), "DEMO-W", "LT", "LiveTrading", "EUR", BigDecimal.ONE);
    private static final FeeSchedule USUAL = new FeeSchedule(d("4.90"), d("0.25"), d("9.90"), d("59.90"));

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    private static FeeRule rule(String issuer, String from, VolumeOperator operator, FeeSchedule fee, String elsewhere) {
        return new FeeRule(issuer + from, "", "", "", issuer, "WARRANT", null, null, null, null, "EUR", from == null ? null : d(from),
                from == null ? null : operator, FeeRule.Basis.ORDER_VOLUME, fee, elsewhere == null ? null : d(elsewhere),
                FeeRule.PartialFillPolicy.ONCE_PER_ORDER, "Test", NOW);
    }

    private static FeeTariff tariff(FeeRule... rules) {
        return new FeeTariff("test", ZoneId.of("Europe/Berlin"), List.of(rules), "Test", true);
    }

    private static final FeeTariff LIST = tariff(rule("Demo Bank", "1000", VolumeOperator.GTE, FeeSchedule.free(), "0"), rule("", null, null, USUAL, "0"));

    /** What is offered for an order at a price, e.g. "1220 for 0.00 from 1000"; empty for nothing. */
    private static String offer(FeeTariff tariff, String issuer, Side side, String pieces, String price, String most) {
        OrderDraft order = OrderDraft.builder(WARRANT, side, Type.MARKET, d(pieces)).build();
        FeeRequest asked = new FeeRequest("", "", "LT", issuer, "WARRANT", side, Type.MARKET, d(pieces), new Money(d(pieces).multiply(d(price)), "EUR"), NOW, 1);
        Optional<CheaperOrder.Offer> offer = CheaperOrder.instead(tariff, asked, CheaperOrder.lowest(order, d(price), d(price)), most == null ? null : d(most));
        return offer.map(found -> found.quantity().toPlainString() + " for " + found.fee().amount() + " from " + found.from().amount()).orElse("");
    }

    @Test void aFewMorePiecesSaveTheFee() {
        assertEquals("1220 for 0.00 from 1000", offer(LIST, "Demo Bank", Side.BUY, "1192", "0.83", null));
        assertEquals("1220 for 0.00 from 1000", offer(LIST, "Demo Bank", Side.SELL, "1192", "0.83", null));
        // One cent less, and it is still enough: 1,220 pieces at 0.82 euros are 1,000.40 euros.
        assertTrue(d("1220").multiply(d("0.82")).compareTo(d("1000")) >= 0);
        assertEquals("23 for 0.00 from 1000", offer(LIST, "Demo Bank", Side.BUY, "22", "45.20", null));
        // Below ten cents the price moves by a tenth of a cent.
        assertEquals("20900 for 0.00 from 1000", offer(LIST, "Demo Bank", Side.BUY, "19800", "0.049", null));
    }

    @Test void nothingIsOfferedWhereItWouldNotHelp() {
        assertEquals("", offer(LIST, "Demo Bank", Side.BUY, "1205", "0.83", null), "is free already");
        assertEquals("", offer(LIST, "Demo Bank", Side.BUY, "1100", "0.83", null), "would be more than a tenth larger");
        assertEquals("", offer(LIST, "Other Bank", Side.BUY, "1192", "0.83", null), "always costs a fee");
        assertEquals("", offer(tariff(rule("Demo Bank", null, null, USUAL, "0")), "Demo Bank", Side.BUY, "1192", "0.83", null), "no amount changes the fee");
        assertEquals("", offer(FeeTariff.none(), "Demo Bank", Side.BUY, "1192", "0.83", null), "no price list");
        assertEquals("", offer(tariff(rule("Demo Bank", "1000", VolumeOperator.GTE, FeeSchedule.free(), null), rule("", null, null, USUAL, "0")), "Demo Bank",
                Side.BUY, "1192", "0.83", null), "the exchange takes something the list does not name");
        assertEquals("", offer(tariff(rule("Demo Bank", "1000", VolumeOperator.GTE, FeeSchedule.fixed("12"), "0"), rule("", null, null, USUAL, "0")), "Demo Bank",
                Side.BUY, "1192", "0.83", null), "larger orders cost more");
    }

    @Test void onlyWhatIsThereCanBeSoldOrPaidFor() {
        assertEquals("1220 for 0.00 from 1000", offer(LIST, "Demo Bank", Side.SELL, "1192", "0.83", "1220"));
        assertEquals("", offer(LIST, "Demo Bank", Side.SELL, "1192", "0.83", "1219"));
        // The exact number where the round one is more than there is: 1000 / 0.4455 are 2,244.7 pieces.
        assertEquals("2250 for 0.00 from 1000", offer(LIST, "Demo Bank", Side.SELL, "2180", "0.4555", "2250"));
        assertEquals("2245 for 0.00 from 1000", offer(LIST, "Demo Bank", Side.SELL, "2180", "0.4555", "2249"));
    }

    @Test void aLowerFeeIsNamedAndAThresholdMayHaveToBeExceeded() {
        FeeTariff list = tariff(rule("Demo Bank", "1000", VolumeOperator.GT, FeeSchedule.fixed("3.90"), "0"), rule("", null, null, USUAL, "0"));
        assertEquals("102 for 3.90 from 1000", offer(list, "Demo Bank", Side.SELL, "99", "10", null));
        // A sale brings its limit or more, and exactly 1,000 euros are not more than 1,000 euros.
        FeeRequest asked = new FeeRequest("", "", "LT", "Demo Bank", "WARRANT", Side.SELL, Type.LIMIT, d("100"), new Money(d("1000"), "EUR"), NOW, 1);
        assertEquals(d("101"), CheaperOrder.instead(list, asked, d("10"), null).orElseThrow().quantity());
    }

    private static BigDecimal lowest(Side side, Type type, String limit, String stop, String market) {
        OrderDraft.Builder order = OrderDraft.builder(WARRANT, side, type, BigDecimal.TEN).limit(limit == null ? null : d(limit)).stop(stop == null ? null : d(stop));
        if (type == Type.TRAILING_STOP) order.trailingOffset(new TrailingOffset(BigDecimal.ONE, TrailingOffset.Unit.ABSOLUTE));
        BigDecimal price = stop != null && type != Type.STOP_LIMIT ? d(stop) : limit != null ? d(limit) : d(market);
        return CheaperOrder.lowest(order.build(), price, market == null ? null : d(market)).stripTrailingZeros();
    }

    @Test void aPurchaseAboveThePresentPriceIsChargedForThePresentOne() {
        OrderDraft purchase = OrderDraft.builder(WARRANT, Side.BUY, Type.LIMIT, BigDecimal.TEN).limit(d("0.84")).build();
        assertEquals(d("0.83"), CheaperOrder.charged(purchase, d("0.84"), d("0.83")));
        assertEquals(d("0.84"), CheaperOrder.charged(purchase, d("0.84"), d("0.85")));
        assertEquals(d("0.84"), CheaperOrder.charged(purchase, d("0.84"), null));
        OrderDraft sale = OrderDraft.builder(WARRANT, Side.SELL, Type.LIMIT, BigDecimal.TEN).limit(d("0.84")).build();
        assertEquals(d("0.84"), CheaperOrder.charged(sale, d("0.84"), d("0.83")));
    }

    @Test void theOrderMayBeExecutedAtALowerPriceThanItReckonsWith() {
        assertEquals(d("0.82"), lowest(Side.BUY, Type.MARKET, null, null, "0.83"));
        assertEquals(d("9.9"), lowest(Side.BUY, Type.MARKET, null, null, "10"));
        assertEquals(d("0.049"), lowest(Side.BUY, Type.MARKET, null, null, "0.05"));
        // A purchase above the present price is executed at the present one.
        assertEquals(d("0.82"), lowest(Side.BUY, Type.LIMIT, "0.90", null, "0.83"));
        assertEquals(d("0.79"), lowest(Side.BUY, Type.LIMIT, "0.80", null, "0.83"));
        assertEquals(d("0.79"), lowest(Side.BUY, Type.LIMIT, "0.80", null, null));
        assertEquals(d("0.9"), lowest(Side.BUY, Type.STOP, null, "0.90", "0.83"));
        assertEquals(d("0.9"), lowest(Side.BUY, Type.STOP_LIMIT, "0.92", "0.90", "0.83"));
        assertEquals(d("0.79"), lowest(Side.BUY, Type.OCO, "0.80", "0.90", "0.83"));
        // A sale brings its limit or more, but at a stop it may bring less.
        assertEquals(d("0.8"), lowest(Side.SELL, Type.LIMIT, "0.80", null, "0.83"));
        assertEquals(d("0.78"), lowest(Side.SELL, Type.STOP_LIMIT, "0.78", "0.80", "0.83"));
        assertEquals(d("0.79"), lowest(Side.SELL, Type.STOP, null, "0.80", "0.83"));
        assertEquals(d("0.79"), lowest(Side.SELL, Type.OCO, "0.90", "0.80", "0.83"));
        assertEquals(d("0.82"), lowest(Side.SELL, Type.TRAILING_STOP, null, null, "0.83"));
    }
}
