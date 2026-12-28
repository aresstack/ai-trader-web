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
        // Sources such as Finviz name US tickers only, readers ask by ISIN: the ticker assigned by hand
        // or linked by the screener bridges the two. An unconfirmed proposal is not used.
        calendar.setTickerOfIsin(isin -> {
            var assigned = setup.services().find(com.aresstack.aitrader.application.news.SymbolLookup.class)
                    .map(lookup -> lookup.symbolOf(new com.aresstack.aitrader.domain.Instrument(isin, "", "", "", isin, "", null, List.of(), "", "")))
                    .filter(match -> match != null && match.known() && match.certain())
                    .map(com.aresstack.aitrader.application.news.SymbolMatch::symbol);
            return assigned.isPresent() ? assigned
                    : setup.services().find(Screeners.class).flatMap(screeners -> screeners.symbolOf(isin, isin));
        });
        var accounts = setup.context().accountOverview();
        var trading = setup.context().trading();
        if (accounts != null || trading != null) {
            // A position counts by its own identifier and by its underlying, resolved by the trading data
            // on the worker: a certificate on a share shows the share's report date.
            PositionSubjects subjects = new PositionSubjects(
                    product -> trading == null ? null : trading.data().underlying(product),
                    setup.environment().worker(), setup.environment().clock(), calendar::groupsChanged);
            calendar.registerGroup(POSITIONS, () -> {
                List<AccountPosition> positions = new ArrayList<>();
                AccountPortfolio portfolio = accounts == null ? null : accounts.portfolioProperty().get();
                if (portfolio != null) positions.addAll(portfolio.positions());
                if (trading != null) {
                    var account = trading.data().account();
                    if (account != null && account.positionsKnown()) positions.addAll(account.positions());
                }
                Set<String> keys = subjects.keys(positions);
                // The screener knows the ticker of instruments it assigned: events that carry a ticker only match as well.
                setup.services().find(Screeners.class).ifPresent(screeners -> {
                    for (String key : List.copyOf(keys)) screeners.symbolOf(key, key).ifPresent(keys::add);
                });
                return keys;
            });
        }
        // Synthetic events for UI work; never mixed into a normal start.
        if ("demo".equals(System.getProperty("aitrader.events"))) {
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
}
