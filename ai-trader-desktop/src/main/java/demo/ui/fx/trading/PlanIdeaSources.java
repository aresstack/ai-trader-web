package demo.ui.fx.trading;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.ideas.TradeIdeas;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.news.SecurityNews;
import com.aresstack.aitrader.application.pullback.PullbackRadar;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.trading.desk.PastOfSecurity;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.plan.PlanBasis;
import com.aresstack.aitrader.application.trading.plan.PlanIdea;
import com.aresstack.aitrader.application.trading.plan.PlanIdeas;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.news.NewsEntry;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackCase;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import demo.ui.fx.workspace.DesktopContext;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Collects what a plan for one security could start with. What the course says is there at once; every other source
 * is asked on its own in the background, so that a slow one holds up nobody.
 */
final class PlanIdeaSources implements AutoCloseable {
    private static final Duration NEWS_SINCE = Duration.ofDays(7);

    /** @param further whether more may follow */
    record Found(List<PlanIdea> ideas, boolean further) {
    }

    private final DesktopContext context;
    private final TradingDesk desk;
    private final Consumer<Found> listener;
    private final List<PlanIdea> ideas = new ArrayList<>();
    private int round;
    private int open;

    PlanIdeaSources(DesktopContext context, Consumer<Found> listener) {
        this.context = context;
        this.desk = context.trading();
        this.listener = listener;
    }

    /** Ask for another security; answers about the one before are no longer passed on. */
    void about(PlanBasis basis, PastOfSecurity past) {
        int mine = ++round;
        ideas.clear();
        ideas.addAll(PlanIdeas.course(basis));
        ResearchServices services = context.research();
        CurrencyRates rates = services.findOr(CurrencyRates.class, CurrencyRates.none());
        List<Supplier<List<PlanIdea>>> sources = new ArrayList<>();
        sources.add(() -> PlanIdeas.signals(past.check(desk, Optional.empty(), Map.of()), past.daily().closedCandles(), desk.strategies()));
        services.find(PullbackRadar.class).ifPresent(radar -> sources.add(() -> setback(radar, basis.share())));
        services.find(TradeIdeas.class).ifPresent(board -> sources.add(() -> PlanIdeas.ideas(board.board().buy(), basis, rates)));
        sources.add(() -> PlanIdeas.news(news(services, basis.share())));
        open = sources.size();
        tell();
        for (Supplier<List<PlanIdea>> source : sources) {
            context.worker().execute(() -> {
                List<PlanIdea> found;
                try {
                    found = source.get();
                } catch (RuntimeException unavailable) {
                    // A source that is down has nothing to say; the others go on.
                    found = List.of();
                }
                List<PlanIdea> more = found;
                Async.onFx(() -> {
                    if (mine != round) return;
                    ideas.addAll(more);
                    open--;
                    tell();
                });
            });
        }
    }

    void nothing() {
        round++;
        ideas.clear();
        open = 0;
    }

    private void tell() {
        listener.accept(new Found(List.copyOf(ideas), open > 0));
    }

    /** The deepest fall of the last week or month that has a story. */
    private static List<PlanIdea> setback(PullbackRadar radar, Instrument share) {
        for (PullbackSpan span : new PullbackSpan[] {PullbackSpan.WEEK, PullbackSpan.MONTH}) {
            Optional<Pullback> fall = radar.explain(share, span).map(PullbackCase::pullback);
            List<PlanIdea> found = fall.map(PlanIdeas::pullback).orElse(List.of());
            if (!found.isEmpty()) return found;
        }
        return List.of();
    }

    /** What is written about the share, in German where the news window knows it already; nothing is translated for this list alone. */
    private List<NewsHeadline> news(ResearchServices services, Instrument share) {
        Instant since = desk.environment().clock().instant().minus(NEWS_SINCE);
        NewsInGerman german = services.findOr(NewsInGerman.class, NewsInGerman.none());
        return services.findOr(SecurityNews.class, SecurityNews.none()).read(share, since, SecurityNews.Effort.FULL).entries().stream().map(NewsEntry::headline)
                .filter(report -> !report.time().isBefore(since))
                .map(report -> new NewsHeadline(report.id(), report.time(), german.shown(report.headline()), report.source(), report.instrumentIds(), report.countryIds())).toList();
    }

    @Override public void close() {
        round++;
    }
}
