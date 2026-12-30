package com.aresstack.aitrader.analysis.pullback;

import com.aresstack.aitrader.analysis.evidence.PriceHistory;
import com.aresstack.aitrader.analysis.statistics.BetaMeasure;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.evidence.Situation;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The radar and the shared statistics state the same beta for the same share. */
class SameBetaTest {
    private static List<DailyBar> bars(double[] changes, int without) {
        List<DailyBar> bars = new ArrayList<>();
        double close = 100;
        for (int i = 0; i < changes.length; i++) {
            close *= 1 + changes[i];
            BigDecimal price = new BigDecimal(close, MathContext.DECIMAL64);
            if (i != without) bars.add(new DailyBar(LocalDate.of(2025, 1, 1).plusDays(i), price, price, price, price, BigDecimal.valueOf(1000 + i)));
        }
        return bars;
    }

    @Test void bothFollowTheSameRules() {
        Random random = new Random(19);
        for (int run = 0; run < 20; run++) {
            int days = 70 + random.nextInt(400);
            double follows = random.nextDouble() * 4 - 0.5, own = 0.002 + random.nextDouble() * 0.05;
            double[] index = new double[days], share = new double[days];
            for (int i = 0; i < days; i++) {
                index[i] = random.nextGaussian() * 0.01;
                share[i] = Math.max(-0.4, Math.min(0.4, follows * index[i] + random.nextGaussian() * own));
            }
            List<DailyBar> market = bars(index, days - 7), stock = bars(share, days - 12);
            PriceBars bars = PriceBars.of(stock);
            Decomposer decomposer = new Decomposer(PriceBars.of(market), "Demo-Index");
            double radar = decomposer.beta(bars, decomposer.days(bars), bars.last());
            double shared = BetaMeasure.of(history(stock), history(market)).orElseThrow().beta();
            assertEquals(radar, shared, 1e-4, "run " + run);
        }
    }

    private static PriceHistory history(List<DailyBar> bars) {
        return PriceHistory.of("DEMO", "Demo", Situation.Market.US, bars, LocalDate.MAX, List.of());
    }
}
