package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventWatch;
import com.aresstack.aitrader.application.research.screener.Screeners;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.AccountPosition;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.ResearchViews;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Entry point of the feature "S8: Ereigniskalender mit Berichtsterminen". The application calls {@link #install} once at
 * start; the feature provides its services through {@code setup.services()} and registers its
 * panels and briefing sections through {@code setup.views()}. Only the body changes, never the
 * signature. A failure in here is reported and leaves every other feature running.
 *
 * <p>Provides {@link EventCalendar} (every feature records its dated events there and reads report
 * dates from it) and {@link EventWatch} (holding periods checked against the calendar).
 */
public final class EventsFeature {
    /** Name of the list of open positions in the calendar's scope selection. */
    public static final String POSITIONS = "Offene Positionen";

    private EventsFeature() {
    }

    public static void install(ResearchSetup setup) {
        EventCalendar calendar = EventCalendarHome.install(setup.folder("events").resolve("calendar.json"), setup.environment().clock());
        setup.services().provide(EventCalendar.class, calendar);
        setup.services().provide(EventWatch.class, EventCalendarHome.watch());
        boolean demo = "demo".equals(System.getProperty("aitrader.events"));
        EventDesk desk = new EventDesk(setup.context(), calendar, setup.environment().worker(), demo ? DemoEvents.sources(setup) : sources(setup));
        setup.services().provide(UpcomingEvents.class, desk.upcoming());
        setup.services().provide(EarningsHistory.class, desk.history());
        // Sources such as Finviz name US tickers only, readers ask by ISIN: what the desk knows bridges the two.
        calendar.setTickerOfIsin(isin -> desk.links().of(new Instrument(isin, "", "", "", isin, "", null, List.of())).keys().stream()
                .filter(key -> !key.equalsIgnoreCase(isin)).findFirst());
        // A position counts by its own identifier and by its underlying: a certificate on a share shows the share's report.
        calendar.registerGroup(POSITIONS, desk::positionKeys);
        // Known from the exchanges' own calendars, so they are there without any provider.
        calendar.addSource(new ExpiryDays(VenueCalendars.newYork(), VenueCalendars.of("ETR"), calendar.clock()));
        // Synthetic events for UI work; never mixed into a normal start.
        if (demo) {
            calendar.addSource(new com.aresstack.aitrader.adapter.demo.DemoEventCalendar(calendar.clock()));
        } else {
            boolean finviz = !"off".equals(System.getProperty("aitrader.events.finviz"));
            if (finviz) {
                // Report dates, ex-days and US economic releases from the public calendar pages, read sparingly.
                calendar.addSource(new com.aresstack.aitrader.adapter.finviz.calendar.FinvizCalendar(
                        calendar.clock(), setup.folder("events").resolve("finviz-fetches.properties")));
            }
            if (!"off".equals(System.getProperty("aitrader.events.comdirect"))) {
                // German report dates and general meetings, economic figures of all countries; US figures only when Finviz is off.
                calendar.addSource(new com.aresstack.aitrader.adapter.comdirect.events.ComdirectCalendar(
                        calendar.clock(), setup.folder("events").resolve("comdirect-fetches.properties"), !finviz));
            }
            if (!"off".equals(System.getProperty("aitrader.events.destatis"))) {
                // Release dates of German official statistics.
                calendar.addSource(new com.aresstack.aitrader.adapter.feeds.events.DestatisCalendar(
                        calendar.clock(), setup.folder("events").resolve("destatis-fetches.properties")));
            }
        }
        setup.views().panel(PanelKind.EVENT_CALENDAR, (state, context, workspace) -> {
            EventCalendarView view = new EventCalendarView(context, workspace);
            return new WorkspacePanel() {
                @Override public Node node() { return view; }
                @Override public ObservableValue<String> title() { return view.titleProperty(); }
                @Override public boolean needsInstrument() { return false; }
                @Override public void apply(PanelState panelState) { }
                @Override public void selectionChanged(Selection selection) { view.show(selection == null ? null : selection.instrument()); }
                @Override public void close() { view.close(); }
            };
        });
        setup.views().section("events", "Ereignisse", 200, (context, workspace) -> {
            EventCalendarView view = new EventCalendarView(context, workspace);
            view.setPrefHeight(300);
            view.showOwnOnly();
            return new ResearchViews.Section() {
                @Override public Node node() { return view; }
                @Override public void show(Selection selection) { view.show(selection == null ? null : selection.instrument()); }
                @Override public void close() { view.close(); }
            };
        });
    }

    /** What the program reads for the real calendar. */
    private static EventDesk.Sources sources(ResearchSetup setup) {
        ResearchServices services = setup.services();
        ReportDays official = (symbol, most) -> MarketIntel.get().companyReports().resultReports(symbol, most).stream()
                .map(report -> new ReportDays.ReportDay(report.published(), report.form(), report.url())).toList();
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
                () -> services.findOr(ReportDays.class, official),
                () -> services.findOr(PastFigures.class, PastFigures.none()),
                () -> services.findOr(DailyHistory.class, null),
                (isin, name, sessions) -> services.find(DailyHistory.class).flatMap(history -> history.series(isin, name, INDEXES, sessions))
                        .map(DailySeries::bars).orElse(List.of()));
    }
}
