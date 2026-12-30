package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.adapter.demo.app.DemoCompanies;
import com.aresstack.aitrader.adapter.demo.app.DemoIndexes;
import com.aresstack.aitrader.application.InstrumentMasterData;
import com.aresstack.aitrader.application.briefing.CompanyDirectory;
import com.aresstack.aitrader.application.briefing.SecurityForm;
import com.aresstack.aitrader.application.briefing.Subject;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.pullback.PullbackMarkets;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import com.aresstack.aitrader.application.research.sectors.StockSectors;
import com.aresstack.aitrader.application.world.LeadIndexes;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.pullback.PullbackUniverse;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.data.AccountState;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.workspace.DesktopContext;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.value.ChangeListener;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * The stocks the radar looks at: the members of the collected indexes, and what the user watches or holds.
 * The demo has two invented indexes of its own; they stand for America and Germany there.
 */
final class DeskMarkets implements PullbackMarkets {
    /** Countries whose lead index stands for a home market; the globe reads the same ones. */
    private static final Map<String, String> LEADING = Map.of(HomeMarket.US.id(), "US", HomeMarket.GERMANY.id(), "DE");
    private static final String EURO = "eur", EURO_INDEX = "estoxx50";
    private static final Map<String, Benchmark> INVENTED = Map.of(
            HomeMarket.US.id(), new Benchmark(DemoIndexes.US_ISIN, DemoIndexes.US_NAME, Subject.INDEXES),
            HomeMarket.GERMANY.id(), new Benchmark(DemoIndexes.ALL_ISIN, "Demo-Index 12", Subject.INDEXES));

    private final DesktopContext context;
    private final ResearchServices services;
    private final boolean demo;
    /** What the broker said an instrument is; the user's own stocks often come without an ISIN. */
    private final Map<String, Optional<Instrument>> instruments = new ConcurrentHashMap<>();
    /** Home market of every index member seen so far. */
    private final Map<String, HomeMarket> homes = new ConcurrentHashMap<>();
    /** What is in the selected account, and while it is read again what was in it before. */
    private volatile List<AccountPosition> held = List.of();

    DeskMarkets(DesktopContext context, ResearchServices services, boolean demo) {
        this.context = context;
        this.services = services;
        this.demo = demo;
    }

    /**
     * Follows login, watchlists and depot from now on, and tells when there may be other stocks to look at than before,
     * prices for those that had none, or no new ones any more. Call on the JavaFX thread; it tells on any.
     */
    Subscription follow(Runnable changed) {
        List<Subscription> followed = new ArrayList<>();
        ConnectionController bank = context.connection();
        if (bank != null) {
            // A connection that is only lost for a moment is back before anybody has to be told.
            ChangeListener<ConnectionController.State> login = (observable, before, state) -> {
                if (state == ConnectionController.State.CONNECTED || state == ConnectionController.State.DISCONNECTED) changed.run();
            };
            bank.stateProperty().addListener(login);
            followed.add(() -> bank.stateProperty().removeListener(login));
        }
        if (context.watchlists() != null) followed.add(context.watchlists().observe(lists -> changed.run()));
        if (context.accountOverview() != null) {
            ReadOnlyObjectProperty<AccountPortfolio> account = context.accountOverview().portfolioProperty();
            hold(account.get());
            ChangeListener<AccountPortfolio> depot = (observable, before, now) -> {
                if (hold(now)) changed.run();
            };
            account.addListener(depot);
            followed.add(() -> account.removeListener(depot));
        }
        return () -> followed.forEach(Subscription::close);
    }

    /**
     * Keeps what is in the account. While that is read again it holds nothing for a moment; its stocks then stay in the list.
     *
     * @return whether other securities are in it than before
     */
    private boolean hold(AccountPortfolio now) {
        if (now == null) return false;
        Set<String> before = ids(held);
        held = List.copyOf(now.positions());
        return !ids(held).equals(before);
    }

    private static Set<String> ids(List<AccountPosition> positions) {
        return positions.stream().map(AccountPosition::instrumentId).collect(Collectors.toSet());
    }

    @Override public List<Member> members(PullbackUniverse universe) {
        if (universe.equals(PullbackUniverse.MINE)) return own();
        Map<String, Member> members = new LinkedHashMap<>();
        IndexUniverses universes = services.find(IndexUniverses.class).orElse(null);
        if (universes == null) return List.of();
        for (String code : groups(universe)) {
            universes.find(code).ifPresent(found -> {
                HomeMarket home = found.definition().market();
                for (IndexMember member : found.members()) {
                    if (member.isin() == null || member.isin().isBlank()) continue;
                    String isin = member.isin().strip().toUpperCase(Locale.ROOT);
                    homes.putIfAbsent(isin, home);
                    members.putIfAbsent(isin, new Member(isin, member.name(), home, code));
                }
            });
        }
        return List.copyOf(members.values());
    }

    @Override public List<String> groups(PullbackUniverse universe) {
        if (!demo) return universe.indexes();
        return universe.equals(PullbackUniverse.USA) ? List.of(IndexUniverses.DEMO_US) : universe.equals(PullbackUniverse.GERMANY) ? List.of(IndexUniverses.DEMO) : List.of();
    }

    /** Whether there is anything behind this choice; the demo knows only two markets. */
    boolean offered(PullbackUniverse universe) {
        return !demo || universe.equals(PullbackUniverse.MINE) || !groups(universe).isEmpty();
    }

    /**
     * Watchlists and holdings, each share once. A warrant, a knock-out or a certificate counts as the share it is
     * written on: it does not fall for reasons of its own.
     */
    private List<Member> own() {
        Map<String, Member> members = new LinkedHashMap<>();
        if (context.watchlists() != null) {
            context.watchlists().all().forEach(list -> {
                for (WatchlistEntry entry : list.entries()) {
                    add(members, new InstrumentRef(entry.listing().instrumentId(), entry.wkn(), entry.isin(), entry.instrumentName()), entry.listing().currency());
                }
            });
        }
        for (AccountPosition position : positions()) {
            if (!position.instrumentId().isBlank()) add(members, new InstrumentRef(position.instrumentId(), "", "", ""), "");
        }
        return List.copyOf(members.values());
    }

    /** What the user holds, in the account of the broker and in the one of the trading windows. */
    private List<AccountPosition> positions() {
        List<AccountPosition> positions = new ArrayList<>(held);
        AccountState account = context.trading() == null ? null : context.trading().data().account();
        if (account != null && account.positionsKnown()) positions.addAll(account.positions());
        return positions;
    }

    private void add(Map<String, Member> members, InstrumentRef reference, String currency) {
        Optional<Instrument> known = instrument(reference.instrumentId());
        String isin = !reference.isin().isEmpty() ? reference.isin() : known.map(Instrument::isin).orElse("");
        if (!isin.isBlank() && share(known.orElse(null), isin)) {
            String name = !reference.name().isBlank() ? reference.name() : known.map(Instrument::name).orElse(isin);
            add(members, isin, name, !currency.isBlank() ? currency : known.map(Instrument::currency).orElse(""));
            return;
        }
        // Answers at once; a product nobody has looked up yet joins with one of the next readings.
        ProductLinks links = services.findOr(ProductLinks.class, ProductLinks.none());
        known.map(links::find).orElseGet(() -> links.find(reference)).underlying().map(DeskMarkets::identified).filter(base -> !base.isin().isBlank() && share(base, base.isin()))
                .ifPresent(base -> add(members, base.isin(), base.name(), base.currency()));
    }

    private void add(Map<String, Member> members, String isin, String name, String currency) {
        String wanted = isin.strip().toUpperCase(Locale.ROOT);
        members.putIfAbsent(wanted, new Member(wanted, name, market(wanted, currency), ""));
    }

    /** With the ISIN, which the broker states as its id and the demo only knows of its companies. */
    static Instrument identified(Instrument instrument) {
        return DemoCompanies.withIsin(InstrumentMasterData.withIsinFromId(instrument));
    }

    private Optional<Instrument> instrument(String id) {
        Optional<Instrument> known = instruments.get(id);
        if (known != null) return known;
        try {
            Optional<Instrument> found = context.overview().instrument(id).map(DeskMarkets::identified);
            instruments.put(id, found);
            return found;
        } catch (RuntimeException unavailable) {
            // Not connected yet; asked again next time.
            return Optional.empty();
        }
    }

    /** Whether the application knows a company behind this ISIN without asking anybody. */
    static boolean company(String isin) {
        return CompanyDirectory.bundled().of(isin).isPresent() || DemoCompanies.byIsin(isin).isPresent();
    }

    /** Whether it is a share, as far as one can tell; an index, a fund or a warrant is none. */
    private static boolean share(Instrument instrument, String isin) {
        if (company(isin)) return true;
        // An issuer gives products away, whatever the provider calls them.
        return instrument != null && instrument.issuer().isEmpty() && SecurityForm.of(instrument) == SecurityForm.STOCK;
    }

    @Override public String sector(String isin) {
        // The invented market is small, so its companies are compared by sector instead of by industry.
        return DemoCompanies.byIsin(isin).map(DemoCompanies.Company::sector).orElseGet(() -> services.find(StockSectors.class)
                .flatMap(sectors -> sectors.find(isin)).map(StockSectors.Classified::industry).orElseGet(() -> CompanyDirectory.bundled().industryOf(isin)));
    }

    @Override public HomeMarket market(String isin, String currency) {
        if (homes.isEmpty()) known();
        HomeMarket seen = homes.get(isin);
        if (seen != null) return seen;
        // The same rule as for the watchlists of the screener, so that the days of a share are kept only once.
        if (isin.startsWith("US") || american(isin) || "USD".equalsIgnoreCase(currency)) return HomeMarket.US;
        if (isin.startsWith("DE")) return HomeMarket.GERMANY;
        return services.find(IndexUniverses.class).map(IndexUniverses::definitions).orElse(List.of()).stream().map(IndexUniverses.Definition::market)
                .filter(home -> home.id().equals(EURO)).findFirst().orElse(HomeMarket.GERMANY);
    }

    /** Whether a company from elsewhere has its main listing in New York, e.g. one with an Irish ISIN. */
    private boolean american(String isin) {
        return services.find(StockSectors.class).flatMap(sectors -> sectors.find(isin)).filter(company -> !company.symbol().isEmpty()).isPresent();
    }

    @Override public Optional<Benchmark> benchmark(HomeMarket market) {
        if (demo) return Optional.ofNullable(INVENTED.get(market.id()));
        String country = LEADING.get(market.id());
        if (country != null) {
            return LeadIndexes.bundled().stream().filter(index -> index.countryCode().equals(country)).findFirst()
                    .map(index -> new Benchmark(index.isin(), index.name(), Subject.INDEXES));
        }
        return market.id().equals(EURO) ? collected(EURO_INDEX) : Optional.empty();
    }

    /** An index as the broker's own list names it, so its number is one the broker knows. */
    private Optional<Benchmark> collected(String code) {
        IndexCatalog catalog = context.indices() == null ? null : context.indices().catalog();
        if (catalog == null) return Optional.empty();
        return services.find(IndexUniverses.class).flatMap(universes -> universes.definition(code)).flatMap(definition -> catalog.indexes().stream()
                .filter(index -> index.name().equalsIgnoreCase(definition.index())).findFirst()
                .map(index -> new Benchmark(index.isin(), definition.label(), Subject.INDEXES)));
    }

    /** Every member of the regions, for finding a company by its name without asking anybody. */
    List<Member> known() {
        List<Member> all = new ArrayList<>();
        for (PullbackUniverse region : List.of(PullbackUniverse.USA, PullbackUniverse.GERMANY, PullbackUniverse.EUROPE)) all.addAll(members(region));
        return all;
    }
}
