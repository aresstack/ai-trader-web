package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.application.research.sectors.IndexSectorSource;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.workspace.DesktopContext;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Daily closes through the broker connection: the instrument is found by its ISIN, the preferred
 * listing is chosen as everywhere else, and one request for daily candles covers all periods.
 * Which listing belongs to an ISIN is remembered for the session, and requests are spaced out.
 */
final class BrokerClosePrices implements IndexSectorSource.Prices {
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final int DAYS = 50;
    private static final long PAUSE_MILLIS = 40;

    private record Resolved(Listing listing, String symbol) { }

    private final DesktopContext context;
    private final Map<String, Optional<Resolved>> resolved = new ConcurrentHashMap<>();

    BrokerClosePrices(DesktopContext context) {
        this.context = context;
    }

    @Override public Optional<IndexSectorSource.Series> closes(String isin, String name) {
        Optional<Resolved> target = resolved.get(isin);
        if (target == null) {
            target = resolve(isin);
            resolved.put(isin, target);
        }
        if (target.isEmpty()) return Optional.empty();
        pause();
        Listing listing = target.get().listing();
        List<Candle> candles = context.overview().history(listing, HistoryRequest.recentDays(DAYS, AggregationPeriod.ONE_DAY)).candles();
        Map<LocalDate, IndexSectorSource.Close> closes = new LinkedHashMap<>();
        for (Candle candle : candles) {
            if (candle.time() == null || candle.close() == null) continue;
            LocalDate session = candle.time().atZone(ZONE).toLocalDate();
            closes.put(session, new IndexSectorSource.Close(session, candle.close()));
        }
        return Optional.of(new IndexSectorSource.Series(target.get().symbol(), listing.currency(), new ArrayList<>(closes.values())));
    }

    /** Only an instrument with exactly this ISIN counts; a similar name is no match. */
    private Optional<Resolved> resolve(String isin) {
        pause();
        Optional<Instrument> instrument = context.overview().findInstruments(isin).instruments().stream()
                .filter(candidate -> isin.equalsIgnoreCase(candidate.isin())).findFirst();
        if (instrument.isEmpty()) return Optional.empty();
        Optional<Listing> listing = context.listingPreference().choose(instrument.get(), context.overview().listings(instrument.get()));
        String symbol = instrument.get().symbol();
        return listing.map(value -> new Resolved(value, symbol == null || symbol.isBlank() ? isin : symbol.strip()));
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
