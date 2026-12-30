package com.aresstack.aitrader.domain.trading.cost;

import com.aresstack.aitrader.application.trading.cost.TariffFees;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OwnConditionsTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 30);
    private static final FeeSchedule USUAL = new FeeSchedule(new BigDecimal("4.90"), new BigDecimal("0.25"), new BigDecimal("9.90"), new BigDecimal("59.90"));
    private static final FeeTariff LIST = new FeeTariff("test", ZoneId.of("Europe/Berlin"), List.of(
            rule("offer", "Partner", "WARRANT|CERTIFICATE", FeeSchedule.free()), rule("home", "", "", USUAL),
            new FeeRule("abroad", "", "", "New York", "", "", null, null, null, null, "EUR", null, null, FeeRule.Basis.ORDER_VOLUME, USUAL, null,
                    FeeRule.PartialFillPolicy.ONCE_PER_DAY, "", null)), "", true);

    private static FeeRule rule(String id, String issuer, String group, FeeSchedule schedule) {
        return new FeeRule(id, "", "", "Xetra", issuer, group, null, null, null, null, "EUR", null, null, FeeRule.Basis.ORDER_VOLUME, schedule,
                new BigDecimal("2.50"), FeeRule.PartialFillPolicy.ONCE_PER_DAY, "", null);
    }

    private static String fee(OwnConditions conditions, String venue, String issuer, String group, String volume, LocalDate day) {
        FeeQuote quote = new TariffFees(conditions.on(LIST, rule -> !rule.id().equals("abroad"))).quote(new FeeRequest("", "", venue, issuer, group,
                OrderDraft.Side.BUY, OrderDraft.Type.LIMIT, BigDecimal.ONE, Money.eur(volume), day.atTime(12, 0).toInstant(ZoneOffset.UTC), 1));
        return quote.brokerFee().orElseThrow().amount().toPlainString();
    }

    @Test void withoutConditionsTheListStaysTheSame() {
        assertSame(LIST, OwnConditions.NONE.on(LIST, rule -> true));
        assertTrue(new OwnConditions(BigDecimal.ZERO, null, TODAY).none(), "no percent and no amount is nothing");
    }

    @Test void aDiscountTakesItsPartOffTheWholeFee() {
        OwnConditions often = new OwnConditions(new BigDecimal("15"), null, null);
        assertEquals("8.42", fee(often, "Xetra", "", "SHARE", "1000", TODAY), "15 percent off 9.90, the least");
        assertEquals("25.42", fee(often, "Xetra", "", "SHARE", "10000", TODAY), "15 percent off 29.90");
        assertEquals("50.92", fee(often, "Xetra", "", "SHARE", "100000", TODAY), "15 percent off 59.90, the most");
        assertEquals("0.00", fee(often, "Xetra", "Partner", "WARRANT", "1000", TODAY), "free stays free");
    }

    @Test void onePriceForEveryOrderCountsUntilItsLastDay() {
        OwnConditions fresh = new OwnConditions(new BigDecimal("15"), new BigDecimal("3.90"), LocalDate.of(2027, 6, 30));
        assertEquals("3.90", fee(fresh, "Xetra", "", "SHARE", "10000", LocalDate.of(2027, 6, 30)));
        assertEquals("25.42", fee(fresh, "Xetra", "", "SHARE", "10000", LocalDate.of(2027, 7, 1)), "afterwards the discount");
        assertEquals("25.42", fee(fresh, "New York", "", "SHARE", "10000", TODAY), "the one price does not count abroad, the discount does");
        OwnConditions forEver = new OwnConditions(null, new BigDecimal("3.90"), null);
        assertEquals("3.90", fee(forEver, "Xetra", "", "ETF", "10000", LocalDate.of(2040, 1, 1)));
        assertEquals("29.90", fee(forEver, "New York", "", "SHARE", "10000", TODAY));
    }

    @Test void knockOutsStayAtThePriceOfTheList() {
        for (OwnConditions conditions : List.of(new OwnConditions(new BigDecimal("15"), null, null), new OwnConditions(null, new BigDecimal("3.90"), null))) {
            assertEquals("29.90", fee(conditions, "Xetra", "Partner", "KNOCK_OUT", "10000", TODAY));
        }
    }

    @Test void aSlipIsNoCondition() {
        assertThrows(IllegalArgumentException.class, () -> new OwnConditions(new BigDecimal("150"), null, null));
        assertThrows(IllegalArgumentException.class, () -> new OwnConditions(new BigDecimal("-1"), null, null));
        assertThrows(IllegalArgumentException.class, () -> new OwnConditions(null, new BigDecimal("-1"), null));
    }
}
