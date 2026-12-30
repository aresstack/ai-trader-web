package demo.ui.fx.research.sources;

import com.aresstack.aitrader.adapter.comdirect.ComdirectConnection;
import com.aresstack.aitrader.adapter.comdirect.quotes.MorganStanleyIndicationSource;
import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.sources.DataSources;
import com.aresstack.aitrader.application.sources.SourceNeed;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.news.ContextSettings;
import demo.ui.fx.research.news.MarketIntel;
import demo.ui.fx.setup.access.Accesses;
import demo.ui.fx.workspace.DesktopContext;

import java.time.ZoneId;
import java.util.List;

/**
 * Entry point of the feature "Datenquellen": which outside providers deliver right now, which do not and why.
 * Every feature that reads a provider makes it known to {@link DataSources} itself; here come the broker's own
 * sources, the checks after the start and the login, and the window.
 */
public final class DataSourcesFeature {
    /** Looked at when the user's lists hold no share whose pages were read before. */
    private static final String KNOWN_SHARE = "DE0007164600";

    private DataSourcesFeature() {
    }

    public static void install(ResearchSetup setup) {
        DataSources sources = setup.services().find(DataSources.class).orElse(null);
        if (sources == null) return;
        ComdirectConnection broker = setup.connection();
        SourceChecks checks = broker == null ? null : new SourceChecks(sources, setup.environment().clock());
        setup.views().panel(PanelKind.DATA_SOURCES, (state, context, workspace) -> new DataSourcesPanel(sources,
                context.research().find(Accesses.class).orElse(null), context.connection(), on -> gdelt(sources, on),
                checks == null ? () -> { } : checks::opened, workspace, setup.environment().clock().withZone(ZoneId.systemDefault())));
        // The demo and tests without a broker ask nothing outside.
        if (broker == null) return;
        broker(sources, broker, setup.context());
        // A page of the issuer is about one of its products, so there is nothing to ask before the user looks at one.
        sources.add(SourceCatalog.MORGAN_STANLEY, () -> MorganStanleyIndicationSource.enabled() ? SourceNeed.NOTHING
                : new SourceNeed(SourceNeed.Kind.SWITCHED_OFF, "ausgeschaltet"), null);
        ConnectionController session = setup.context().connection();
        if (session != null) {
            session.stateProperty().addListener((property, before, state) -> {
                if (state == ConnectionController.State.CONNECTED) checks.connected();
                else if (state == ConnectionController.State.DISCONNECTED) checks.disconnected();
            });
        }
        checks.started();
    }

    /** GDELT asks for nothing and has no access to set up; the user can only do without it. */
    private static void gdelt(DataSources sources, boolean on) {
        ContextSettings chosen = MarketIntel.get().providers();
        if (chosen != null) {
            chosen.enable(SourceCatalog.GDELT.id(), on);
            MarketIntel.get().sourcesChanged();
        } else if (on) {
            DemoSources.setUp(sources, SourceCatalog.GDELT);
        } else {
            DemoSources.switchOff(sources, SourceCatalog.GDELT);
        }
    }

    private static void broker(DataSources sources, ComdirectConnection broker, DesktopContext context) {
        SourceNeed login = new SourceNeed(SourceNeed.Kind.LOGIN, "nicht angemeldet");
        SecurityInformation companies = context.securityInfo();
        sources.add(SourceCatalog.COMDIRECT, () -> broker.isConnected() ? SourceNeed.NOTHING : login, () -> {
            // The same way a chart takes: find the share, take its first venue, ask for its price.
            Instrument share = context.overview().search(KNOWN_SHARE).stream().findFirst().orElse(null);
            List<Listing> listings = share == null ? List.of() : context.overview().listings(share);
            if (!listings.isEmpty()) context.overview().marketData(listings.get(0));
        });
        // Said from the beginning: the user sees a program that waits for the login, not one that has not asked yet.
        sources.look(SourceCatalog.COMDIRECT.id());
        if (companies == null) return;
        sources.add(SourceCatalog.INFORMER, null, () -> companies.refreshFundamentals(share(context, companies)));
        sources.add(SourceCatalog.CUSTOMER, () -> broker.webSession().isPresent() ? SourceNeed.NOTHING
                : broker.isConnected() ? new SourceNeed(SourceNeed.Kind.LOGIN, "die Anmeldung brachte keine Websitzung mit") : login,
                () -> companies.refreshAnalysts(share(context, companies)));
        sources.look(SourceCatalog.CUSTOMER.id());
    }

    /** A share of the user's own lists, so that what is read is of use; its company pages were read before, so it is no fund or warrant. */
    private static String share(DesktopContext context, SecurityInformation companies) {
        if (context.watchlists() != null) {
            for (Watchlist list : context.watchlists().all()) {
                for (WatchlistEntry entry : list.entries()) {
                    if (!entry.isin().isEmpty() && companies.fundamentals(entry.isin()).filter(known -> known.available()).isPresent()) return entry.isin();
                }
            }
        }
        return KNOWN_SHARE;
    }
}
