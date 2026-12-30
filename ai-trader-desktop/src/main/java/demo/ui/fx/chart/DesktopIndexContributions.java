package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.contribution.IndexContributions;
import com.aresstack.aitrader.analysis.contribution.IndexMembershipPort;
import com.aresstack.aitrader.analysis.contribution.IndexWeightPort;
import com.aresstack.aitrader.analysis.contribution.IndexWeights;
import com.aresstack.aitrader.analysis.contribution.MemberPricePort;
import com.aresstack.aitrader.analysis.contribution.MemberSeries;
import com.aresstack.aitrader.analysis.contribution.Memberships;
import com.aresstack.aitrader.application.IndexPreset;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.currency.OneCurrency;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import com.aresstack.aitrader.application.research.sectors.IndexSectorSource;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketIndex;
import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.research.sectors.StoredMasterData;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The index contributions on the application's own sources: members from the collected index
 * compositions, price series through the broker connection at the preferred venue, weights from
 * a provided {@link IndexWeightPort} or, failing that, estimated from the stored market
 * capitalisations. One instance per application, so all chart windows share the kept series.
 *
 * <p>comdirect delivers neither index weights nor their history. The estimate is therefore
 * labelled as one. Capitalisations and prices in different currencies are converted into one;
 * without a weight the view shows percentages only.
 */
public final class DesktopIndexContributions implements IndexContributionSupport, AutoCloseable {
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final long PAUSE_MILLIS = 40;
    /** Share of the members that need a capitalisation before weights are estimated from the rest. */
    private static final double MIN_CAP_SHARE = 0.8;
    private static final long TOP_UP_PAUSE_MILLIS = 3_000;
    private static final long CATALOG_FRESH_MILLIS = 300_000;
    /** What the ISO list of currencies names an amount without one. */
    private static final String NO_CURRENCY = "XXX";
    /** Price-weighted indexes, by ISIN: the weight is the share of the price sum. */
    private static final Set<String> PRICE_WEIGHTED = Set.of("US2605661048", "JP9010C00002");
    static final String ESTIMATE = "Marktkapitalisierung aus den comdirect-Stammdaten (ohne Streubesitz und Kappung), "
            + "heutiger Stand auf den Zeitraum zurückgerechnet";

    private record Resolved(Instrument instrument, Listing listing) { }

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final IndexContributions service;
    private final IndexSectorSource.MasterData masterData;
    private final Map<String, Optional<Resolved>> resolved = new ConcurrentHashMap<>();
    private final Set<String> asked = ConcurrentHashMap.newKeySet();
    /** Member ISIN to the market its index is at home in: there the member trades every minute. */
    /** Index ISIN to the reason it has no weights, as last found. */
    private final Map<String, String> weightNotes = new ConcurrentHashMap<>();
    private final Map<String, HomeMarket> homes = new ConcurrentHashMap<>();
    /** Reads the missing company data of index members, slowly and by itself; null without that service. */
    private final demo.ui.fx.research.sectors.MasterDataTopUp topUp;
    /** The last look at the weights lacked an exchange rate, which may arrive any moment. */
    private volatile boolean rateMissing;
    private volatile IndexCatalog catalog;
    private volatile long catalogAt;

    private DesktopIndexContributions(DesktopContext context, FxWorkspace workspace) {
        this.context = context;
        this.workspace = workspace;
        masterData = context.securityInfo() == null ? IndexSectorSource.MasterData.none() : new StoredMasterData(context.securityInfo());
        topUp = context.securityInfo() == null || "off".equalsIgnoreCase(System.getProperty("aitrader.sectors.masterdata")) ? null
                : new demo.ui.fx.research.sectors.MasterDataTopUp(context.securityInfo(), Clock.systemUTC(), TOP_UP_PAUSE_MILLIS, () -> { });
        service = new IndexContributions(this::members, this::prices, this::weights, Clock.systemUTC(), ZONE);
    }

    /** The instance of this application; created on first use and closed with the research services. */
    public static synchronized DesktopIndexContributions of(DesktopContext context, FxWorkspace workspace) {
        return context.research().find(DesktopIndexContributions.class).orElseGet(() -> {
            DesktopIndexContributions created = new DesktopIndexContributions(context, workspace);
            context.research().provide(DesktopIndexContributions.class, created);
            return created;
        });
    }

    @Override public IndexContributions service() {
        return service;
    }

    // ── Is the instrument an index? ─────────────────────────────

    @Override public Optional<MarketIndex> indexOf(Instrument instrument) {
        if (instrument == null || context.indices() == null) return Optional.empty();
        IndexCatalog known = catalog();
        for (String key : List.of(instrument.isin(), instrument.id())) {
            if (key == null || key.isBlank()) continue;
            Optional<MarketIndex> byIsin = known.byIsin(key.strip().toUpperCase(Locale.ROOT));
            if (byIsin.isPresent()) return byIsin;
        }
        // Without an ISIN only a plain index name counts, never a product that merely carries the name.
        String type = instrument.type().toLowerCase(Locale.ROOT);
        if (!type.isEmpty() && !type.contains("ind")) return Optional.empty();
        if (!instrument.issuer().isBlank() || instrument.name().isBlank()) return Optional.empty();
        return new IndexPreset(instrument.name(), "-").resolve(known);
    }

    private IndexCatalog catalog() {
        long now = System.currentTimeMillis();
        IndexCatalog known = catalog;
        if (known == null || known.isEmpty() || now - catalogAt > CATALOG_FRESH_MILLIS) {
            known = context.indices().catalog();
            catalog = known;
            catalogAt = now;
        }
        return known;
    }

    // ── Members ────────────────────────────────────────────────

    /** Membership periods from the collected snapshots; a missing list is collected once by itself. */
    private List<IndexMembershipPort.Membership> members(String indexIsin) {
        List<IndexComposition> history = context.indices().history(indexIsin);
        if (history.stream().noneMatch(snapshot -> !snapshot.members().isEmpty()) && asked.add(indexIsin)) {
            try {
                context.indices().refreshComposition(indexIsin);
                history = context.indices().history(indexIsin);
            } catch (RuntimeException unavailable) {
                // The view says that no member list is known yet.
            }
        }
        List<IndexMembershipPort.Membership> result = new ArrayList<>();
        Optional<HomeMarket> home = home(indexIsin);
        for (IndexMembershipPort.Membership member : Memberships.fromSnapshots(history)) {
            home.ifPresent(market -> homes.put(member.isin(), market));
            String industry = masterData.of(member.isin()).map(IndexSectorSource.Profile::industry).orElse("");
            result.add(new IndexMembershipPort.Membership(member.isin(), member.name(), IndustryGroups.of(member.isin(), industry),
                    member.validFrom(), member.validTo()));
        }
        return result;
    }

    /** The home market of a known index; empty for an index the application has no market for. */
    private Optional<HomeMarket> home(String indexIsin) {
        Optional<MarketIndex> index = catalog().byIsin(indexIsin);
        if (index.isEmpty()) return Optional.empty();
        return IndexUniverses.defaults().stream().filter(definition -> definition.index().equalsIgnoreCase(index.get().name()))
                .map(IndexUniverses.Definition::market).findFirst();
    }

    /**
     * The listing the member's prices are read at: a venue of the index's home market, because a
     * share of a large index trades there in every interval, while a regional venue shows a
     * handful of trades a day. Only a real home venue counts, never just the same currency;
     * without one the application's usual preference decides.
     */
    static Optional<Listing> homeListing(HomeMarket market, List<Listing> listings) {
        if (market == null) return Optional.empty();
        HomeMarket venuesOnly = new HomeMarket(market.id(), market.label(), "", market.exchangeIds(), market.venueWords(), market.zone());
        return venuesOnly.choose(listings.stream()
                .filter(listing -> market.currency().isEmpty() || listing.currency().isBlank() || market.currency().equalsIgnoreCase(listing.currency()))
                .toList());
    }

    /** The market of the member's index; for an index without one, the country of the ISIN decides. */
    private HomeMarket homeOf(String isin) {
        HomeMarket known = homes.get(isin);
        if (known != null) return known;
        String country = isin.length() < 2 ? "" : isin.substring(0, 2).toUpperCase(Locale.ROOT);
        return country.equals("DE") ? HomeMarket.GERMANY : country.equals("US") ? HomeMarket.US : null;
    }

    // ── Prices ─────────────────────────────────────────────────

    private Optional<MemberPricePort.Prices> prices(String isin, String name, HistoryRequest request) {
        Optional<Resolved> target = resolve(isin);
        if (target.isEmpty()) return Optional.empty();
        pause();
        Listing listing = target.get().listing();
        // Whether the broker's history is adjusted for splits and distributions is not verified.
        return Optional.of(new MemberPricePort.Prices(context.overview().history(listing, request).candles(), listing.venue(),
                listing.currency(), false));
    }

    /** Only an instrument with exactly this ISIN counts; a similar name is no match. */
    private Optional<Resolved> resolve(String isin) {
        Optional<Resolved> known = resolved.get(isin);
        if (known != null) return known;
        pause();
        Optional<Instrument> instrument = demo.ui.fx.BrokerInstruments.byIsin(context.overview(), isin);
        Optional<Resolved> found = instrument.flatMap(value -> {
            List<Listing> listings = context.overview().listings(value);
            return homeListing(homeOf(isin), listings).or(() -> context.listingPreference().choose(value, listings))
                    .map(listing -> new Resolved(value, listing));
        });
        resolved.put(isin, found);
        return found;
    }

    private static void pause() {
        try {
            Thread.sleep(PAUSE_MILLIS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new java.util.concurrent.CancellationException();
        }
    }

    // ── Weights ────────────────────────────────────────────────

    Optional<IndexWeights> weights(String indexIsin, List<MemberSeries> members) {
        Optional<IndexWeights> found = findWeights(indexIsin, members);
        if (found.isPresent()) weightNotes.remove(indexIsin);
        return found;
    }

    private Optional<IndexWeights> findWeights(String indexIsin, List<MemberSeries> members) {
        rateMissing = false;
        Optional<IndexWeights> provided = context.research().find(IndexWeightPort.class)
                .flatMap(port -> port.weights(indexIsin, members));
        if (provided.isPresent()) return provided;
        List<MemberSeries> current = members.stream().filter(member -> member.validTo() == null).toList();
        if (PRICE_WEIGHTED.contains(indexIsin)) {
            Map<String, Money> prices = new LinkedHashMap<>();
            for (MemberSeries member : current) {
                double close = member.closes().length == 0 ? Double.NaN : member.closes()[member.closes().length - 1];
                if (close > 0) prices.put(member.id(), new Money(BigDecimal.valueOf(close), priceCurrency(member.id())));
            }
            // A member without a price would shift every other weight.
            if (prices.size() < current.size()) {
                weightNotes.put(indexIsin, (current.size() - prices.size()) + " Titel ohne Kurs");
                return Optional.empty();
            }
            return inOneCurrency(indexIsin, "Kurse", prices).map(values -> IndexWeights.byPrice(values, "Preisgewichtung aus den Schlusskursen (Anteil an der Kurssumme)"));
        }
        // Capitalisations nobody has collected yet are read in the background; the chart asks again by itself.
        List<MemberSeries> missing = current.stream()
                .filter(member -> masterData.of(member.id()).map(IndexSectorSource.Profile::marketCap).isEmpty()).toList();
        boolean enough = current.size() - missing.size() >= Math.ceil(current.size() * MIN_CAP_SHARE);
        if (!missing.isEmpty()) {
            if (topUp != null) topUp.want(missing.stream().map(MemberSeries::id).toList());
            String names = missing.stream().limit(3).map(MemberSeries::name).collect(java.util.stream.Collectors.joining(", "));
            String state = topUp == null ? "Unternehmensdaten nicht verfügbar"
                    : topUp.working() ? "wird gerade nachgelesen"
                    : topUp.stopped() ? "Nachlesen abgebrochen, comdirect-Unternehmensdaten nicht erreichbar"
                    : "nicht nachlesbar oder automatische Unternehmensdaten stehen auf „nur manuell“";
            weightNotes.put(indexIsin, "Marktkapitalisierung fehlt für " + missing.size() + " von " + current.size() + " Titeln, z. B. " + names
                    + "; " + state);
            // A few gaps do not stop the estimate: those members stay without a weight and show up in the difference row.
            if (!enough) return Optional.empty();
        }
        Set<String> without = missing.stream().map(MemberSeries::id).collect(java.util.stream.Collectors.toSet());
        Map<String, Money> capitalisations = new LinkedHashMap<>();
        for (MemberSeries member : current) {
            if (without.contains(member.id())) continue;
            IndexSectorSource.Profile profile = masterData.of(member.id()).orElseThrow();
            capitalisations.put(member.id(), new Money(profile.marketCap(), named(profile.currency())));
        }
        if (capitalisations.isEmpty()) return Optional.empty();
        String source = missing.isEmpty() ? ESTIMATE
                : ESTIMATE + "; " + missing.size() + " von " + current.size() + " Titeln ohne Kapitalisierung und damit ohne Gewicht, die übrigen sind dadurch etwas zu hoch";
        return inOneCurrency(indexIsin, "Marktkapitalisierungen", capitalisations)
                .map(values -> IndexWeights.byCapitalisation(values, IndexWeights.Quality.ESTIMATED, source, null));
    }

    /** The amounts of the members in one currency; without a rate that is needed the note says so and the chart asks again. */
    private Optional<Map<String, Double>> inOneCurrency(String indexIsin, String what, Map<String, Money> amounts) {
        OneCurrency<String> common = OneCurrency.of(amounts, context.research().find(CurrencyRates.class).orElse(CurrencyRates.none()));
        rateMissing = !common.complete();
        if (rateMissing) {
            weightNotes.put(indexIsin, what + " in verschiedenen Währungen. " + common.missing());
            return Optional.empty();
        }
        Map<String, Double> values = new LinkedHashMap<>();
        common.amounts().forEach((member, amount) -> values.put(member, amount.doubleValue()));
        return Optional.of(values);
    }

    /** The currency a member's prices are in; the one of its home market when the listing does not say. */
    private String priceCurrency(String isin) {
        String listed = resolved.getOrDefault(isin, Optional.empty()).map(found -> found.listing().currency()).orElse("");
        HomeMarket market = homeOf(isin);
        return named(listed.isBlank() && market != null ? market.currency() : listed);
    }

    /** Amounts without a currency belong together as long as all of them lack one. */
    private static String named(String currency) {
        return currency == null || currency.isBlank() ? NO_CURRENCY : CurrencyUnit.of(currency).map(CurrencyUnit::code).orElse(currency);
    }

    @Override public String weightsNote(String indexIsin) {
        return weightNotes.getOrDefault(indexIsin, "");
    }

    @Override public boolean weightsPending() {
        return rateMissing || topUp != null && topUp.working();
    }

    // ── Member chart ───────────────────────────────────────────

    @Override public void openMember(MemberSeries member, ChartRange range, AggregationPeriod period) {
        context.worker().execute(() -> {
            Optional<Resolved> target;
            try {
                target = resolve(member.id());
            } catch (RuntimeException unavailable) {
                target = Optional.empty();
            }
            Optional<Resolved> found = target;
            Platform.runLater(() -> found.ifPresent(value -> workspace.execute(
                    WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.CHART, value.instrument(), value.listing()))
                    .thenAccept(result -> {
                        // The member's chart shows the same range and interval as the index.
                        if (result.ok() && result.reference() != null) workspace.execute(new WorkspaceCommand.ConfigureChart(
                                result.reference(), null, range, period, null, null));
                    })));
        });
    }

    @Override public void close() {
        service.close();
    }
}
