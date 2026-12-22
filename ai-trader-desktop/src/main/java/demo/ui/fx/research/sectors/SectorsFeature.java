package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.sectors.MarketFocus;
import com.aresstack.aitrader.application.research.sectors.ScreenerHits;
import com.aresstack.aitrader.application.research.sectors.SectorBoardPort;
import com.aresstack.aitrader.application.research.sectors.SectorBoards;
import com.aresstack.aitrader.application.research.sectors.UpcomingEvents;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.PanelKind;
import demo.ui.fx.research.ResearchSetup;

import java.util.Optional;

/**
 * Entry point of the feature "S7 und S10: Branchenvergleich und Marktkarte". The application calls {@link #install} once at
 * start; the feature provides its services through {@code setup.services()} and registers its
 * panels and briefing sections through {@code setup.views()}. Only the body changes, never the
 * signature. A failure in here is reported and leaves every other feature running.
 *
 * <p>What it offers to others: {@link SectorBoards} (the boards with their last valid state) and
 * {@link MarketModel}. What it looks up when it needs it, coping with an empty answer:
 * {@link SectorBoardPort} as the automatic source, {@link ScreenerHits} to mark the screener's
 * hits, and the {@link EventCalendar} for the next report date of a stock.
 */
public final class SectorsFeature {
    private SectorsFeature() {
    }

    public static void install(ResearchSetup setup) {
        ResearchServices services = setup.services();
        MarketDesk[] desk = new MarketDesk[1];
        desk[0] = new MarketDesk(() -> services.find(SectorBoardPort.class),
                new JsonSectorBoardStore(setup.folder("sectors").resolve("sector-imports.json")),
                setup.environment().clock(), setup.environment().worker(),
                () -> services.findOr(ScreenerHits.class, ScreenerHits.none()), () -> events(services));
        MarketFocus focus = new MarketFocus(services.focus(), () -> desk[0].universes());
        MarketModel model = new MarketModel(desk[0], focus);
        services.provide(SectorBoards.class, desk[0].boards());
        services.provide(MarketModel.class, model);
        setup.views().panel(PanelKind.SECTORS, (state, context, workspace) ->
                new BoardPanel(PanelKind.SECTORS, context, workspace, model, null));
        setup.views().panel(PanelKind.MARKET_MAP, (state, context, workspace) ->
                new BoardPanel(PanelKind.MARKET_MAP, context, workspace, model,
                        workspace == null ? null : () -> workspace.execute(WorkspaceCommand.OpenPanel.of(PanelKind.SECTORS))));
        setup.views().section("sectors", "Branchenumfeld", 300, (context, workspace) -> new SectorBriefingSection(model));
    }

    /** The next report date per symbol from the event calendar, when one is installed. */
    static UpcomingEvents events(ResearchServices services) {
        Optional<EventCalendar> calendar = services.find(EventCalendar.class);
        if (calendar.isEmpty()) return UpcomingEvents.none();
        return (symbol, from) -> calendar.get().earnings(symbol).next().filter(entry -> entry.timing().dated())
                .map(SectorsFeature::event);
    }

    private static UpcomingEvents.Event event(CalendarEntry entry) {
        return new UpcomingEvents.Event(entry.timing().date(), "Quartalszahlen", entry.timing().phase().label());
    }
}
