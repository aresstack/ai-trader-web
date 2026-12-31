package demo.ui.fx.research.events;

import com.aresstack.aitrader.adapter.comdirect.events.ComdirectCalendar;
import com.aresstack.aitrader.adapter.comdirect.informer.InformerPages;
import com.aresstack.aitrader.adapter.demo.app.DemoEventCalendar;
import com.aresstack.aitrader.adapter.feeds.events.DestatisCalendar;
import com.aresstack.aitrader.adapter.finviz.calendar.FinvizCalendar;
import com.aresstack.aitrader.adapter.sec.SecCompanies;
import com.aresstack.aitrader.application.briefing.ReportDays;
import com.aresstack.aitrader.application.events.CalendarReader;
import com.aresstack.aitrader.application.events.EarningsHistory;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventCalendarSource;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.events.EventWatch;
import com.aresstack.aitrader.application.events.ExpiryDays;
import com.aresstack.aitrader.application.events.OwnValue;
import com.aresstack.aitrader.application.events.PastFigures;
import com.aresstack.aitrader.application.events.SourceState;
import com.aresstack.aitrader.application.events.UpcomingEvents;
import com.aresstack.aitrader.application.news.SymbolLookup;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.screener.Screeners;
import com.aresstack.aitrader.application.sources.DataSource;
import com.aresstack.aitrader.application.sources.DataSources;
import com.aresstack.aitrader.application.sources.Watched;
import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Isin;
import com.aresstack.aitrader.domain.MarketScope;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.news.MarketIntel;
import demo.ui.fx.research.sources.SourceCatalog;
import javafx.beans.value.ObservableValue;
import javafx.collections.ObservableMap;
import javafx.scene.Node;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Entry point of the feature "S8: Ereigniskalender mit Berichtsterminen". The application calls {@link #install} once at
 * start; the feature provides its services through {@code setup.services()} and registers its
 * panels and briefing sections through {@code setup.views()}. Only the body changes, never the
 * signature. A failure in here is reported and leaves every other feature running.
 *
 * <p>Provides {@link EventCalendar} (every feature records its dated events there and reads report
 * dates from it), {@link CalendarReader} (the same as a person reads it, own securities marked), {@link EventWatch}
 * (holding periods checked against the calendar), {@link UpcomingEvents} (what happens to a security before a given
 * day), {@link EarningsHistory} (what former reports did to its price) and {@link EventViews} (the warning before a
 * purchase, and the calendar opened at one date).
 */
public final class EventsFeature {
    /** Name of the group of everything in the depot, for readers that filter the calendar by it. */
    public static final String POSITIONS = "Offene Positionen";
    /** The folder and market under which all features keep the closes of the leading indexes. */
    private static final HomeMarket INDEXES = new HomeMarket("index", "Leitindizes", "", List.of(), List.of(), ZoneId.of("Europe/Berlin"));

    private EventsFeature() {
    }

    /** Adds a source to the calendar and to the list of the program's data sources, where it says whether it delivers. */
    private static void known(ResearchSetup setup, EventCalendar calendar, DataSource source, EventCalendarSource port) {
        DataSources told = setup.services().find(DataSources.class).orElse(null);
        if (told == null) {
            calendar.addSource(port);
            return;
        }
        calendar.addSource(Watched.calendar(told, source.id(), port));
        // The calendar knows from earlier runs when a source last answered.
        calendar.sourceState(port.name()).map(SourceState::lastSuccess).ifPresent(at -> told.deliveredBefore(source.id(), at));
        told.add(source, null, () -> {
            LocalDate today = LocalDate.now(calendar.clock().withZone(ZoneId.systemDefault()));
            calendar.refresh(EventQuery.between(today, today.plusDays(14)), port.name()::equals);
        });
    }

    public static void install(ResearchSetup setup) {
        EventCalendar calendar = EventCalendarHome.install(setup.folder("events").resolve("calendar.json"), setup.environment().clock());
        setup.services().provide(EventCalendar.class, calendar);
        setup.services().provide(EventWatch.class, EventCalendarHome.watch());
        boolean demo = "demo".equals(System.getProperty("aitrader.events"));
        EventDesk desk = new EventDesk(setup.context(), calendar, setup.environment().worker(), demo ? DemoEvents.sources(setup) : sources(setup),
                new ReportDaysFile(setup.folder("events").resolve("report-days.properties")));
        setup.services().provide(CalendarReader.class, desk);
        setup.services().provide(UpcomingEvents.class, desk.upcoming());
        setup.services().provide(EarningsHistory.class, desk.history());
        setup.services().provide(EventViews.class, new EventViews(desk));
        // Sources such as Finviz name US tickers only, readers ask by ISIN: what the desk knows bridges the two.
        calendar.setTickerOfIsin(isin -> desk.links().of(new Instrument(isin, "", "", "", isin, "", null, List.of())).keys().stream()
                .filter(key -> !key.equalsIgnoreCase(isin)).findFirst());
        EventCalendarHome.watch().setForecast(desk::expected);
        // A position counts by its own identifier and by its underlying: a certificate on a share shows the share's report.
        calendar.registerGroup(POSITIONS, desk::positionKeys);
        // Known from the exchanges' own calendars, so they are there without any provider.
        calendar.addSource(new ExpiryDays(VenueCalendars.newYork(), VenueCalendars.of("ETR"), calendar.clock()));
        // Synthetic events for UI work; never mixed into a normal start.
        if (demo) {
            calendar.addSource(new DemoEventCalendar(calendar.clock()));
        } else {
            boolean finviz = !"off".equals(System.getProperty("aitrader.events.finviz"));
            if (finviz) {
                // Report dates, ex-days and US economic releases from the public calendar pages, read sparingly.
                known(setup, calendar, SourceCatalog.FINVIZ_CALENDAR, new FinvizCalendar(
                        calendar.clock(), setup.folder("events").resolve("finviz-fetches.properties")));
            }
            if (!"off".equals(System.getProperty("aitrader.events.comdirect"))) {
                // What German companies announce, every date of the own values, economic figures and holidays; US reports and figures only when Finviz is off.
                known(setup, calendar, SourceCatalog.COMDIRECT_CALENDAR, new ComdirectCalendar(InformerPages.of(setup.services(), calendar.clock()),
                        calendar.clock(), setup.folder("events").resolve("comdirect-fetches.properties"), !finviz, () -> companies(desk)));
            }
            if (!"off".equals(System.getProperty("aitrader.events.destatis"))) {
                // Release dates of German official statistics.
                known(setup, calendar, SourceCatalog.DESTATIS, new DestatisCalendar(
                        calendar.clock(), setup.folder("events").resolve("destatis-fetches.properties")));
            }
        }
        // A warning in an order needs the dates before anybody has looked at the calendar; the start of the program goes first.
        desk.upkeep().start(demo ? Duration.ZERO : Duration.ofSeconds(15));
        EventChoices choices = new EventChoices(setup.folder("events").resolve("view.properties"));
        setup.views().panel(PanelKind.EVENT_CALENDAR, (state, context, workspace) -> {
            EventCalendarView view = new EventCalendarView(desk, choices, workspace);
            return new WorkspacePanel() {
                @Override public Node node() { return view; }
                @Override public ObservableValue<String> title() { return view.titleProperty(); }
                @Override public boolean needsInstrument() { return false; }
                @Override public Presentable presentable() { return view.presentable(); }
                @Override public void apply(PanelState panelState) { }
                @Override public void selectionChanged(Selection selection) { view.show(selection == null ? null : selection.instrument()); }
                @Override public void scopeChanged(MarketScope scope) { view.narrow(scope); }
                @Override public ObservableMap<MarketScope.Part, String> outOfScope() { return view.gaps(); }
                @Override public void close() { view.close(); }
            };
        });
        setup.views().section("events", "Termine", 200, (context, workspace) -> new EventSection(desk));
    }

    /** Whose dates are asked for one by one: the companies the user holds or watches, then the members of the leading indexes. */
    private static List<ComdirectCalendar.Company> companies(EventDesk desk) {
        Map<String, ComdirectCalendar.Company> companies = new LinkedHashMap<>();
        for (OwnValue value : desk.own()) {
            Instrument instrument = value.instrument();
            // An index, gold or a fund announces nothing.
            if (instrument != null && !desk.links().reports(instrument)) continue;
            String isin = value.keys().stream().filter(Isin::valid).findFirst().orElse("");
            boolean itself = instrument != null && isin.equalsIgnoreCase(instrument.isin());
            // Finviz knows a company by its ticker only: with both, the two sources speak of one report.
            String symbol = instrument == null ? "" : desk.links().company(instrument).symbol();
            if (!isin.isEmpty()) companies.putIfAbsent(isin, new ComdirectCalendar.Company(isin, itself ? instrument.wkn() : "", symbol, value.name(), true));
        }
        desk.leading().forEach((isin, name) -> companies.putIfAbsent(isin, new ComdirectCalendar.Company(isin, "", name, false)));
        return List.copyOf(companies.values());
    }

    /** What the program reads for the real calendar. */
    private static EventDesk.Sources sources(ResearchSetup setup) {
        ResearchServices services = setup.services();
        TickerNumbers numbers = new TickerNumbers(() -> MarketIntel.get().companyReports().listed().stream()
                .collect(Collectors.toMap(SecCompanies.Listed::symbol, SecCompanies.Listed::isin, (one, other) -> one)));
        return new EventDesk.Sources(
                instrument -> {
                    Set<String> tickers = new LinkedHashSet<>();
                    services.find(SymbolLookup.class).map(lookup -> lookup.symbolOf(instrument)).filter(match -> match != null && match.known())
                            .ifPresent(match -> tickers.add(match.symbol()));
                    services.find(Screeners.class).flatMap(screeners -> screeners.symbolOf(instrument.id(), instrument.isin())).ifPresent(tickers::add);
                    return tickers;
                },
                numbers::isinOf,
                () -> services.findOr(ReportDays.class, ReportDays.none()),
                () -> services.findOr(PastFigures.class, PastFigures.none()),
                () -> services.findOr(DailyHistory.class, null),
                (isin, name, sessions) -> services.find(DailyHistory.class).flatMap(history -> history.series(isin, name, INDEXES, sessions))
                        .map(DailySeries::bars).orElse(List.of()));
    }
}
