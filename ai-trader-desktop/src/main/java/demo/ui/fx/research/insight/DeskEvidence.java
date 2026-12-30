package demo.ui.fx.research.insight;

import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.insight.Evidence;
import com.aresstack.aitrader.application.news.CombinedNews;
import com.aresstack.aitrader.application.news.NewsMerger;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.history.SessionTimes;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.news.NewsComparison;
import demo.ui.fx.workspace.DesktopContext;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * What the analysis methods read, taken from what the application already collects: the shared daily bars of
 * the screener, the merged news of the news window and the figures of the company window. Nothing is
 * fetched a second way; a partner feature that is missing is a data gap in the report.
 */
final class DeskEvidence implements Evidence {
    private static final Logger LOG = Logger.getLogger(DeskEvidence.class.getName());
    /** How long a company whose figures could not be read is left alone. */
    private static final Duration AGAIN = Duration.ofMinutes(30);

    private final DesktopContext context;
    private final ResearchServices services;
    private final Clock clock;
    private final Map<String, Instant> unread = new ConcurrentHashMap<>();

    DeskEvidence(DesktopContext context, ResearchServices services, Clock clock) {
        this.context = context;
        this.services = services;
        this.clock = clock;
    }

    /** The home market first, so the volume is the one that counts; the other venues when it has no listing. */
    private static List<HomeMarket> markets(Hypothesis.Security security) {
        return security.isin().startsWith("US") ? List.of(HomeMarket.US, HomeMarket.GERMANY) : List.of(HomeMarket.GERMANY, HomeMarket.US);
    }

    @Override public Optional<Prices> prices(Hypothesis.Security security, int sessions) {
        if (security.isin().isEmpty()) return Optional.empty();
        Optional<DailyHistory> history = services.find(DailyHistory.class);
        if (history.isEmpty()) return Optional.empty();
        for (HomeMarket market : markets(security)) {
            Optional<DailySeries> series;
            try {
                series = history.get().series(security.isin(), security.name(), market, sessions);
            } catch (RuntimeException failure) {
                continue;
            }
            if (series.isEmpty()) continue;
            DailySeries found = series.get();
            // A day that was still running when the bars were read has no close: by the evening its price may stand on the other side of a limit.
            LocalDate over = SessionTimes.lastFinalDay(market, found.checkedAt());
            List<Bar> bars = found.recent(sessions + 1).stream().filter(bar -> !bar.session().isAfter(over)).map(bar -> new Bar(bar.session(), bar.close(), bar.volume())).toList();
            if (bars.size() < 2) continue;
            String currency = found.listing().currency() == null || found.listing().currency().isBlank() ? market.currency() : found.listing().currency();
            return Optional.of(new Prices("broker-daily", market.label(), currency, bars));
        }
        return Optional.empty();
    }

    @Override public Optional<LocalDate> closed(Hypothesis.Security security) {
        return Optional.of(SessionTimes.lastFinalDay(markets(security).getFirst(), clock.instant()));
    }

    @Override public Headlines headlines(Instant since) {
        try {
            Optional<CombinedNews> combined = services.find(CombinedNews.class);
            if (combined.isEmpty()) return new Headlines("news", context.news().load(since), "");
            CombinedNews.Result read = combined.get().load(context.news(), since, null);
            // The merged news only tell of a feed that failed. Without a word about it that would look like a feed with nothing to report.
            NewsComparison.SourceLine broker = read.comparison().source(NewsMerger.COMDIRECT);
            return new Headlines("news", read.headlines(), broker == null || !broker.failed() ? "" : "Die Nachrichten von " + broker.label() + " konnten nicht gelesen werden: " + broker.failure());
        } catch (RuntimeException failure) {
            return new Headlines("news", List.of(), "Die Nachrichten konnten nicht gelesen werden: "
                    + (failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage()));
        }
    }

    /** What the company window would show: read when it is missing or older than the user allows in the settings, never when they want to do that by hand. */
    @Override public Optional<SecurityFundamentals> fundamentals(String isin) {
        SecurityInformation companies = context.securityInfo();
        if (companies == null) return Optional.empty();
        Instant now = clock.instant(), failed = unread.get(isin);
        if (failed == null || failed.plus(AGAIN).isBefore(now)) {
            try {
                companies.ensureFundamentals(isin);
            } catch (RuntimeException failure) {
                LOG.log(Level.FINE, "Company figures of " + isin + " were not read.", failure);
            }
            if (companies.fundamentalsStale(isin)) unread.put(isin, now);
            else unread.remove(isin);
        }
        return companies.fundamentals(isin);
    }
}
