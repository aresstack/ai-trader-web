package demo.ui.fx.chart.events;

import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.chart.ChartEvents;
import com.aresstack.aitrader.application.chart.TradeActivity;
import com.aresstack.aitrader.application.events.CalendarReader;
import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.application.events.UpcomingEvents;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.news.story.NewsDesk;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.events.EventViews;
import demo.ui.fx.research.news.MarketIntelUi;
import demo.ui.fx.research.news.NewsFocus;
import demo.ui.fx.workspace.ActiveDesk;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;

import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Tells the charts what the rest of the program knows about a security: its reports, dividends, analysts' calls and
 * news, the dates of the economy and the user's own purchases and sales. Whoever knows about more events registers a
 * source of its own at {@link ChartEvents}.
 */
public final class ChartEventsFeature {
    /** So long a chart stays on a security before anything is read for its marks. */
    private static final int PATIENCE_MILLIS = 1500;

    private ChartEventsFeature() {
    }

    /** What the user traded himself in the account that is chosen at the moment. */
    private record Own(List<TradeActivity.Execution> executions, boolean practising) {
    }

    private static volatile Own own = new Own(List.of(), false);

    public static void install(ResearchSetup setup) {
        ResearchServices services = setup.services();
        ChartEvents events = services.find(ChartEvents.class).orElse(null);
        if (events == null) return;
        DesktopContext context = setup.context();
        Clock clock = setup.environment().clock();
        Executor later = CompletableFuture.delayedExecutor(PATIENCE_MILLIS, TimeUnit.MILLISECONDS, setup.environment().worker());
        Settled settled = new Settled(events, later, clock);
        Supplier<UpcomingEvents> dates = () -> services.findOr(UpcomingEvents.class, UpcomingEvents.none());
        Supplier<ProductLinks> links = () -> services.findOr(ProductLinks.class, ProductLinks.none());
        Subject subject = new Subject(links);
        Opening opening = new Windows(services);
        SecurityInformation companies = context.securityInfo();
        NewsInGerman german = services.find(NewsInGerman.class).orElseGet(NewsInGerman::none);

        events.register(new ReportEvents(dates, subject, settled, opening, clock));
        events.register(new DividendEvents(dates, companies, subject, settled, opening, clock));
        if (companies != null) events.register(new AnalystEvents(companies, subject, settled, opening, clock));
        events.register(new NewsEvents(() -> services.findOr(NewsDesk.class, null), german, subject,
                charted -> NewsFocus.of(charted, links.get(), context.overview(), Set.of()), settled, opening, clock));
        events.register(new TradeEvents(() -> own.executions(), () -> own.practising(), links, opening, clock));
        events.register(new EconomyEvents(() -> services.findOr(CalendarReader.class, null), subject, opening, clock));

        // Installed after all features that know something; what each finds out later reaches the charts by itself.
        dates.get().onChange(events::changed);
        links.get().onChange(link -> events.changed());
        services.find(NewsDesk.class).ifPresent(news -> news.onChange(events::changed));
        german.onChange(events::changed);
        if (companies != null) {
            companies.observe(change -> {
                if (change instanceof SecurityInformation.Event.AnalystsUpdated || change instanceof SecurityInformation.Event.FundamentalsUpdated) events.changed();
            });
        }
        if (context.trades() != null) {
            Consumer<TradeActivity> traded = activity -> {
                Own now = new Own(activity.executions(), context.accountOverview() != null && context.accountOverview().practising());
                if (now.equals(own)) return;
                own = now;
                events.changed();
            };
            context.trades().activityProperty().addListener((observable, before, activity) -> traded.accept(activity));
            traded.accept(context.trades().activityProperty().get());
        }
    }

    /** Opens what belongs to a mark in the perspective in front. */
    private record Windows(ResearchServices services) implements Opening {
        private Optional<FxWorkspace> workspace() {
            return services.find(ActiveDesk.class).map(ActiveDesk::get);
        }

        private void show(PanelKind kind, Instrument instrument) {
            workspace().ifPresent(workspace -> workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(kind, instrument, null)));
        }

        @Override public void calendar(UpcomingEvent date) {
            services.find(EventViews.class).ifPresent(calendar -> workspace().ifPresent(workspace -> calendar.open(workspace, date)));
        }

        @Override public void company(Instrument instrument) {
            show(PanelKind.COMPANY, instrument);
        }

        @Override public void analysts(Instrument instrument) {
            show(PanelKind.ANALYSTS, instrument);
        }

        @Override public void article(String storyId) {
            workspace().ifPresent(workspace -> workspace.execute(new WorkspaceCommand.OpenNewsArticle(storyId)));
        }

        @Override public void orders() {
            workspace().ifPresent(workspace -> workspace.execute(WorkspaceCommand.OpenPanel.of(PanelKind.ORDERS)));
        }

        @Override public void page(String address) {
            MarketIntelUi.browse(address);
        }
    }
}
