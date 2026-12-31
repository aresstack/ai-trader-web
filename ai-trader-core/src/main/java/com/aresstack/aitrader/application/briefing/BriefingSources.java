package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.briefing.BriefingFacts.Compared;
import com.aresstack.aitrader.application.briefing.BriefingFacts.Neighbour;
import com.aresstack.aitrader.application.briefing.BriefingFacts.Neighbourhood;
import com.aresstack.aitrader.application.briefing.StockBriefings.Answer;
import com.aresstack.aitrader.application.briefing.StockBriefings.Source;
import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EarningsRecord;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.application.events.UpcomingEvents;
import com.aresstack.aitrader.application.fundamentals.CompanyFigures;
import com.aresstack.aitrader.application.insider.InsiderTrades;
import com.aresstack.aitrader.application.news.CombinedNews;
import com.aresstack.aitrader.application.news.NewsSourceState;
import com.aresstack.aitrader.application.news.SymbolLookup;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.etf.EtfMasterDataPort;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.insider.InsiderRecord;
import com.aresstack.aitrader.domain.research.etf.EtfMasterFacts;
import com.aresstack.aitrader.domain.world.LeadIndex;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Where the parts of a page come from: the services the application has anyway, each asked for its share. A
 * service that is not installed leaves its part empty and the rest of the page as it is.
 */
public final class BriefingSources {
    /** Keeps the ranked headlines of a security between sessions, so its page has something to read at once. */
    public interface Headlines {
        List<NewsRanking.Ranked> load(String key);

        void save(String key, List<NewsRanking.Ranked> headlines);

        static Headlines forgetful() {
            return new Headlines() {
                @Override public List<NewsRanking.Ranked> load(String key) {
                    return List.of();
                }

                @Override public void save(String key, List<NewsRanking.Ranked> headlines) {
                }
            };
        }
    }

    /** Daily prices the figures over five years and a valuation against the last years need, and those a comparison of the last weeks needs. */
    private static final int YEARS = 1_520, YEAR = 300;
    private static final int HEADLINES = 24;
    private static final Duration NEWS_WINDOW = Duration.ofDays(21);
    /** One list of the broker's headlines serves every page read within this time. */
    private static final Duration SHARED_LIST = Duration.ofSeconds(60);
    /** Company figures of others only serve a comparison; they are read again rarely. */
    private static final Duration PEER_FIGURES = Duration.ofDays(30), PEER_AGAIN = Duration.ofHours(12);
    /** Members of an index small enough to read each one's prices for the page. */
    private static final int SMALL_INDEX = 60;
    private static final int PUBLISH_EVERY = 6;
    private static final Set<SecurityForm> COMPANIES = EnumSet.of(SecurityForm.STOCK, SecurityForm.DERIVATIVE);

    private final Clock clock;
    private final MarketOverview overview;
    private final LiveNews feed;
    private final SecurityInformation information;
    private final Supplier<MarketMap> map;
    private final CompanyDirectory directory;
    private final Collection<LeadIndex> leads;
    private final ResearchServices services;
    private final Headlines headlines;
    private final Function<Instrument, ProductState> products;
    private final Map<String, Instant> askedForPeers = new ConcurrentHashMap<>();
    private List<NewsHeadline> sharedList;
    private NewsSourceState sharedState;
    private Instant sharedAt;

    /**
     * @param feed        the broker's headlines; null without them
     * @param information company figures and ratings; null without them
     * @param map         the collected index members
     * @param leads       lead index per country
     * @param products    reads how a derivative stands, null when it cannot; blocking
     */
    public BriefingSources(Clock clock, MarketOverview overview, LiveNews feed, SecurityInformation information, Supplier<MarketMap> map,
                           CompanyDirectory directory, Collection<LeadIndex> leads, ResearchServices services, Headlines headlines,
                           Function<Instrument, ProductState> products) {
        this.clock = clock;
        this.overview = overview;
        this.feed = feed;
        this.information = information;
        this.map = map;
        this.directory = directory;
        this.leads = List.copyOf(leads);
        this.services = services;
        this.headlines = headlines;
        this.products = products;
    }

    /** Tells the loader every source, and passes on what other windows read meanwhile. */
    public void connect(StockBriefings briefings) {
        briefings.source(BriefingFacts.PRODUCT, StockBriefings.FIRST, Duration.ofMinutes(1), EnumSet.of(SecurityForm.DERIVATIVE), asked(subject -> products.apply(subject.instrument())));
        briefings.source(BriefingFacts.PRICES, StockBriefings.FIRST, Duration.ofMinutes(5), EnumSet.allOf(SecurityForm.class), new Prices());
        briefings.source(BriefingFacts.COMPANY, StockBriefings.FIRST, Duration.ofMinutes(10), COMPANIES, new Company());
        briefings.source(BriefingFacts.NEWS, StockBriefings.FIRST, Duration.ofMinutes(3), EnumSet.allOf(SecurityForm.class), new News());
        briefings.source(BriefingFacts.CALENDAR, StockBriefings.FIRST, Duration.ofMinutes(10), EnumSet.of(SecurityForm.STOCK, SecurityForm.DERIVATIVE, SecurityForm.INDEX), new Calendar());
        briefings.source(BriefingFacts.MEMBERS, StockBriefings.FIRST, Duration.ofMinutes(5), EnumSet.of(SecurityForm.INDEX), new Members());
        briefings.source(BriefingFacts.FUND, StockBriefings.FIRST, Duration.ofHours(12), EnumSet.of(SecurityForm.FUND), asked(this::fund));
        briefings.source(BriefingFacts.MARKET, StockBriefings.SOON, Duration.ofMinutes(5), COMPANIES, new Market());
        briefings.source(BriefingFacts.ANALYSTS, StockBriefings.SOON, Duration.ofMinutes(10), COMPANIES, new Analysts());
        briefings.source(BriefingFacts.REPORTS, StockBriefings.SOON, Duration.ofHours(1), COMPANIES, new Reports());
        briefings.source(BriefingFacts.INSIDERS, StockBriefings.LATER, Duration.ofMinutes(20), COMPANIES, new Insiders());
        briefings.source(BriefingFacts.WORLD, StockBriefings.LATER, Duration.ofMinutes(10), COMPANIES, new World());
        briefings.source(BriefingFacts.PEERS, StockBriefings.LAST, Duration.ofMinutes(5), COMPANIES, new Peers());
        if (information != null) information.observe(event -> {
            if (event instanceof SecurityInformation.Event.FundamentalsUpdated updated) {
                briefings.changed(BriefingFacts.COMPANY, subject -> isin(subject).equalsIgnoreCase(updated.snapshot().isin()));
            } else if (event instanceof SecurityInformation.Event.AnalystsUpdated updated) {
                briefings.changed(BriefingFacts.ANALYSTS, subject -> isin(subject).equalsIgnoreCase(updated.snapshot().isin()));
            }
        });
        Runnable dates = () -> {
            briefings.changed(BriefingFacts.CALENDAR, subject -> true);
            briefings.changed(BriefingFacts.REPORTS, subject -> true);
        };
        services.find(UpcomingEvents.class).ifPresentOrElse(upcoming -> upcoming.onChange(dates),
                () -> services.find(EventCalendar.class).ifPresent(calendar -> calendar.onChange(changes -> dates.run())));
    }

    /** What a security is looked at next to. */
    public Surroundings surroundings(Subject subject) {
        return Surroundings.of(isin(subject), map.get(), directory, leads);
    }

    private static String isin(Subject subject) {
        return subject.company() == null ? "" : subject.company().isin().strip();
    }

    /** A source without anything kept on this computer. */
    private static <T> Source<T> asked(Function<Subject, T> read) {
        return new Source<>() {
            @Override public T stored(Subject subject) {
                return null;
            }

            @Override public void read(Subject subject, Answer<T> answer) {
                answer.found(read.apply(subject));
            }
        };
    }

    private Optional<DailyHistory> history() {
        return services.find(DailyHistory.class);
    }

    private Optional<DailySeries> stored(String isin, HomeMarket market) {
        return isin.isEmpty() ? Optional.empty() : history().flatMap(history -> history.stored(isin, market)).filter(series -> !series.bars().isEmpty());
    }

    // ── Prices ────────────────────────────────────────────────

    private final class Prices implements Source<DailySeries> {
        @Override public DailySeries stored(Subject subject) {
            return BriefingSources.this.stored(isin(subject), subject.home()).orElse(null);
        }

        @Override public void read(Subject subject, Answer<DailySeries> answer) {
            Instrument company = subject.company();
            DailySeries series = company.isin().isBlank() ? null : history()
                    .flatMap(history -> history.series(isin(subject), company.name(), subject.home(), YEARS)).orElse(null);
            if (series == null || series.bars().isEmpty()) series = atListing(subject);
            if (series != null) answer.found(series);
        }
    }

    /** Daily prices of the listing the user looks at, for a security no ISIN leads to, e.g. an exchange rate. */
    private DailySeries atListing(Subject subject) {
        Instrument company = subject.company();
        List<Listing> listings = subject.listing() != null && company == subject.instrument() ? List.of(subject.listing()) : overview.listings(company);
        if (listings.isEmpty()) return null;
        Listing listing = subject.home().choose(listings).orElse(listings.getFirst());
        LocalDate from = LocalDate.now(clock.withZone(subject.home().zone())).minusYears(5).minusMonths(1);
        List<DailyBar> bars = new ArrayList<>();
        overview.history(listing, new HistoryRequest(from, AggregationPeriod.ONE_DAY)).candles().forEach(candle -> {
            if (candle.time() == null || candle.close() == null || candle.close().signum() <= 0) return;
            bars.add(new DailyBar(candle.time().atZone(Subject.INDEXES.zone()).toLocalDate(), candle.open(), candle.high(), candle.low(), candle.close(), candle.volume()));
        });
        if (bars.isEmpty()) return null;
        return new DailySeries(company.isin(), company.id(), company.symbol(), company.name(), company.wkn(), listing,
                subject.home().choose(listings).isPresent(), from, bars, clock.instant());
    }

    private final class Market implements Source<Compared> {
        @Override public Compared stored(Subject subject) {
            Surroundings.Benchmark index = benchmark(subject);
            return index == null ? null : BriefingSources.this.stored(index.isin(), Subject.INDEXES).map(series -> new Compared(index.isin(), index.name(), series)).orElse(null);
        }

        @Override public void read(Subject subject, Answer<Compared> answer) {
            Surroundings.Benchmark index = benchmark(subject);
            if (index == null) return;
            history().flatMap(history -> history.series(index.isin(), index.name(), Subject.INDEXES, YEARS)).filter(series -> !series.bars().isEmpty())
                    .ifPresent(series -> answer.found(new Compared(index.isin(), index.name(), series)));
        }

        private Surroundings.Benchmark benchmark(Subject subject) {
            Surroundings.Benchmark index = surroundings(subject).market();
            return index == null || index.isin().equalsIgnoreCase(isin(subject)) ? null : index;
        }
    }

    // ── Company ───────────────────────────────────────────────

    private final class Company implements Source<List<SecurityFundamentals>> {
        @Override public List<SecurityFundamentals> stored(Subject subject) {
            if (information == null || isin(subject).isEmpty()) return null;
            List<SecurityFundamentals> snapshots = information.fundamentalsHistory(isin(subject)).stream().filter(SecurityFundamentals::available).toList();
            return snapshots.isEmpty() ? null : snapshots;
        }

        @Override public void read(Subject subject, Answer<List<SecurityFundamentals>> answer) {
            if (information == null || isin(subject).isEmpty()) return;
            information.ensureFundamentals(isin(subject));
            List<SecurityFundamentals> snapshots = stored(subject);
            if (snapshots != null) {
                answer.found(snapshots);
                return;
            }
            switch (information.fundamentals(isin(subject)).map(SecurityFundamentals::availability).orElse(DataAvailability.AVAILABLE)) {
                case LOGIN_REQUIRED -> throw new IllegalStateException("Geschäftszahlen zeigt comdirect nur nach der Anmeldung.");
                case ERROR -> throw new IllegalStateException("Die Geschäftszahlen ließen sich gerade nicht lesen.");
                case AVAILABLE, UNAVAILABLE -> { }
            }
        }
    }

    private final class Analysts implements Source<AnalystOpinions> {
        @Override public AnalystOpinions stored(Subject subject) {
            return information == null || isin(subject).isEmpty() ? null : information.analysts(isin(subject)).filter(AnalystOpinions::available).orElse(null);
        }

        @Override public void read(Subject subject, Answer<AnalystOpinions> answer) {
            if (information == null || isin(subject).isEmpty()) return;
            information.ensureAnalysts(isin(subject));
            AnalystOpinions opinions = stored(subject);
            if (opinions != null) {
                answer.found(opinions);
                return;
            }
            switch (information.analysts(isin(subject)).map(AnalystOpinions::availability).orElse(DataAvailability.AVAILABLE)) {
                case LOGIN_REQUIRED -> throw new IllegalStateException("Analysten zeigt comdirect nur nach der Anmeldung.");
                case ERROR -> throw new IllegalStateException("Die Bewertungen der Analysten ließen sich gerade nicht lesen.");
                case AVAILABLE, UNAVAILABLE -> { }
            }
        }
    }

    // ── News and dates ────────────────────────────────────────

    private final class News implements Source<List<NewsRanking.Ranked>> {
        @Override public List<NewsRanking.Ranked> stored(Subject subject) {
            List<NewsRanking.Ranked> kept = headlines.load(Subject.key(subject.company()));
            return kept.isEmpty() ? null : kept;
        }

        @Override public void read(Subject subject, Answer<List<NewsRanking.Ranked>> answer) {
            CombinedNews combined = services.find(CombinedNews.class).orElse(null);
            if (combined == null) return;
            Instrument company = subject.company();
            Instant now = clock.instant();
            List<NewsHeadline> broker;
            NewsSourceState state;
            synchronized (headlines) {
                if (sharedAt == null || Duration.between(sharedAt, now).compareTo(SHARED_LIST) >= 0) readBroker(now);
                broker = sharedList;
                state = sharedState;
            }
            CombinedNews.Result result = combined.combine(broker, state, company);
            List<NewsRanking.Ranked> ranked = NewsRanking.of(result.entries(), company.id(), company.name(), now).stream()
                    .filter(item -> item.time().isAfter(now.minus(NEWS_WINDOW))).limit(HEADLINES).toList();
            // An empty list while no source answered is no news about the company.
            boolean silent = state.status() == NewsSourceState.Status.FAILED && ranked.isEmpty();
            if (silent) throw new IllegalStateException(state.message().isBlank() ? "Nachrichten sind gerade nicht erreichbar." : state.message());
            answer.found(ranked);
            if (!ranked.isEmpty()) headlines.save(Subject.key(company), ranked);
        }
    }

    private void readBroker(Instant now) {
        try {
            sharedList = feed == null ? List.of() : feed.load(now.minus(NEWS_WINDOW));
            sharedState = feed == null ? NewsSourceState.off("") : NewsSourceState.ok(now);
            sharedAt = now;
        } catch (RuntimeException failure) {
            sharedList = List.of();
            sharedState = NewsSourceState.failed(failure.getMessage() == null ? "" : failure.getMessage());
            sharedAt = null;
        }
    }

    private Optional<String> symbol(Instrument company) {
        return services.find(SymbolLookup.class).map(lookup -> lookup.symbolOf(company)).filter(SymbolMatch::known).map(SymbolMatch::symbol);
    }

    private final class Calendar implements Source<List<CalendarEntry>> {
        @Override public List<CalendarEntry> stored(Subject subject) {
            EventCalendar calendar = services.find(EventCalendar.class).orElse(null);
            if (calendar == null) return null;
            LocalDate today = LocalDate.now(clock.withZone(subject.home().zone()));
            if (subject.form() == SecurityForm.INDEX) return agenda(calendar, subject, today);
            Set<String> names = new HashSet<>();
            if (!isin(subject).isEmpty()) names.add(isin(subject));
            symbol(subject.company()).ifPresent(names::add);
            if (names.isEmpty()) return null;
            List<CalendarEntry> found = calendar.entries(EventQuery.between(today.minusDays(900), today.plusDays(420)).forSubjects(names));
            // The next report is the one the calendar names everywhere else, also where it is only an estimate and stands in no list.
            return services.find(UpcomingEvents.class).flatMap(dates -> dates.nextReport(subject.company())).flatMap(UpcomingEvent::entry)
                    .filter(next -> found.stream().noneMatch(entry -> entry.id().equals(next.id())))
                    .map(next -> Stream.concat(found.stream(), Stream.of(next)).toList()).orElse(found);
        }

        @Override public void read(Subject subject, Answer<List<CalendarEntry>> answer) {
            answer.found(stored(subject));
        }

        /** The next two weeks of an index: its members' reports and what its country publishes and decides. */
        private List<CalendarEntry> agenda(EventCalendar calendar, Subject subject, LocalDate today) {
            Set<String> names = new HashSet<>();
            composition(subject).map(IndexComposition::members).orElse(List.of()).stream().limit(SMALL_INDEX).forEach(member -> {
                names.add(member.isin());
                symbol(new Instrument(member.isin(), "", member.name(), "", member.isin(), "", null, List.of(), "", "")).ifPresent(names::add);
            });
            EventQuery soon = EventQuery.between(today, today.plusDays(14));
            List<CalendarEntry> found = new ArrayList<>(names.isEmpty() ? List.of() : calendar.entries(soon.ofKinds(EnumSet.of(EventKind.EARNINGS_RELEASE)).forSubjects(names)));
            String country = isin(subject).length() < 2 ? "" : isin(subject).substring(0, 2);
            if (country.equals("XC")) country = "US";
            Set<String> places = country.equals("US") ? Set.of("US") : Set.of(country, "EU", "XM", "EA", "EUR");
            found.addAll(calendar.entries(soon.ofKinds(EnumSet.of(EventKind.ECONOMIC_RELEASE, EventKind.CENTRAL_BANK, EventKind.POLITICS)).forSubjects(places)));
            found.sort(Comparator.comparing(entry -> entry.timing().date()));
            return found;
        }
    }

    /** The running events of the world, read once for every window and seen from this company. */
    private final class World implements Source<WorldAround> {
        @Override public WorldAround stored(Subject subject) {
            return services.find(WorldAround.Source.class).flatMap(world -> world.known(subject.company())).orElse(null);
        }

        @Override public void read(Subject subject, Answer<WorldAround> answer) {
            services.find(WorldAround.Source.class).flatMap(world -> world.read(subject.company())).ifPresent(answer::found);
        }
    }

    /** The calendar gathers former reports from the official directory, a data provider and its own past, once for the whole program. */
    private final class Reports implements Source<EarningsRecord> {
        @Override public EarningsRecord stored(Subject subject) {
            return services.find(UpcomingEvents.class).flatMap(dates -> dates.history(subject.company())).orElse(null);
        }

        @Override public void read(Subject subject, Answer<EarningsRecord> answer) {
            services.find(UpcomingEvents.class).flatMap(dates -> dates.readHistory(subject.company())).ifPresent(answer::found);
        }
    }

    private final class Insiders implements Source<List<InsiderRecord>> {
        @Override public List<InsiderRecord> stored(Subject subject) {
            return services.find(InsiderTrades.class).flatMap(trades -> trades.known(subject.company())).map(result -> result.ledger().records()).orElse(null);
        }

        @Override public void read(Subject subject, Answer<List<InsiderRecord>> answer) {
            InsiderTrades trades = services.find(InsiderTrades.class).orElse(null);
            if (trades == null || !trades.symbolOf(subject.company()).known()) return;
            InsiderTrades.Result result = trades.load(subject.company(), false);
            List<InsiderRecord> records = result.ledger().records();
            if (records.isEmpty() && result.state().status() != NewsSourceState.Status.OK) {
                throw new IllegalStateException(result.state().message().isBlank() ? "Insidergeschäfte sind gerade nicht erreichbar." : result.state().message());
            }
            answer.found(records);
        }
    }

    // ── Similar companies ─────────────────────────────────────

    private final class Peers implements Source<Neighbourhood> {
        @Override public Neighbourhood stored(Subject subject) {
            Surroundings around = surroundings(subject);
            if (around.peers().isEmpty()) return around.industry().isEmpty() ? null : new Neighbourhood(around.industry(), List.of());
            MarketMap companies = map.get();
            return new Neighbourhood(around.industry(), around.peers().stream().map(peer -> new Neighbour(peer.isin(), peer.name(),
                    BriefingSources.this.stored(peer.isin(), Subject.home(peer.isin(), companies)).map(series -> series.newest(YEAR)).orElse(null), figures(peer.isin()))).toList());
        }

        @Override public void read(Subject subject, Answer<Neighbourhood> answer) {
            Neighbourhood known = stored(subject);
            if (known == null) return;
            answer.found(known);
            List<Neighbour> neighbours = new ArrayList<>(known.neighbours());
            MarketMap companies = map.get();
            for (int i = 0; i < neighbours.size() && answer.wanted(); i++) {
                Neighbour peer = neighbours.get(i);
                try {
                    DailySeries series = history().flatMap(history -> history.series(peer.isin(), peer.name(), Subject.home(peer.isin(), companies), YEAR)).orElse(peer.series());
                    if (series == peer.series()) continue;
                    neighbours.set(i, new Neighbour(peer.isin(), peer.name(), series, peer.figures()));
                    answer.found(new Neighbourhood(known.industry(), neighbours));
                } catch (RuntimeException unreachable) {
                    // The others may still answer; this one keeps its stored prices.
                }
            }
            for (int i = 0; i < neighbours.size() && answer.wanted(); i++) {
                Neighbour peer = neighbours.get(i);
                if (!wantsFigures(peer.isin())) continue;
                try {
                    information.refreshFundamentals(peer.isin());
                    neighbours.set(i, new Neighbour(peer.isin(), peer.name(), peer.series(), figures(peer.isin())));
                    answer.found(new Neighbourhood(known.industry(), neighbours));
                } catch (RuntimeException unreadable) {
                    // Without its figures a company is listed without a valuation.
                }
            }
        }

        private CompanyFigures figures(String isin) {
            if (information == null) return null;
            CompanyFigures figures = CompanyFigures.of(information.fundamentalsHistory(isin));
            return figures.isEmpty() ? null : figures;
        }

        private boolean wantsFigures(String isin) {
            if (information == null || !information.fundamentalsStale(isin)) return false;
            Instant now = clock.instant();
            boolean recent = information.fundamentals(isin).filter(SecurityFundamentals::available)
                    .filter(snapshot -> snapshot.collectedAt().plus(PEER_FIGURES).isAfter(now)).isPresent();
            Instant asked = askedForPeers.get(isin);
            if (recent || asked != null && asked.plus(PEER_AGAIN).isAfter(now)) return false;
            askedForPeers.put(isin, now);
            return true;
        }
    }

    // ── Index and fund ────────────────────────────────────────

    private Optional<IndexComposition> composition(Subject subject) {
        return map.get().index(isin(subject)).flatMap(MarketMap.IndexEntry::members);
    }

    private final class Members implements Source<IndexPulse> {
        @Override public IndexPulse stored(Subject subject) {
            MarketMap companies = map.get();
            return composition(subject).map(members -> pulse(members, companies)).orElse(null);
        }

        private IndexPulse pulse(IndexComposition members, MarketMap companies) {
            return IndexPulse.of(members, member -> BriefingSources.this.stored(member.isin(), Subject.home(member.isin(), companies)).map(series -> series.newest(10)), directory);
        }

        @Override public void read(Subject subject, Answer<IndexPulse> answer) {
            IndexComposition members = composition(subject).orElse(null);
            if (members == null) return;
            MarketMap companies = map.get();
            // The members of the large indexes are read by the shared upkeep of prices; asking for hundreds here would hold up everything else.
            if (members.members().size() <= SMALL_INDEX) {
                int read = 0;
                for (IndexMember member : members.members()) {
                    if (!answer.wanted()) return;
                    try {
                        history().ifPresent(history -> history.series(member.isin(), member.name(), Subject.home(member.isin(), companies), YEAR));
                    } catch (RuntimeException unreachable) {
                        // The next member may still answer.
                    }
                    if (++read % PUBLISH_EVERY == 0) answer.found(pulse(members, companies));
                }
            }
            answer.found(pulse(members, companies));
        }
    }

    private EtfMasterFacts fund(Subject subject) {
        EtfMasterDataPort funds = services.find(EtfMasterDataPort.class).orElse(null);
        if (funds == null || !funds.available() || isin(subject).isEmpty()) return null;
        EtfMasterDataPort.Batch batch = funds.read(List.of(isin(subject)));
        EtfMasterFacts facts = batch.facts().get(isin(subject));
        String failure = batch.failures().get(isin(subject));
        if (facts == null && failure != null) throw new IllegalStateException(failure);
        return facts;
    }

    /** For tests and tools: hears nothing, only asks. */
    static <T> void readOnce(Source<T> source, Subject subject, Consumer<T> found) {
        source.read(subject, new Answer<>() {
            @Override public void found(T value) {
                found.accept(value);
            }

            @Override public boolean wanted() {
                return true;
            }
        });
    }
}
