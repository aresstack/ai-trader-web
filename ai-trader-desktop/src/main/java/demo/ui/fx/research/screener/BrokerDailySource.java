package demo.ui.fx.research.screener;

import com.aresstack.aitrader.application.research.history.CachedDailyHistory;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.workspace.DesktopContext;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Daily bars through the broker connection. The instrument is found by its ISIN and nothing
 * else; of its listings the one at the home market is read, because only that venue's volume is
 * the volume a screener means. A security that is only listed elsewhere is read at the listing
 * the application prefers anyway and marked as such. Requests are spaced out.
 */
final class BrokerDailySource implements CachedDailyHistory.Source {
    /** The broker dates its daily bars in its own time zone, whatever the venue. */
    private static final ZoneId BROKER_ZONE = ZoneId.of("Europe/Berlin");
    private static final long PAUSE_MILLIS = 40;

    private final DesktopContext context;

    BrokerDailySource(DesktopContext context) {
        this.context = context;
    }

    @Override public Optional<CachedDailyHistory.Target> resolve(String isin, String name, HomeMarket market) {
        pause();
        Optional<Instrument> instrument = context.overview().findInstruments(isin).instruments().stream()
                .filter(candidate -> isin.equalsIgnoreCase(candidate.isin())).findFirst();
        if (instrument.isEmpty()) return Optional.empty();
        List<Listing> listings = context.overview().listings(instrument.get());
        Optional<Listing> home = market.choose(listings);
        Optional<Listing> listing = home.isPresent() ? home : context.listingPreference().choose(instrument.get(), listings);
        return listing.map(value -> new CachedDailyHistory.Target(instrument.get().id(), instrument.get().symbol(), instrument.get().name(),
                instrument.get().wkn(), value, home.isPresent()));
    }

    @Override public List<DailyBar> bars(CachedDailyHistory.Target target, LocalDate from, HomeMarket market) {
        pause();
        List<Candle> candles = context.overview().history(target.listing(), new HistoryRequest(from, AggregationPeriod.ONE_DAY)).candles();
        List<DailyBar> bars = new ArrayList<>(candles.size());
        for (Candle candle : candles) {
            if (candle.time() == null || candle.close() == null || candle.close().signum() <= 0) continue;
            bars.add(new DailyBar(candle.time().atZone(BROKER_ZONE).toLocalDate(), candle.open(), candle.high(), candle.low(),
                    candle.close(), candle.volume()));
        }
        return bars;
    }

    private static void pause() {
        try {
            Thread.sleep(PAUSE_MILLIS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Abruf abgebrochen.");
        }
    }
}
