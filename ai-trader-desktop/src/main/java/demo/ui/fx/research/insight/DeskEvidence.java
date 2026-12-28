package demo.ui.fx.research.insight;

import com.aresstack.aitrader.application.insight.Evidence;
import com.aresstack.aitrader.application.news.CombinedNews;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import demo.ui.fx.workspace.DesktopContext;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * What the analysis methods read, taken from what the application already collects: the shared daily bars of
 * the screener, the merged news of the news window and the fundamentals of the company window. Nothing is
 * fetched a second way; a partner feature that is missing is a data gap in the report.
 */
final class DeskEvidence implements Evidence {
    private final DesktopContext context;
    private final ResearchServices services;

    DeskEvidence(DesktopContext context, ResearchServices services) {
        this.context = context;
        this.services = services;
    }

    @Override public Optional<Prices> prices(Hypothesis.Security security, int sessions) {
        if (security.isin().isEmpty()) return Optional.empty();
        Optional<DailyHistory> history = services.find(DailyHistory.class);
        if (history.isEmpty()) return Optional.empty();
        // The home market first, so the volume is the one that counts; the other venues when it has no listing.
        List<HomeMarket> markets = security.isin().startsWith("US") ? List.of(HomeMarket.US, HomeMarket.GERMANY)
                : List.of(HomeMarket.GERMANY, HomeMarket.US);
        for (HomeMarket market : markets) {
            Optional<DailySeries> series;
            try {
                series = history.get().series(security.isin(), security.name(), market, sessions);
            } catch (RuntimeException failure) {
                continue;
            }
            if (series.isPresent() && series.get().bars().size() >= 2) {
                DailySeries found = series.get();
                String currency = found.listing().currency() == null || found.listing().currency().isBlank()
                        ? market.currency() : found.listing().currency();
                return Optional.of(new Prices("broker-daily", market.label(), currency,
                        found.recent(sessions).stream().map(bar -> new Bar(bar.session(), bar.close(), bar.volume())).toList()));
            }
        }
        return Optional.empty();
    }

    @Override public Headlines headlines(Instant since) {
        try {
            Optional<CombinedNews> combined = services.find(CombinedNews.class);
            List<NewsHeadline> items = combined.isPresent() ? combined.get().load(context.news(), since, null).headlines()
                    : context.news().load(since);
            return new Headlines("news", items, "");
        } catch (RuntimeException failure) {
            return new Headlines("news", List.of(), "Die Nachrichten konnten nicht gelesen werden: "
                    + (failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage()));
        }
    }

    @Override public Optional<SecurityFundamentals> fundamentals(String isin) {
        return context.securityInfo() == null ? Optional.empty() : context.securityInfo().fundamentals(isin);
    }
}
