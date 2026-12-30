package com.aresstack.aitrader.domain.evidence;

import com.aresstack.aitrader.domain.trading.derivative.pricing.OptionMath;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TypicalWarrantTest {
    @Test
    void itRunsThreeTimesAsLongAsItIsHeldAndNeverLessThanThreeMonthsLonger() {
        assertEquals(1 + 90, new TypicalWarrant(1).term());
        assertEquals(14 + 90, new TypicalWarrant(10).term());
        assertEquals(3 * 84, new TypicalWarrant(60).term());
    }

    @Test
    void itsPricesAreThoseOfTheCommonModel() {
        for (int days : new int[] {1, 10, 60}) {
            TypicalWarrant warrant = new TypicalWarrant(days);
            int held = Math.round(days * 7 / 5f);
            for (double fluctuation : new double[] {0.15, 0.32, 0.8}) {
                for (double move : new double[] {-30, -4, 0, 2.5, 18}) {
                    double charged = fluctuation * TypicalWarrant.SURCHARGE;
                    double paid = OptionMath.call(50, 50, charged, 0, 0, warrant.term() / 365.0) * (1 + TypicalWarrant.SPREAD / 2);
                    double got = OptionMath.call(50 * (1 + move / 100), 50, charged, 0, 0, (warrant.term() - held) / 365.0) * (1 - TypicalWarrant.SPREAD / 2);
                    assertEquals((got / paid - 1) * 100, warrant.result(move, fluctuation, fluctuation), 1e-6, days + " days, " + fluctuation + ", " + move);
                }
            }
        }
    }

    @Test
    void whoReachesTheTargetSoonerSellsAWarrantThatRunsLonger() {
        TypicalWarrant warrant = new TypicalWarrant(30);
        double charged = 0.32 * TypicalWarrant.SURCHARGE;
        double paid = OptionMath.call(50, 50, charged, 0, 0, 132 / 365.0) * (1 + TypicalWarrant.SPREAD / 2);
        double got = OptionMath.call(54, 50, charged, 0, 0, (132 - 7) / 365.0) * (1 - TypicalWarrant.SPREAD / 2);
        assertEquals((got / paid - 1) * 100, warrant.result(8, 0.32, 0.32, 5), 1e-6);
        assertEquals(warrant.result(8, 0.32, 0.3), warrant.result(8, 0.32, 0.3, 30), 1e-9, "held as long as planned");
        assertTrue(warrant.result(8, 0.32, 0.32, 5) > warrant.result(8, 0.32, 0.32) + 5, "less time value is gone");
    }

    @Test
    void itMultipliesTheMoveAndLosesAlittleOnEveryDay() {
        TypicalWarrant warrant = new TypicalWarrant(10);
        double still = warrant.result(0, 0.3, 0.3);
        assertTrue(still < -7 && still > -10, "time value and the gap between ask and bid: " + still);
        double rise = warrant.result(3, 0.3, 0.3);
        assertTrue(rise > 12 && rise < 25, "several times what the share gained: " + rise);
        assertTrue(new TypicalWarrant(20).result(0, 0.3, 0.3) < still, "waiting costs more");
        assertTrue(warrant.result(3, 0.6, 0.6) < rise, "with a restless share the same move is worth less");
    }

    /** Bought after a crash and sold when the share has calmed down: the share is right and the warrant still loses. */
    @Test
    void whatTheIssuerNoLongerChargesForIsLost() {
        TypicalWarrant warrant = new TypicalWarrant(10);
        double same = warrant.result(1.5, 0.35, 0.35), calmer = warrant.result(1.5, 0.35, 0.31);
        assertTrue(same > 0 && calmer < 0, same + " and " + calmer);
        assertTrue(warrant.result(1.5, 0.31, 0.35) > same, "and the other way round");
    }

    @Test
    void onPricesThatLeadNowhereItCostsWhatTheIssuerTakes() {
        double fluctuation = 0.3, spread = fluctuation * Math.sqrt(14 / 365.0);
        TypicalWarrant warrant = new TypicalWarrant(10);
        Random random = new Random(1);
        double sum = 0;
        int cases = 200_000;
        for (int i = 0; i < cases; i++) {
            sum += warrant.result((Math.exp(spread * random.nextGaussian() - spread * spread / 2) - 1) * 100, fluctuation, fluctuation);
        }
        // Half of it is the gap between ask and bid, the other half the fluctuation that was charged and did not come.
        assertEquals(-3.1, sum / cases, 0.4);
    }

    @Test
    void moreThanEverythingCannotBeLost() {
        assertEquals(-100, new TypicalWarrant(10).result(-100, 0.3, 0.3));
        double crash = new TypicalWarrant(10).result(-60, 0.3, 0.3);
        assertTrue(crash >= -100 && crash < -99, "crash: " + crash);
    }
}
