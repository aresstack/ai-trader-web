package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.IndexDirectory;
import com.aresstack.aitrader.application.briefing.ReportDays;
import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarItems;
import com.aresstack.aitrader.application.events.CalendarReader;
import com.aresstack.aitrader.application.events.CalendarScope;
import com.aresstack.aitrader.application.events.CalendarUpcomingEvents;
import com.aresstack.aitrader.application.events.CalendarUpkeep;
import com.aresstack.aitrader.application.events.EarningsHistory;
import com.aresstack.aitrader.application.events.EconomicTopics;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.events.GermanMoment;
import com.aresstack.aitrader.application.events.InstrumentLinks;
import com.aresstack.aitrader.application.events.OwnValue;
import com.aresstack.aitrader.application.events.PastFigures;
import com.aresstack.aitrader.application.events.ReportForecast;
import com.aresstack.aitrader.application.events.UpcomingEvents;
import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.sectors.StockSectors;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.MarketSession;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.workspace.DesktopContext;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What the calendar window, the warnings of other windows and the advisors share about dates; built once for the
 * program. The calendar knows dates only. This desk adds whose dates they are, what former reports did to a price
 * and what the leading markets did after an economic figure.
 */
final class EventDesk implements CalendarReader {
    /** So many former reports are read at a time; the largest of several hundred companies come first and the last after some hours. */
    private static final int HISTORIES = 40;
    /** Sources tell reports five weeks ahead; their guesses for the figures of a year are weeks too early. */
    private static final int GUESSED_DAYS = 75;
    /** Indexes whose members are large companies wherever a source gives no market capitalisation: DAX and Euro Stoxx 50. */
    private static final List<String> LEADING_INDEXES = List.of(LeadingMarkets.DAX_ISIN, "EU0009658145");

    /**
     * Where the parts come from; the demo mode and tests bring their own. Every function may block and may fail.
     *
     * @param tickers      US tickers of a security
     * @param isinOfTicker ISIN of a US ticker, empty when unknown
     * @param reportDays   official publication times; asked anew each time and may give null
     * @param figures      expectation and result of former quarters; the same
     * @param history      daily prices; the same
     * @param leading      daily prices of indexes and currency pairs
     * @param companies    the company behind an ISIN with the country it is run from
     */
    record Sources(Function<Instrument, Set<String>> tickers, Function<String, String> isinOfTicker, Supplier<ReportDays> reportDays,
                   Supplier<PastFigures> figures, Supplier<DailyHistory> history, LeadingMarkets.Bars leading, Function<String, Optional<Company>> companies) {
        /** With the companies the program ships with. */
        Sources(Function<Instrument, Set<String>> tickers, Function<String, String> isinOfTicker, Supplier<ReportDays> reportDays,
                Supplier<PastFigures> figures, Supplier<DailyHistory> history, LeadingMarkets.Bars leading) {
            this(tickers, isinOfTicker, reportDays, figures, history, leading, CalendarScope::shipped);
        }

        static Sources none() {
            return new Sources(instrument -> Set.of(), ticker -> "", () -> null, () -> null, () -> null, (isin, name, sessions) -> List.of());
        }
    }

    /**
     * A date another window wants the calendar to show; the entry is empty when only the day matters.
     *
     * @param item the date itself when the calendar may not have it, because the program estimated it for a security
     *             that is none of the user's; null otherwise
     */
    record Wanted(LocalDate day, String entryId, CalendarItem item) {
        Wanted(LocalDate day, String entryId) {
            this(day, entryId, null);
        }
    }

    private final DesktopContext context;
    private final EventCalendar calendar;
    private final Executor worker;
    private final Sources sources;
    private final DateLinks links;
    private final OwnValues ownValues;
    private final CompanyFinder companies;
    private final ReportForecast forecast;
    private final EarningsHistory history;
    private final CalendarUpcomingEvents upcoming;
    private final LeadingMarkets markets;
    private final CalendarUpkeep upkeep;
    private final CalendarScope scope;
    /** Indexes somebody asked the members of; the answer may come later than the question. */
    private final Set<String> indexes = ConcurrentHashMap.newKeySet();
    /** The sources have had their turn: a report nobody names by now has to be estimated. */
    private volatile boolean asked;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>(), connectionListeners = new CopyOnWriteArrayList<>();
    private final List<Runnable> wantedListeners = new CopyOnWriteArrayList<>();
    private Wanted wanted;
    private final AtomicBoolean looking = new AtomicBoolean();
    private final AtomicLong looks = new AtomicLong();
    private long answered;
    private volatile OwnValues.Own own = OwnValues.Own.NOTHING;
    /** ISIN and name of every member of a leading index. */
    private volatile Map<String, String> leading = Map.of();

    EventDesk(DesktopContext context, EventCalendar calendar, Executor worker, Sources sources) {
        this(context, calendar, worker, sources, ReportForecast.Store.none());
    }

    /** @param reportDays keeps over the end of the program when companies published results */
    EventDesk(DesktopContext context, EventCalendar calendar, Executor worker, Sources sources, ReportForecast.Store reportDays) {
        this.context = context;
        this.calendar = calendar;
        this.worker = worker;
        this.sources = sources;
        links = new DateLinks(() -> context.research().findOr(ProductLinks.class, ProductLinks.none()),
                new UsTickers(sources.tickers(), worker, calendar.clock()));
        companies = new CompanyFinder(context.overview(), this::own, sources.isinOfTicker(), calendar.clock());
        forecast = new ReportForecast(calendar, sources.reportDays(), reportDays, worker);
        history = new EarningsHistory(calendar, () -> forecast, sources.figures(), this::bars, worker, calendar.clock());
        upcoming = new CalendarUpcomingEvents(calendar, links, history, forecast);
        scope = new CalendarScope(new CalendarScope.Knowledge(sources.isinOfTicker(), isin -> context.research().find(StockSectors.class).flatMap(sectors -> sectors.find(isin)),
                sources.companies(), this::members, links));
        markets = new LeadingMarkets(sources.leading(), calendar.clock());
        upkeep = new CalendarUpkeep(calendar, worker,
                (delay, task) -> CompletableFuture.delayedExecutor(delay.toMillis(), TimeUnit.MILLISECONDS, Runnable::run).execute(task));
        upkeep.onChange(() -> {
            if (upkeep.busy()) return;
            asked = true;
            lookForReports();
        });
        calendar.setForecast(forecast::better);
        forecast.onChange(() -> {
            // The dates of the own values are other ones now, and so are the days of large companies in the calendar itself.
            calendar.groupsChanged();
            listeners.forEach(Runnable::run);
        });
        ownValues = new OwnValues(context, links, this::lookAtOwn);
        links.onChange(this::lookAtOwn);
        if (context.watchlists() != null) context.watchlists().observe(lists -> lookAtOwn());
        if (context.accountOverview() != null) context.accountOverview().portfolioProperty().addListener((observable, before, now) -> lookAtOwn());
        if (context.indices() != null) {
            context.indices().observe(event -> {
                if (!(event instanceof IndexDirectory.Event.CompositionUpdated updated)) return;
                later(() -> leading = leadingNow());
                if (indexes.contains(updated.composition().indexIsin().toUpperCase(Locale.ROOT))) listeners.forEach(Runnable::run);
            });
        }
        if (context.connection() != null) {
            context.connection().stateProperty().addListener((observable, before, now) -> {
                if (now == ConnectionController.State.CONNECTED) later(this::pricesCame);
                connectionListeners.forEach(Runnable::run);
            });
        }
        later(() -> leading = leadingNow());
        lookAtOwn();
    }

    /** After the login there are prices: what was read without them is read again. */
    private void pricesCame() {
        companies.again();
        markets.again();
        history.again();
    }

    /** Whether the broker can be asked for prices and securities right now. */
    boolean connected() {
        return context.connection() != null && context.connection().state() == ConnectionController.State.CONNECTED;
    }

    /** Called on the FX thread when the connection comes or goes. */
    AutoCloseable onConnection(Runnable listener) {
        connectionListeners.add(listener);
        return () -> connectionListeners.remove(listener);
    }

    /** Asks the calendar window for a date: the one on the screen, else the next that comes there. FX thread. */
    void want(Wanted date) {
        wanted = date;
        wantedListeners.forEach(Runnable::run);
    }

    /** The date asked for, once; null when there is none. FX thread. */
    Wanted takeWanted() {
        Wanted date = wanted;
        wanted = null;
        return date;
    }

    AutoCloseable onWanted(Runnable listener) {
        wantedListeners.add(listener);
        return () -> wantedListeners.remove(listener);
    }

    /** Depot, watchlists or what is known about a product changed; many such calls at a time are one look. */
    private void lookAtOwn() {
        if (!looking.compareAndSet(false, true)) return;
        later(() -> {
            looking.set(false);
            ownChanged();
        });
    }

    private void later(Runnable task) {
        try {
            worker.execute(task);
        } catch (RuntimeException rejected) {
            // The program is closing.
            looking.set(false);
        }
    }

    private void ownChanged() {
        long number = looks.incrementAndGet();
        OwnValues.Own fresh = ownValues.all();
        synchronized (this) {
            // Two changes at a time: the one that started later has seen both.
            if (number < answered) return;
            answered = number;
            if (fresh.equals(own)) return;
            own = fresh;
        }
        // Readers of the group "Offene Positionen" look again as well.
        calendar.groupsChanged();
        for (Runnable listener : listeners) listener.run();
        if (asked) lookForReports();
    }

    /** Reads how companies reported before where nobody has announced their next report: the own values, then the names many people look at. */
    private void lookForReports() {
        forecast.look(reporting(), Integer.MAX_VALUE);
        LocalDate today = today();
        forecast.look(items(calendar.entries(EventQuery.between(today, today.plusDays(GUESSED_DAYS)).ofKinds(Set.of(EventKind.EARNINGS_RELEASE)))).stream()
                .filter(item -> item.estimated() && item.size() != CalendarItem.Size.SMALL).sorted(CalendarItems.BY_IMPORTANCE).map(item -> item.entry().subject()).toList(), HISTORIES);
    }

    /** The companies behind the own values as far as they publish reports; never blocks. */
    private List<EventSubject> reporting() {
        return own().stream().map(OwnValue::instrument).filter(Objects::nonNull).filter(links::reports).map(links::company).filter(EventSubject::company).distinct().toList();
    }

    private Map<String, String> leadingNow() {
        if (context.indices() == null) return Map.of();
        Map<String, String> members = new LinkedHashMap<>();
        for (String index : LEADING_INDEXES) {
            context.indices().composition(index).ifPresent(composition ->
                    composition.members().forEach(member -> members.putIfAbsent(member.isin().toUpperCase(Locale.ROOT), member.name())));
        }
        return Collections.unmodifiableMap(members);
    }

    /** ISINs of the companies in an index; empty while only a few of many are known, which would say less than the countries they come from. */
    private Set<String> members(String index) {
        indexes.add(index);
        return context.indices() == null ? Set.of() : context.indices().composition(index).filter(composition -> !composition.fragment()).stream()
                .flatMap(composition -> composition.members().stream()).map(member -> member.isin().toUpperCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet());
    }

    /** Where each date belongs; the first question reads the lists of companies, so it belongs on a worker. */
    @Override public CalendarScope scope() {
        return scope;
    }

    /** ISIN and name of the members of leading indexes, in the order of the index lists; never blocks. */
    Map<String, String> leading() {
        return leading;
    }

    private List<DailyBar> bars(EventSubject subject, MarketSession market, int sessions) {
        DailyHistory prices = sources.history().get();
        if (prices == null) return List.of();
        String isin = isin(subject);
        if (isin.isEmpty()) return List.of();
        HomeMarket home = MarketSession.XETRA.zone().equals(market.zone()) ? HomeMarket.GERMANY : HomeMarket.US;
        return prices.series(isin, subject.display(), home, sessions).map(DailySeries::bars).orElse(List.of());
    }

    /** ISIN of a company the sources name by its ticker only; empty when nobody knows it. May ask the broker. */
    String isin(EventSubject subject) {
        String isin = subject.isin();
        if (isin.isEmpty()) isin = Optional.ofNullable(sources.isinOfTicker().apply(subject.symbol())).orElse("");
        return isin.isEmpty() ? companies.find(subject).map(Instrument::isin).orElse("") : isin;
    }

    DesktopContext context() {
        return context;
    }

    EventCalendar calendar() {
        return calendar;
    }

    Executor worker() {
        return worker;
    }

    InstrumentLinks links() {
        return links;
    }

    /** Securities the user holds or watches; never blocks. */
    @Override public List<OwnValue> own() {
        return own.values();
    }

    /** What of the user moves with the figures of a company, as long as they are ahead; never blocks. */
    List<OwnValues.Stake> stakes(CalendarItem report) {
        if (report.group() != CalendarItem.Group.REPORT || !report.moment().ahead(calendar.clock().instant())) return List.of();
        return ownValues.stakes(report.entries().stream().map(CalendarEntry::subject).toList());
    }

    /** ISINs, identifiers and tickers of everything in the depot. */
    Set<String> positionKeys() {
        return ownValues.positionKeys();
    }

    CompanyFinder companies() {
        return companies;
    }

    EarningsHistory history() {
        return history;
    }

    UpcomingEvents upcoming() {
        return upcoming;
    }

    LeadingMarkets markets() {
        return markets;
    }

    /** Reads the sources in the background; a window tells it which days it shows. */
    CalendarUpkeep upkeep() {
        return upkeep;
    }

    /** One item per date from the calendar's rows, with own values and large names marked. */
    List<CalendarItem> items(Collection<CalendarEntry> entries) {
        return new CalendarItems(EconomicTopics.standard(), own(), leading.keySet()).of(entries);
    }

    @Override public List<CalendarItem> between(LocalDate from, LocalDate to) {
        // An event late in New York or early in Tokyo is another day here: read one day wider, then sort out by the German day.
        List<CalendarItem> dates = items(calendar.entries(EventQuery.between(from.minusDays(1), to.plusDays(1))));
        return Stream.of(dates, own.ends(), expected()).flatMap(List::stream).filter(item -> !item.day().isBefore(from) && !item.day().isAfter(to))
                .sorted(CalendarItems.BY_TIME).toList();
    }

    /** The next reports of the own values that no source names, estimated from the former ones. */
    private List<CalendarItem> expected() {
        Map<String, CalendarEntry> reports = new LinkedHashMap<>();
        for (EventSubject company : reporting()) forecast.next(company).ifPresent(entry -> reports.putIfAbsent(entry.id(), entry));
        return reports.isEmpty() ? List.of() : items(reports.values());
    }

    /** The report to reckon with where no source names the next one of a company; never blocks. */
    Optional<CalendarEntry> expected(EventSubject company) {
        return forecast.next(company);
    }

    @Override public void readFirst(LocalDate from, LocalDate to) {
        // Dividends fill many pages a day, and nobody plans the day by them.
        upkeep.read(EventQuery.between(from, to).ofKinds(Set.of(EventKind.ECONOMIC_RELEASE, EventKind.EARNINGS_RELEASE)));
    }

    LocalDate today() {
        return LocalDate.now(calendar.clock().withZone(GermanMoment.ZONE));
    }

    /** Called on any thread when the own values changed, more is known about their next reports, or the members of an index came in. */
    AutoCloseable onOwnChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }
}
