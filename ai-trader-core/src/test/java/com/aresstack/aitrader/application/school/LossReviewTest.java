package com.aresstack.aitrader.application.school;

import com.aresstack.aitrader.application.school.LossReview.Reason;
import com.aresstack.aitrader.application.school.LossReview.Trade;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LossReviewTest {
    @Test void theShareRoseAndTheWarrantLostWithTime() {
        LossReview review = review(ProductType.CLASSIC_CALL, "-38.20", 9, 0.018);
        assertEquals(Reason.TIME_VALUE, review.reason());
        assertEquals("Die Aktie ist um 1,8 % gestiegen, wie erhofft. Dein Schein hat in 9 Tagen trotzdem verloren.", review.text());
    }

    @Test void withinADayItIsNotTheTime() {
        assertEquals(Reason.EXPECTATION, review(ProductType.CLASSIC_CALL, "-38.20", 1, 0.018).reason());
        // A put gains when the share falls.
        LossReview put = review(ProductType.CLASSIC_PUT, "-38.20", 1, -0.02);
        assertEquals(Reason.EXPECTATION, put.reason());
        assertTrue(put.text().startsWith("Die Aktie ist um 2 % gefallen, wie erhofft."), put.text());
    }

    @Test void nothingMovedButTheMoneyIsGone() {
        assertEquals(Reason.SPREAD, review(ProductType.CLASSIC_CALL, "-22.00", 0, -0.001).reason());
        assertEquals(Reason.TIME_VALUE, review(ProductType.CLASSIC_CALL, "-22.00", 20, -0.001).reason());
    }

    /** Neither has a time value: one loses in ups and downs, the other through the prices it is bought and sold at. */
    @Test void notEveryProductLosesForTheSameReason() {
        assertEquals(Reason.FACTOR, review(ProductType.FACTOR_LONG, "-38.20", 20, 0.01).reason());
        assertEquals(Reason.SPREAD, review(ProductType.TURBO_LONG, "-38.20", 20, 0.01).reason());
        assertEquals(Reason.WRONG_WAY, review(ProductType.BONUS_CERTIFICATE, "-38.20", 20, 0.01).reason());
    }

    @Test void whatWentTheWrongWayIsNoRiddle() {
        assertEquals(Reason.WRONG_WAY, review(ProductType.CLASSIC_CALL, "-38.20", 9, -0.03).reason());
        assertEquals(Reason.WRONG_WAY, review(ProductType.CLASSIC_PUT, "-38.20", 9, 0.03).reason());
        assertEquals(Reason.WRONG_WAY, LossReview.of(Trade.share(new BigDecimal("-150"), new BigDecimal("25.80"), 4)).reason());
    }

    /** Nobody is told that the share rose when its course is not known. */
    @Test void withoutTheCourseNothingIsClaimed() {
        assertEquals(Reason.WRONG_WAY, review(ProductType.CLASSIC_CALL, "-38.20", 9, null).reason());
    }

    @Test void theFeesMadeTheLoss() {
        assertEquals("Der Kurs hat dir nichts genommen. Es waren die Gebühren für Kauf und Verkauf.",
                LossReview.of(Trade.share(new BigDecimal("-19.80"), new BigDecimal("25.80"), 0)).text());
        LossReview mostly = LossReview.of(Trade.share(new BigDecimal("-30"), new BigDecimal("25.80"), 0));
        assertEquals(Reason.FEES, mostly.reason());
        assertTrue(mostly.text().startsWith("Das meiste davon"), mostly.text());
    }

    @Test void aTouchedBarrierExplainsItself() {
        LossReview review = LossReview.of(new Trade(new BigDecimal("-500"), BigDecimal.TEN, 3, ProductType.TURBO_LONG, "der Index", true, 0.01));
        assertEquals(Reason.KNOCKED_OUT, review.reason());
        assertTrue(review.text().startsWith("Der Index hat die Knock-out-Schwelle berührt."), review.text());
    }

    @Test void aGainIsNoLoss() {
        assertThrows(IllegalArgumentException.class, () -> Trade.share(BigDecimal.ZERO, BigDecimal.ZERO, 1));
    }

    private static LossReview review(ProductType product, String result, long days, Double move) {
        return LossReview.of(new Trade(new BigDecimal(result), new BigDecimal("6"), days, product, "die Aktie", false, move));
    }
}
