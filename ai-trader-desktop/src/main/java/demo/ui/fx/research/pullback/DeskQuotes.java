package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.pullback.PullbackQuotes;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.function.Consumer;

/** The running prices of the broker connection, as the radar wants them. */
final class DeskQuotes implements PullbackQuotes {
    private static final System.Logger LOG = System.getLogger(DeskQuotes.class.getName());

    private final MarketOverview overview;

    DeskQuotes(MarketOverview overview) {
        this.overview = overview;
    }

    @Override public Subscription follow(Listing listing, Consumer<Quote> listener) {
        return overview.subscribeMarketData(listing, snapshot -> quote(snapshot).ifPresent(listener),
                failure -> LOG.log(System.Logger.Level.DEBUG, () -> "No running price for " + listing.id().value() + ": " + failure.getMessage()));
    }

    /** Only a trade says what a share costs; a bid at night says what somebody hopes. */
    static Optional<Quote> quote(MarketDataSnapshot snapshot) {
        return snapshot.last().filter(last -> last.price().signum() > 0).map(last -> new Quote(last.price().doubleValue(), number(snapshot.previousClose()),
                number(snapshot.open()), number(snapshot.high()), number(snapshot.low()), number(snapshot.dayVolume()),
                last.time() == null ? snapshot.receivedAt() : last.time()));
    }

    private static Double number(Optional<BigDecimal> value) {
        return value.map(BigDecimal::doubleValue).orElse(null);
    }
}
