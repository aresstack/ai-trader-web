package demo.ui.fx.research.screener;

import com.aresstack.aitrader.application.research.history.CachedDailyHistory;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import demo.ui.fx.workspace.DesktopContext;

import java.math.BigDecimal;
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
    /** Shorter ranges to ask for when the broker answers a long one with coarser candles. */
    private static final int[] SHORTER_YEARS = {5, 3, 1};

    private final DesktopContext context;
    private final long pauseMillis;

    BrokerDailySource(DesktopContext context) {
        this(context, PAUSE_MILLIS);
    }

    /** @param pauseMillis how long to wait before each request; 0 where requests cost nothing */
    BrokerDailySource(DesktopContext context, long pauseMillis) {
        this.context = context;
        this.pauseMillis = pauseMillis;
    }

    @Override public Optional<CachedDailyHistory.Target> resolve(String isin, String name, HomeMarket market) {
        pause();
        Optional<Instrument> instrument = demo.ui.fx.BrokerInstruments.byIsin(context.overview(), isin);
        if (instrument.isEmpty()) return Optional.empty();
        List<Listing> listings = context.overview().listings(instrument.get());
        Optional<Listing> home = market.choose(listings);
        Optional<Listing> listing = home.isPresent() ? home : context.listingPreference().choose(instrument.get(), listings);
        return listing.map(value -> new CachedDailyHistory.Target(instrument.get().id(), instrument.get().symbol(), instrument.get().name(),
                instrument.get().wkn(), value, home.isPresent()));
    }

    @Override public List<DailyBar> bars(CachedDailyHistory.Target target, LocalDate from, HomeMarket market) {
        List<DailyBar> bars = read(target, from);
        // The broker answers a range it finds too long with coarser candles and does not say so.
        LocalDate today = LocalDate.now(market.zone());
        for (int years : SHORTER_YEARS) {
            if (!coarse(bars)) return bars;
            if (today.minusYears(years).isAfter(from)) bars = read(target, today.minusYears(years));
        }
        return coarse(bars) ? List.of() : bars;
    }

    @Override public Optional<BigDecimal> previousClose(CachedDailyHistory.Target target, LocalDate day, HomeMarket market) {
        pause();
        MarketDataSnapshot quote = context.overview().marketData(target.listing());
        boolean ofThatDay = quote.last().map(MarketDataSnapshot.Quote::time)
                .filter(time -> time.atZone(market.zone()).toLocalDate().equals(day)).isPresent();
        return ofThatDay ? quote.previousClose() : Optional.empty();
    }

    /** No two bars closer than five days: weeks or months, however seldom a security trades. */
    static boolean coarse(List<DailyBar> bars) {
        if (bars.size() < 8) return false;
        List<LocalDate> days = bars.stream().map(DailyBar::session).sorted().toList();
        for (int i = 1; i < days.size(); i++) {
            long gap = java.time.temporal.ChronoUnit.DAYS.between(days.get(i - 1), days.get(i));
            if (gap > 0 && gap < 5) return false;
        }
        return true;
    }

    private List<DailyBar> read(CachedDailyHistory.Target target, LocalDate from) {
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

    private void pause() {
        if (pauseMillis <= 0) return;
        try {
            Thread.sleep(pauseMillis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Abruf abgebrochen.");
        }
    }
}
