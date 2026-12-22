package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.IndexDirectory;
import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.application.research.sectors.IndexSectorSource;
import com.aresstack.aitrader.application.research.sectors.MarketUniverse;
import com.aresstack.aitrader.domain.research.sectors.SectorBoard;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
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
        IndexSectorSource own = indexSource(setup);
        desk[0] = new MarketDesk(() -> combined(services.find(SectorBoardPort.class), own),
                new JsonSectorBoardStore(setup.folder("sectors").resolve("sector-imports.json")),
                new JsonSectorBoardStore(setup.folder("sectors").resolve("sector-boards.json")),
                setup.environment().clock(), setup.environment().worker(),
                () -> services.findOr(ScreenerHits.class, ScreenerHits.none()), () -> events(services));
        MarketFocus focus = new MarketFocus(services.focus(), () -> desk[0].universes());
        MarketModel model = new MarketModel(desk[0], focus);
        services.provide(SectorBoards.class, desk[0].boards());
        services.provide(MarketModel.class, model);
        if (own != null) {
            // A large index is read in parts: keep loading while members are still unread.
            model.pending(universe -> own.pending(universe.id()));
            MasterDataTopUp topUp = topUp(setup, () -> Platform.runLater(() -> model.reloadIfShown(own::assembleNext)));
            if (topUp != null) model.onLoaded(universe -> topUp.want(own.memberIsins(universe.id())));
        }
        if (own != null && setup.context().connection() != null) {
            // Prices come through the broker: once it is connected the shown universe fills by itself.
            setup.context().connection().stateProperty().addListener((observable, before, now) -> {
                if (now == ConnectionController.State.CONNECTED) Platform.runLater(() -> model.reloadIfShown(() -> { }));
            });
        }
        setup.views().panel(PanelKind.SECTORS, (state, context, workspace) ->
                new BoardPanel(PanelKind.SECTORS, context, workspace, model, null));
        setup.views().panel(PanelKind.MARKET_MAP, (state, context, workspace) ->
                new BoardPanel(PanelKind.MARKET_MAP, context, workspace, model,
                        workspace == null ? null : () -> workspace.execute(WorkspaceCommand.OpenPanel.of(PanelKind.SECTORS))));
        setup.views().section("sectors", "Branchenumfeld", 300, (context, workspace) -> new SectorBriefingSection(model));
    }

    /** The next report date per symbol from the event calendar, when one is installed. */
    /** Index members, sector indexes and broker prices the application already has; null without them. */
    /** The slow background completion of company data; null without that service or when switched off. */
    private static MasterDataTopUp topUp(ResearchSetup setup, Runnable progress) {
        if (setup.context().securityInfo() == null || "off".equalsIgnoreCase(System.getProperty("aitrader.sectors.masterdata"))) return null;
        return new MasterDataTopUp(setup.context().securityInfo(), setup.environment().clock(), 6_000, progress);
    }

    private static IndexSectorSource indexSource(ResearchSetup setup) {
        DesktopContext context = setup.context();
        if (context == null || context.indices() == null || context.overview() == null) return null;
        IndexDirectory directory = context.indices();
        AtomicReference<MarketMap> map = new AtomicReference<>();
        directory.observe(event -> map.set(null));
        Supplier<MarketMap> current = () -> {
            MarketMap value = map.get();
            if (value == null) {
                value = MarketMap.of(directory.catalog(), directory::composition);
                map.set(value);
            }
            return value;
        };
        IndexSectorSource.MasterData masterData = context.securityInfo() == null ? IndexSectorSource.MasterData.none()
                : new StoredMasterData(context.securityInfo());
        ResearchServices services = setup.services();
        IndexSectorSource.Prices prices = new SharedHistoryPrices(() -> services.find(DailyHistory.class), new BrokerClosePrices(context));
        return new IndexSectorSource(current, prices, masterData,
                () -> context.connection() != null && context.connection().state() == ConnectionController.State.CONNECTED,
                setup.environment().clock());
    }

    /** A provided source, e.g. a data provider's adapter, serves its universes first; the own one fills the rest. */
    static Optional<SectorBoardPort> combined(Optional<SectorBoardPort> provided, SectorBoardPort own) {
        if (own == null) return provided;
        if (provided.isEmpty()) return Optional.of(own);
        SectorBoardPort first = provided.get();
        return Optional.of(new SectorBoardPort() {
            @Override public String name() {
                return first.name() + ", " + own.name();
            }

            @Override public List<MarketUniverse> universes() {
                List<MarketUniverse> universes = new ArrayList<>(first.universes());
                for (MarketUniverse universe : own.universes()) {
                    if (universes.stream().noneMatch(known -> known.id().equals(universe.id()))) universes.add(universe);
                }
                return universes;
            }

            @Override public SectorBoard load(MarketUniverse universe) {
                boolean provides = first.universes().stream().anyMatch(known -> known.id().equals(universe.id()));
                return provides ? first.load(universe) : own.load(universe);
            }
        });
    }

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
