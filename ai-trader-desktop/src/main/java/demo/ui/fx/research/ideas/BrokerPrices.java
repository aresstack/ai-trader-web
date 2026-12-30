package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.desk.PastBars;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.data.BarSeries;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * The daily prices the broker's chart shows, for a security the collected prices do not cover. Asked once a day for
 * each, and after a while again for one without an answer.
 */
final class BrokerPrices implements Function<IdeaSecurity, Optional<DailySeries>> {
    private static final int YEARS = 3;
    private static final Duration AGAIN = Duration.ofMinutes(30);

    private record Read(LocalDate day, Instant at, Optional<DailySeries> series) {
    }

    private final TradingData data;
    private final Clock clock;
    private final Map<String, Read> known = new ConcurrentHashMap<>();

    BrokerPrices(TradingData data, Clock clock) {
        this.data = data;
        this.clock = clock;
    }

    @Override public Optional<DailySeries> apply(IdeaSecurity security) {
        Instant now = clock.instant();
        LocalDate today = LocalDate.ofInstant(now, IdeasView.ZONE);
        Read before = known.get(security.key());
        if (before != null && before.day().equals(today) && (before.series().isPresent() || before.at().plus(AGAIN).isAfter(now))) return before.series();
        Optional<DailySeries> series;
        try {
            series = read(security, today);
        } catch (RuntimeException unreachable) {
            series = Optional.empty();
        }
        known.put(security.key(), new Read(today, now, series));
        return series;
    }

    private Optional<DailySeries> read(IdeaSecurity security, LocalDate today) {
        if (security.instrumentId().isEmpty()) return Optional.empty();
        // A venue in another currency would show other prices than the ones the idea is about.
        Listing listing = data.listings(new InstrumentRef(security.instrumentId(), "", security.isin(), security.name())).stream()
                .filter(venue -> security.currency().equals(venue.currency())).findFirst().orElse(null);
        if (listing == null) return Optional.empty();
        LocalDate since = today.minusYears(YEARS);
        BarSeries read = PastBars.daily(data, listing, since, today);
        List<DailyBar> bars = read.closedCandles().stream().map(candle -> new DailyBar(LocalDate.ofInstant(candle.time(), read.zone()), candle.open(), candle.high(),
                candle.low(), candle.close(), candle.volume())).filter(bar -> bar.session().isBefore(today)).toList();
        return bars.isEmpty() ? Optional.empty() : Optional.of(new DailySeries(security.isin(), security.instrumentId(), security.symbol(), security.name(), "", listing,
                true, since, bars, clock.instant()));
    }
}
