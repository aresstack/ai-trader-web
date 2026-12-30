package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.statistics.SecurityStatistics;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile;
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
 * What a share or index did so far: its closes for the small chart, in the currency or the points its target is said in, and how much it usually
 * fluctuates, to judge the price of a product by. Both come from the daily prices the program keeps anyway; only the closes of a share without any
 * are read from the broker. What was read once is there at once for every window.
 */
final class SharePast {
    private static final System.Logger LOG = System.getLogger(SharePast.class.getName());
    private static final int SESSIONS = 300;

    private final DesktopContext context;
    private final Clock clock;
    private final Map<String, List<Close>> kept = new HashMap<>();
    private final Map<String, VolatilityProfile> profiles = new HashMap<>();

    SharePast(DesktopContext context, Clock clock) {
        this.context = context;
        this.clock = clock;
    }

    /** Tells the closes on the FX thread, at once when they were read before; an empty list when there are none. */
    void closes(Instrument share, String currency, Consumer<List<Close>> told) {
        LocalDate today = LocalDate.now(clock);
        String key = key(share, currency, today);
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

    /** Tells how much the share usually fluctuates, on the FX thread, at once when that is known; null when nobody can say it. */
    void fluctuation(Instrument share, String currency, Consumer<VolatilityProfile> told) {
        String key = key(share, currency, LocalDate.now(clock));
        VolatilityProfile known = profiles.get(key);
        if (known != null || share.isin().isBlank()) {
            told.accept(known);
            return;
        }
        SecurityStatistics statistics = context.research().findOr(SecurityStatistics.class, SecurityStatistics.none());
        context.worker().execute(() -> {
            Optional<VolatilityProfile> profile = Optional.empty();
            try {
                // Reads the days of a share nobody has looked at yet, so that there is something to compare with.
                if (statistics.home(share.isin()).isEmpty()) {
                    context.research().find(DailyHistory.class).ifPresent(history -> market(currency).ifPresent(market -> history.series(share.isin(), share.name(), market, SESSIONS)));
                }
                profile = statistics.volatility(share.isin());
            } catch (RuntimeException unavailable) {
                LOG.log(System.Logger.Level.DEBUG, "Ohne die übliche Schwankung wird kein Preis beurteilt.", unavailable);
            }
            VolatilityProfile found = profile.orElse(null);
            Platform.runLater(() -> {
                if (found != null) profiles.put(key, found);
                told.accept(found);
            });
        });
    }

    private static String key(Instrument share, String currency, LocalDate today) {
        return share.id() + "|" + currency + "|" + today;
    }

    /** The home market whose prices are in this currency. */
    private static Optional<HomeMarket> market(String currency) {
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
