package demo.ui.fx.research.daily;

import com.aresstack.aitrader.adapter.demo.app.DemoCompanies;
import com.aresstack.aitrader.application.IndexDirectory;
import com.aresstack.aitrader.application.InstrumentMasterData;
import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.application.briefing.Subject;
import com.aresstack.aitrader.application.daily.DailyDesk;
import com.aresstack.aitrader.application.daily.EarlyQuotes;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.Watchlist;
import demo.ui.fx.DemoMode;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.ideas.IdeasDesk;
import demo.ui.fx.workspace.DesktopContext;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/** Where the reports read in the running program: at the broker, or in the invented market of the demo mode. */
final class DailyDesks {
    /** The reader lives here, whatever zone the computer is set to. */
    static final ZoneId ZONE = ZoneId.of("Europe/Berlin");

    private final ResearchSetup setup;
    private final Companies companies;

    DailyDesks(ResearchSetup setup) {
        this.setup = setup;
        companies = new Companies(setup.context().indices());
    }

    /** @param clock the moment a report is written for; the demo mode writes some for the days before */
    DailyDesk at(Clock clock) {
        DesktopContext context = setup.context();
        ResearchServices services = setup.services();
        Supplier<List<Watchlist>> watchlists = () -> context.watchlists() == null ? List.of() : context.watchlists().all();
        Function<Instant, List<NewsHeadline>> headlines = since -> context.news() == null ? List.of() : context.news().load(since);
        Function<String, List<AnalystRating>> ratings = isin -> context.securityInfo() == null ? List.of()
                : context.securityInfo().analysts(isin).map(AnalystOpinions::ratings).orElse(List.of());
        boolean demo = DemoMode.active();
        InventedMarkets invented = demo ? new InventedMarkets(services, clock) : null;
        return new DailyDesk(context.overview(), context.listingPreference(), watchlists,
                () -> context.accountOverview() != null && context.accountOverview().practising(), () -> connected(context),
                companies, demo ? InventedMarkets.INDEXES : DailyDesk.worldIndexes(),
                demo ? invented : (index, sessions) -> services.find(DailyHistory.class).flatMap(history -> history.series(index.isin(), index.name(), Subject.INDEXES, sessions)),
                demo ? invented : new EarlyQuotes(context.overview(), context.listingPreference(), services, clock), headlines, ratings, DailyDesks::identified,
                () -> services.find(IdeasDesk.class).map(IdeasDesk::ideas), demo ? "Demo-Daten" : "comdirect", services, ZONE);
    }

    static boolean connected(DesktopContext context) {
        return context.connection() == null || context.connection().state() == ConnectionController.State.CONNECTED;
    }

    /** With the ISIN, which the broker states as its id and the demo only knows of its companies. */
    private static Instrument identified(Instrument instrument) {
        return DemoCompanies.withIsin(InstrumentMasterData.withIsinFromId(instrument));
    }

    /** The members of the collected indexes. Putting them together reads every list, so it happens once until one changes. */
    private static final class Companies implements Supplier<MarketMap> {
        private final IndexDirectory indices;
        private volatile Optional<MarketMap> known = Optional.empty();

        Companies(IndexDirectory indices) {
            this.indices = indices;
            // The directory lives as long as this one does.
            if (indices != null) indices.observe(event -> {
                if (event instanceof IndexDirectory.Event.CatalogUpdated || event instanceof IndexDirectory.Event.CompositionUpdated) known = Optional.empty();
            });
        }

        @Override public synchronized MarketMap get() {
            if (indices == null) return null;
            if (known.isEmpty()) known = Optional.of(MarketMap.of(indices.catalog(), indices::composition));
            return known.orElse(null);
        }
    }
}
