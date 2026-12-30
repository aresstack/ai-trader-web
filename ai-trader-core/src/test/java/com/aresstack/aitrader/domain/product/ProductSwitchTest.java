package com.aresstack.aitrader.domain.product;

import com.aresstack.aitrader.domain.product.ProductSwitch.Fees;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static com.aresstack.aitrader.domain.product.SimpleProducts.*;
import static org.junit.jupiter.api.Assertions.*;

/** What the change from one product to the next costs, and when it pays. */
class ProductSwitchTest {
    private static final Fees FEES = new Fees(Money.eur("5.00"), Money.eur("5.00"), false);

    /** 1,000 pieces at 0.49, which leave the money for 317 pieces at 1.51 after the fees. */
    private static ProductSwitch call(Fees fees) {
        return new ProductSwitch(situation(terms(ProductType.CLASSIC_CALL, "100", null, null, 20), 20, pieces(1000, "0.80")),
                situation(terms(ProductType.CLASSIC_CALL, "90", null, null, 110), 110, pieces(317, "1.51")), fees);
    }

    @Test void theCostIsMadeOfBothFeesAndTheSpreadOfThePurchase() {
        ProductSwitch change = call(FEES);
        assertEquals(Money.eur("6.34"), change.spread());
        assertEquals(Money.eur("16.34"), change.cost());
        assertEquals(Money.eur("1.33"), change.rest(), "490.00 less the fees and 317 pieces at 1.51");
        assertEquals("Der Wechsel kostet etwa 16,34 €: 10,00 € Gebühren und 6,34 € Spanne.", SwitchText.cost(change));
        assertEquals("Der Wechsel kostet etwa 16,34 €: 10,00 € Gebühren (geschätzt) und 6,34 € Spanne.",
                SwitchText.cost(call(new Fees(Money.eur("5.00"), Money.eur("5.00"), true))));
    }

    @Test void aSmallHoldingIsToldHowMuchTheCostsEat() {
        ProductSwitch change = new ProductSwitch(situation(terms(ProductType.CLASSIC_CALL, "100", null, null, 20), 20, pieces(100, "0.80")),
                situation(terms(ProductType.CLASSIC_CALL, "90", null, null, 110), 110, pieces(25, "1.51")), FEES);
        assertEquals("Der Wechsel kostet etwa 10,50 €: 10,00 € Gebühren und 0,50 € Spanne. Das sind 21 % von dem, was der Verkauf bringt.", SwitchText.cost(change));
    }

    @Test void onlyALargeMoveMakesKeepingBetter() {
        ProductSwitch change = call(FEES);
        assertEquals(TODAY.plusDays(20), change.day(), "the last day of the old one");
        // Worthless at the end, while the new one has a strike below and three months to go.
        assertEquals(Money.eur("0.00"), change.kept(START_PRICE).orElseThrow());
        assertEquals(Money.eur("444.84"), change.changed(START_PRICE).orElseThrow());
        assertEquals(1, change.keepingBetter().size());
        assertEquals("Halten bringt nur mehr, wenn die Aktie am 22. März über 106,51 € (+6,5 %) steht.", SwitchText.keepOrChange(change));
        BigDecimal border = change.keepingBetter().getFirst().from();
        assertTrue(change.kept(border.add(BigDecimal.ONE)).orElseThrow().compareTo(change.changed(border.add(BigDecimal.ONE)).orElseThrow()) > 0);
        assertTrue(change.kept(border.subtract(BigDecimal.ONE)).orElseThrow().compareTo(change.changed(border.subtract(BigDecimal.ONE)).orElseThrow()) < 0);
    }

    @Test void aPutIsKeptForFallingPrices() {
        ProductSwitch change = new ProductSwitch(situation(terms(ProductType.CLASSIC_PUT, "100", null, null, 20), 20, pieces(1000, "0.80")),
                situation(terms(ProductType.CLASSIC_PUT, "110", null, null, 110), 110, pieces(317, "1.51")), FEES);
        assertEquals("Halten bringt nur mehr, wenn die Aktie am 22. März unter 93,49 € (−6,5 %) steht.", SwitchText.keepOrChange(change));
    }

    @Test void whatIsDeepInTheMoneyMayBeKept() {
        // The same terms once more: three pieces fewer, and 2.87 euros left over at the end. They are worth more from 9.57 above the strike.
        ProductSwitch change = new ProductSwitch(situation(terms(ProductType.CLASSIC_CALL, "60", null, null, 20), 20, pieces(100, "4.00")),
                situation(terms(ProductType.CLASSIC_CALL, "60", null, null, 21), 21, pieces(97, "4.51")), FEES);
        assertEquals("Halten bringt mehr, solange die Aktie am 22. März über 69,58 € (−30 %) steht.", SwitchText.keepOrChange(change));
    }

    @Test void onTheLastDayThereIsNothingToCompare() {
        ProductSwitch change = new ProductSwitch(situation(terms(ProductType.CLASSIC_CALL, "90", null, null, 0), 0, pieces(100, "0.80")),
                situation(terms(ProductType.CLASSIC_CALL, "90", null, null, 110), 110, pieces(50, "1.51")), FEES);
        assertFalse(change.comparable());
        assertTrue(change.keepingBetter().isEmpty());
        assertEquals("", SwitchText.keepOrChange(change));
        assertTrue(SwitchText.cost(change).startsWith("Der Wechsel kostet etwa 11,00 €"));
    }

    private static final BigDecimal START_PRICE = BigDecimal.valueOf(START);
}
