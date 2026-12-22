package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.adapter.demo.research.sectors.DemoSectorBoard;
import com.aresstack.aitrader.application.research.sectors.MarketUniverse;
import com.aresstack.aitrader.application.research.sectors.ScreenerHits;
import com.aresstack.aitrader.application.research.sectors.SectorBoardPort;
import com.aresstack.aitrader.application.research.sectors.SectorBoards;
import com.aresstack.aitrader.application.research.sectors.UpcomingEvents;
import com.aresstack.aitrader.domain.research.sectors.SectorBoard;
import demo.ui.fx.workspace.DesktopContext;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * The data side of the market overview, one per application: the sector boards with their
 * sources, the screener hits and the upcoming events. Sources in order: the connected automatic
 * source, otherwise the table the user imported for the universe; the example universe is always
 * offered and always labelled as such. A source that fails only affects this desk.
 */
public final class MarketDesk {
    private static final Map<DesktopContext, MarketDesk> DESKS = new WeakHashMap<>();

    private final SectorBoardPort live;
    private final DemoSectorBoard demo;
    private final JsonSectorBoardStore imports;
    private final SectorBoards boards;
    private final Clock clock;
    private final Executor worker;
    private final Supplier<ScreenerHits> hits;
    private final Supplier<UpcomingEvents> events;

    /** The desk of the running application; seams that fail count as "not connected". */
    public static synchronized MarketDesk of(DesktopContext context) {
        return DESKS.computeIfAbsent(context, key -> {
            SectorBoardPort live = null;
            try {
                live = MarketSeams.liveSource(key).orElse(null);
            } catch (RuntimeException | LinkageError unavailable) {
                // The overview works without the automatic source.
            }
            return new MarketDesk(live, new JsonSectorBoardStore(home().resolve("market").resolve("sector-imports.json")),
                    Clock.systemDefaultZone(), key.worker(), () -> MarketSeams.screenerHits(key), () -> MarketSeams.events(key));
        });
    }

    public MarketDesk(SectorBoardPort live, JsonSectorBoardStore imports, Clock clock, Executor worker,
                      Supplier<ScreenerHits> hits, Supplier<UpcomingEvents> events) {
        this.live = live;
        this.imports = imports;
        this.clock = clock;
        this.worker = worker;
        this.hits = hits;
        this.events = events;
        this.demo = new DemoSectorBoard(clock);
        this.boards = new SectorBoards(new Sources(), clock);
    }

    private static Path home() {
        String configured = System.getProperty("aitrader.home");
        return configured != null && !configured.isBlank() ? Paths.get(configured)
                : Paths.get(System.getProperty("user.home"), ".ai-trader");
    }

    public SectorBoards boards() {
        return boards;
    }

    public Clock clock() {
        return clock;
    }

    public Executor worker() {
        return worker;
    }

    public boolean hasLiveSource() {
        return live != null;
    }

    /** The configured universes, then the example universe. */
    public List<MarketUniverse> universes() {
        List<MarketUniverse> universes = new ArrayList<>(MarketUniverse.defaults());
        if (live != null) {
            for (MarketUniverse universe : live.universes()) {
                if (universes.stream().noneMatch(known -> known.id().equals(universe.id()))) universes.add(universe);
            }
        }
        universes.add(DemoSectorBoard.UNIVERSE);
        return universes;
    }

    /** Screener hits for a board; the example universe brings its own example hits. */
    public ScreenerHits hits(SectorBoard board) {
        if (board != null && board.synthetic() && board.universe().equals(DemoSectorBoard.UNIVERSE.id())) return DemoSectorBoard.hits(board);
        try {
            ScreenerHits value = hits.get();
            return value == null ? ScreenerHits.none() : value;
        } catch (RuntimeException | LinkageError unavailable) {
            return ScreenerHits.none();
        }
    }

    public UpcomingEvents events(SectorBoard board) {
        if (board != null && board.synthetic() && board.universe().equals(DemoSectorBoard.UNIVERSE.id())) return DemoSectorBoard.events(board);
        try {
            UpcomingEvents value = events.get();
            if (value == null) return UpcomingEvents.none();
            // A calendar that fails for one symbol must not take the map with it.
            return (symbol, from) -> {
                try {
                    return value.next(symbol, from);
                } catch (RuntimeException | LinkageError unavailable) {
                    return Optional.empty();
                }
            };
        } catch (RuntimeException | LinkageError unavailable) {
            return UpcomingEvents.none();
        }
    }

    /** Keep an imported table for its universe; it adds to what was imported for it before. */
    public SectorBoard importBoard(SectorBoard imported) {
        SectorBoard merged = com.aresstack.aitrader.application.research.sectors.SectorTable.merge(imports.load().get(imported.universe()), imported);
        imports.save(merged);
        return merged;
    }

    public void clearImport(MarketUniverse universe) {
        imports.remove(universe.id());
    }

    public boolean hasImport(MarketUniverse universe) {
        return imports.load().containsKey(universe.id());
    }

    private final class Sources implements SectorBoardPort {
        @Override public String name() {
            return live != null ? live.name() : "Tabellenimport";
        }

        @Override public List<MarketUniverse> universes() {
            return MarketDesk.this.universes();
        }

        @Override public SectorBoard load(MarketUniverse universe) {
            if (universe.id().equals(DemoSectorBoard.UNIVERSE.id())) return demo.load(universe);
            SectorBoard imported = imports.load().get(universe.id());
            if (live != null && live.universes().stream().anyMatch(known -> known.id().equals(universe.id()))) {
                try {
                    return live.load(universe);
                } catch (RuntimeException failure) {
                    if (imported == null) throw failure;
                    return imported;
                }
            }
            if (imported != null) return imported;
            throw new IllegalStateException(live == null
                    ? "Für " + universe.label() + " ist noch keine Datenquelle angebunden."
                    : live.name() + " liefert " + universe.label() + " nicht.");
        }
    }
}
