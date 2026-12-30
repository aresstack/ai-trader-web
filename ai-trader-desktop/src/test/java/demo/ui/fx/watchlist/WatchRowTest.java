package demo.ui.fx.watchlist;

import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import demo.ui.fx.theme.PriceMovement.Glow;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WatchRowTest {
    private static final Instant NOON = Instant.parse("2026-03-02T11:00:00Z");
    private static final Quote BEFORE = quote("20.10", 0);

    private static Quote quote(String price, int seconds) {
        return new Quote(new BigDecimal(price), null, NOON.plusSeconds(seconds));
    }

    @Test void aPriceThatMovedLightsUpInItsDirection() {
        for (Glow glow : new Glow[]{Glow.EVERY_PRICE, Glow.CHANGES}) {
            assertEquals(WatchRow.Light.UP, WatchRow.Light.of(BEFORE, quote("20.15", 3), glow));
            assertEquals(WatchRow.Light.DOWN, WatchRow.Light.of(BEFORE, quote("20.05", 3), glow));
        }
        assertEquals(WatchRow.Light.OUT, WatchRow.Light.of(BEFORE, quote("20.15", 3), Glow.NEVER));
    }

    @Test void theSamePriceOnceMoreOnlyLightsUpForWhomeverWantsToSeeEveryOne() {
        assertEquals(WatchRow.Light.SAME, WatchRow.Light.of(BEFORE, quote("20.1", 3), Glow.EVERY_PRICE));
        assertEquals(WatchRow.Light.OUT, WatchRow.Light.of(BEFORE, quote("20.10", 3), Glow.CHANGES));
        assertEquals(WatchRow.Light.OUT, WatchRow.Light.of(BEFORE, quote("20.10", 0), Glow.EVERY_PRICE), "it is not a new one");
    }

    @Test void theFirstPriceIsNoMovement() {
        assertEquals(WatchRow.Light.OUT, WatchRow.Light.of(null, BEFORE, Glow.EVERY_PRICE));
        assertEquals(WatchRow.Light.OUT, WatchRow.Light.of(BEFORE, null, Glow.EVERY_PRICE));
    }
}
