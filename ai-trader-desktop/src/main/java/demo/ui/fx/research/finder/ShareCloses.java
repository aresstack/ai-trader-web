package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import demo.ui.fx.research.finder.TargetChart.Close;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * The closes of a share or index for the small chart, in the currency or the points its target is said in. They come from the daily prices
 * the program keeps anyway; only a share without any is read from the broker.
 */
final class ShareCloses {
    private static final System.Logger LOG = System.getLogger(ShareCloses.class.getName());
    private static final int SESSIONS = 300;

    private final DesktopContext context;
    private final Clock clock;
    private final Map<String, List<Close>> kept = new HashMap<>();

    ShareCloses(DesktopContext context, Clock clock) {
        this.context = context;
        this.clock = clock;
    }

    /** Tells the closes on the FX thread, at once when they were read before; an empty list when there are none. */
    void of(Instrument share, String currency, Consumer<List<Close>> told) {
        LocalDate today = LocalDate.now(clock);
        String key = share.id() + "|" + currency + "|" + today;
        List<Close> known = kept.get(key);
        if (known != null) {
            told.accept(known);
            return;
        }
        context.worker().execute(() -> {
            List<Close> read = List.of();
            try {
                read = read(share, currency, today);
            } catch (RuntimeException unavailable) {
                LOG.log(System.Logger.Level.DEBUG, "Kein Kursverlauf für den kleinen Chart.", unavailable);
            }
            List<Close> closes = read;
            Platform.runLater(() -> {
                if (!closes.isEmpty()) kept.put(key, closes);
                told.accept(closes);
            });
        });
    }

    /** The home market whose prices are in this currency. */
    static Optional<HomeMarket> market(String currency) {
        return List.of(HomeMarket.US, HomeMarket.GERMANY).stream().filter(each -> each.currency().equalsIgnoreCase(currency)).findFirst();
    }

    private List<Close> read(Instrument share, String currency, LocalDate today) {
        Optional<HomeMarket> market = market(currency);
        if (market.isPresent() && !share.isin().isBlank() && !share.isIndex()) {
            Optional<DailySeries> series = context.research().find(DailyHistory.class).flatMap(history -> history.series(share.isin(), share.name(), market.get(), SESSIONS));
            // A series in another currency would stand at another height than the target.
            if (series.isPresent() && currency.equalsIgnoreCase(series.get().listing().currency())) {
                List<Close> closes = new ArrayList<>();
                for (DailyBar bar : series.get().recent(SESSIONS)) closes.add(new Close(bar.session(), bar.close().doubleValue()));
                if (!closes.isEmpty()) return closes;
            }
        }
        List<Listing> listings = context.trading().data().listings(InstrumentRef.of(share)).stream()
                .filter(listing -> currency.isEmpty() || currency.equalsIgnoreCase(listing.currency())).toList();
        Optional<Listing> venue = market.flatMap(each -> each.choose(listings)).or(() -> listings.stream().findFirst());
        if (venue.isEmpty()) return List.of();
        var bars = context.trading().data().bars(venue.get(), new HistoryRequest(today.minusDays(420), AggregationPeriod.ONE_DAY));
        return bars.closedCandles().stream().filter(candle -> candle.close() != null && candle.close().signum() > 0)
                .map(candle -> new Close(candle.time().atZone(clock.getZone()).toLocalDate(), candle.close().doubleValue())).toList();
    }
}
