package demo.ui.fx.chart;

import com.aresstack.aitrader.application.InstrumentMasterData;
import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.application.briefing.CompanyDirectory;
import com.aresstack.aitrader.application.briefing.SecurityForm;
import com.aresstack.aitrader.application.chart.ComparisonPartners;
import com.aresstack.aitrader.application.chart.ShortName;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.application.world.LeadIndexes;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentSearchResult;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.product.ProductKinds;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.world.LeadIndex;
import demo.ui.fx.BrokerInstruments;
import demo.ui.fx.InstrumentText;
import demo.ui.fx.workspace.DesktopContext;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The comparisons on the application's own sources: index and industry from the collected index members, what
 * is behind a warrant from {@link ProductLinks}, everything else from the broker's search. One instance per
 * application, so every security is looked up once and not once per chart.
 *
 * <p>A warrant is compared with what its underlying is compared with: the index of the share, not of the issuer.
 */
public final class DesktopComparisons implements ComparisonSource, AutoCloseable {
    /** How long the underlying of a product may take to be found; its page is read with an invisible browser. */
    private static final Duration PATIENCE = Duration.ofSeconds(45);
    /** After this time a security the broker did not know is asked for again. */
    private static final long FORGET_NANOS = TimeUnit.MINUTES.toNanos(10);
    /** Not every industry index has prices at the broker; so many are tried. */
    private static final int INDUSTRY_TRIES = 4;
    /** While no index is collected yet: the lead indexes of these countries. */
    private static final Set<String> MARKETS = Set.of("US", "DE", "FR", "GB", "CH", "JP");
    private static final String NO_PRODUCT = "Nur bei Optionsscheinen und anderen Derivaten";

    private record Resolved(Instrument instrument, List<Listing> listings) {
    }

    private record Answer(Optional<Resolved> resolved, long atNanos) {
    }

    /** What the question is really about: the share behind a warrant, else the charted security. */
    private record Subject(Instrument instrument, Listing venue, boolean product, String reason) {
    }

    private final DesktopContext context;
    private final List<LeadIndex> leads = LeadIndexes.bundled();
    private final Map<String, Answer> answers = new ConcurrentHashMap<>();
    private final AtomicReference<MarketMap> map = new AtomicReference<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final List<Subscription> sources = new ArrayList<>();

    private DesktopComparisons(DesktopContext context) {
        this.context = context;
        if (context.indices() != null) sources.add(context.indices().observe(event -> {
            if (event instanceof com.aresstack.aitrader.application.IndexDirectory.Event.CatalogUpdated
                    || event instanceof com.aresstack.aitrader.application.IndexDirectory.Event.CompositionUpdated) {
                map.set(null);
                changed();
            }
        }));
        context.research().find(ProductLinks.class).ifPresent(links -> sources.add(links.onChange(link -> changed())));
    }

    /** The instance of this application; created on first use and closed with the research services. */
    public static synchronized DesktopComparisons of(DesktopContext context) {
        return context.research().find(DesktopComparisons.class).orElseGet(() -> {
            DesktopComparisons created = new DesktopComparisons(context);
            context.research().provide(DesktopComparisons.class, created);
            return created;
        });
    }

    // ── What a subject stands for ──────────────────────────────

    @Override public Found find(String subject, Instrument charted, Listing listing) {
        if (!ComparisonSource.relative(subject)) return named(subject, charted, listing);
        Subject about = subject(charted);
        if (about.instrument() == null) return Found.none(about.reason());
        return switch (subject) {
            case UNDERLYING -> about.product() ? underlying(about) : Found.none(NO_PRODUCT);
            case INDEX -> index(about);
            case SECTOR -> industry(about);
            default -> Found.none("Diesen Vergleich gibt es nicht mehr.");
        };
    }

    private Subject subject(Instrument charted) {
        if (!product(charted)) return new Subject(charted, null, false, "");
        ProductLink link = products().await(charted, PATIENCE);
        if (link.known()) return new Subject(link.subject(), link.listing().orElse(null), true, "");
        return new Subject(null, null, true, link.state() == ProductLink.State.SEARCHING ? "Der Basiswert wird noch gesucht."
                : "Zu diesem Schein ist kein Basiswert bekannt.");
    }

    private ProductLinks products() {
        return context.research().findOr(ProductLinks.class, ProductLinks.none());
    }

    private boolean product(Instrument instrument) {
        return ProductKinds.derived(instrument) || SecurityForm.of(instrument) == SecurityForm.DERIVATIVE || products().find(instrument).product();
    }

    private Found underlying(Subject about) {
        String label = label(about.instrument());
        if (about.venue() != null) return Found.of(new Target(about.instrument(), about.venue(), label));
        return resolve(key(about.instrument())).flatMap(found -> at(found, null, true)).map(target -> Found.of(new Target(target.instrument(), target.listing(), label)))
                .orElseGet(() -> Found.none("Der Broker hat keinen Kurs für " + label + "."));
    }

    private Found index(Subject about) {
        Found unfit = unfit(about, "Index");
        if (unfit != null) return unfit;
        ComparisonPartners.Partner market = partners(about).market();
        if (market == null) return Found.none(about.instrument().isIndex() ? "Das ist selbst ein Leitindex." : "Zu diesem Wert ist kein Index bekannt.");
        return priced(market).map(Found::of).orElseGet(() -> Found.none("Der Broker hat keinen Kurs für den " + market.name() + "."));
    }

    private Found industry(Subject about) {
        Found unfit = unfit(about, "Branche");
        if (unfit != null) return unfit;
        List<ComparisonPartners.Partner> sectors = partners(about).sectors();
        for (ComparisonPartners.Partner sector : sectors.subList(0, Math.min(INDUSTRY_TRIES, sectors.size()))) {
            Optional<Target> target = priced(sector);
            if (target.isPresent()) return Found.of(target.get());
        }
        return Found.none(sectors.isEmpty() ? "Zu diesem Wert ist kein Branchenindex bekannt." : "Der Broker hat keine Kurse für die Branchenindizes dieses Werts.");
    }

    /** A fund carries the country it was founded in, a currency none at all: no index follows from either. */
    private static Found unfit(Subject about, String what) {
        return switch (SecurityForm.of(about.instrument())) {
            case FUND -> Found.none(what + " gibt es nur zu Aktien, nicht zu Fonds.");
            case OTHER, DERIVATIVE -> Found.none(what + " gibt es nur zu Aktien.");
            case STOCK, INDEX -> null;
        };
    }

    private ComparisonPartners partners(Subject about) {
        return ComparisonPartners.of(key(about.instrument()), marketMap(), CompanyDirectory.bundled(), leads);
    }

    private MarketMap marketMap() {
        MarketMap known = map.get();
        if (known != null) return known;
        if (context.indices() == null) return MarketMap.empty();
        MarketMap built = MarketMap.of(context.indices().catalog(), context.indices()::composition);
        map.set(built);
        return built;
    }

    private Optional<Target> priced(ComparisonPartners.Partner partner) {
        return resolve(partner.isin()).flatMap(found -> at(found, null, false))
                .map(target -> new Target(target.instrument(), target.listing(), partner.name()));
    }

    private Found named(String subject, Instrument charted, Listing listing) {
        if (subject.equalsIgnoreCase(key(charted))) return Found.none("Das ist der Wert im Chart selbst.");
        Optional<Resolved> found = resolve(subject);
        if (found.isEmpty()) return Found.none("Der Broker kennt dieses Wertpapier nicht.");
        return at(found.get(), listing, product(charted)).map(Found::of).orElseGet(() -> Found.none("Der Broker hat keinen Handelsplatz dafür."));
    }

    // ── Broker ─────────────────────────────────────────────────

    /** The broker's instrument and its venues, asked for once; a lost connection is thrown and not remembered. */
    private Optional<Resolved> resolve(String key) {
        Answer known = answers.get(key);
        if (known != null && (known.resolved().isPresent() || System.nanoTime() - known.atNanos() < FORGET_NANOS)) return known.resolved();
        Optional<Resolved> found = BrokerInstruments.byIsin(context.overview(), key)
                .map(instrument -> new Resolved(instrument, context.overview().listings(instrument)));
        answers.put(key, new Answer(found, System.nanoTime()));
        return found;
    }

    private Optional<Target> at(Resolved found, Listing charted, boolean product) {
        return venue(found.instrument(), found.listings(), charted, product, context.listingPreference())
                .map(listing -> new Target(found.instrument(), listing, label(found.instrument())));
    }

    /**
     * The venue whose prices say most beside this chart: the chart's own exchange, so both trade in the same
     * hours and the same currency; else the home market, where the share trades every minute. A warrant's own
     * exchange says nothing about shares, so beside a warrant it is always the home market.
     *
     * @param charted the chart's venue; null when it does not matter
     */
    static Optional<Listing> venue(Instrument other, List<Listing> listings, Listing charted, boolean product, ListingPreference preference) {
        if (!other.isIndex()) {
            if (charted != null && !product) {
                Optional<Listing> same = listings.stream().filter(candidate -> !candidate.exchangeId().isBlank()
                        && candidate.exchangeId().equalsIgnoreCase(charted.exchangeId())).findFirst();
                if (same.isPresent()) return same;
            }
            Optional<Listing> home = DesktopIndexContributions.homeListing(home(other), listings);
            if (home.isPresent()) return home;
        }
        return preference.choose(other, listings).or(() -> listings.stream().findFirst());
    }

    private static HomeMarket home(Instrument instrument) {
        String key = key(instrument);
        return key.startsWith("US") ? HomeMarket.US : key.startsWith("DE") ? HomeMarket.GERMANY : null;
    }

    private static String key(Instrument instrument) {
        if (instrument == null) return "";
        String isin = InstrumentMasterData.withIsinFromId(instrument).isin();
        return (isin.isBlank() ? instrument.id() : isin).strip().toUpperCase(Locale.ROOT);
    }

    // ── The list ───────────────────────────────────────────────

    @Override public List<Offer> natural(Instrument charted, Listing listing) {
        if (charted == null) return List.of();
        List<Offer> offers = new ArrayList<>();
        if (product(charted)) offers.add(offer(UNDERLYING, "Basiswert", charted, listing));
        offers.add(offer(INDEX, "Index", charted, listing));
        offers.add(offer(SECTOR, "Branche", charted, listing));
        return offers;
    }

    private Offer offer(String subject, String what, Instrument charted, Listing listing) {
        Found found = find(subject, charted, listing);
        return found.target() == null ? new Offer(subject, what, what, "", found.reason())
                : new Offer(subject, found.target().label(), found.target().label(), what, "");
    }

    @Override public List<Offer> indexes(Instrument charted) {
        String own = key(charted);
        IndexCatalog catalog = context.indices() == null ? IndexCatalog.empty() : context.indices().catalog();
        List<Offer> offers = new ArrayList<>();
        for (IndexUniverses.Definition definition : IndexUniverses.defaults()) {
            catalog.indexes().stream().filter(index -> index.name().equalsIgnoreCase(definition.index())).findFirst()
                    .ifPresent(index -> offers.add(new Offer(index.isin(), definition.label(), definition.label(), "", "")));
        }
        if (offers.isEmpty()) {
            for (LeadIndex lead : leads) if (MARKETS.contains(lead.countryCode())) offers.add(new Offer(lead.isin(), lead.name(), lead.name(), "", ""));
        }
        offers.removeIf(offer -> offer.subject().equalsIgnoreCase(own));
        return offers;
    }

    @Override public Hits search(String text) {
        InstrumentSearchResult result = context.overview().findInstruments(text.strip());
        List<Offer> offers = new ArrayList<>();
        Set<String> subjects = new HashSet<>();
        for (Instrument hit : result.instruments()) {
            String subject = key(hit);
            if (subject.isEmpty() || !subjects.add(subject)) continue;
            String detail = Stream.of(hit.type(), hit.wkn()).filter(value -> !value.isBlank()).collect(Collectors.joining(" · "));
            offers.add(new Offer(subject, context.overview().commonName(hit), label(hit), detail, ""));
        }
        return new Hits(offers, InstrumentText.hitNote(result));
    }

    /** Short, and by the name people know it by: "DAX", not "GERMANY DAX(TR)". */
    private String label(Instrument instrument) {
        String name = ShortName.of(context.overview().commonName(instrument));
        return name.isEmpty() ? ShortName.of(instrument) : name;
    }

    // ── Changes ────────────────────────────────────────────────

    @Override public Subscription onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    private void changed() {
        for (Runnable listener : listeners) listener.run();
    }

    @Override public void close() {
        sources.forEach(Subscription::close);
        listeners.clear();
    }
}
