package demo.ui.fx.chart;

import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A confirmation mark belongs to the candle that closed at the confirmation, never to the next one. */
class SignalMarkTest {
    private static Candle candle(String open) {
        BigDecimal price = BigDecimal.TEN;
        return new Candle(Instant.parse(open), price, price, price, price, BigDecimal.ONE);
    }

    @Test void theMarkSitsOnTheConfirmingCandleNotOnTheOneThatExecutes() {
        List<Candle> days = List.of(candle("2026-02-26T08:00:00Z"), candle("2026-02-27T08:00:00Z"), candle("2026-03-02T08:00:00Z"));
        // Confirmed at the close of 27 Feb; the candle of 2 Mar is where an order could execute at the earliest.
        assertEquals(1, CandleChart.confirmingCandle(days, Instant.parse("2026-02-27T16:30:00Z")));
        // A close that coincides with the next open still belongs to the candle before.
        assertEquals(1, CandleChart.confirmingCandle(days, Instant.parse("2026-03-02T08:00:00Z")));
        assertEquals(2, CandleChart.confirmingCandle(days, Instant.parse("2026-03-02T16:30:00Z")));
        assertEquals(-1, CandleChart.confirmingCandle(days, Instant.parse("2026-02-26T08:00:00Z")));
        assertEquals(-1, CandleChart.confirmingCandle(List.of(), Instant.parse("2026-02-26T08:00:00Z")));
    }
}
