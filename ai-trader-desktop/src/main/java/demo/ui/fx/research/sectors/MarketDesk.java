package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.adapter.demo.research.sectors.DemoSectorBoard;
import com.aresstack.aitrader.application.research.sectors.MarketUniverse;
import com.aresstack.aitrader.application.research.sectors.ScreenerHits;
import com.aresstack.aitrader.application.research.sectors.SectorBoardPort;
import com.aresstack.aitrader.application.research.sectors.SectorBoards;
import com.aresstack.aitrader.application.research.sectors.UpcomingEvents;
import com.aresstack.aitrader.domain.research.sectors.SectorBoard;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * The data side of sector comparison and market map, one per application: the sector boards with their
 * sources, the screener hits and the upcoming events. Sources in order: the connected automatic
 * source, otherwise the table the user imported for the universe; the example universe is always
 * offered and always labelled as such. A source that fails only affects this desk.
 */
public final class MarketDesk {
    private final Supplier<Optional<SectorBoardPort>> liveSource;
    private final DemoSectorBoard demo;
    private final JsonSectorBoardStore imports;
    private final JsonSectorBoardStore kept;
    private final SectorBoards boards;
    private final Clock clock;
    private final Executor worker;
    private final Supplier<ScreenerHits> hits;
    private final Supplier<UpcomingEvents> events;

    /**
     * @param liveSource asked each time data is read, so a source that is connected later is found
     */
    public MarketDesk(Supplier<Optional<SectorBoardPort>> liveSource, JsonSectorBoardStore imports, Clock clock, Executor worker,
                      Supplier<ScreenerHits> hits, Supplier<UpcomingEvents> events) {
        this(liveSource, imports, null, clock, worker, hits, events);
    }

    /** @param kept where the last board of the automatic source is kept across restarts; null keeps none */
    public MarketDesk(Supplier<Optional<SectorBoardPort>> liveSource, JsonSectorBoardStore imports, JsonSectorBoardStore kept,
                      Clock clock, Executor worker, Supplier<ScreenerHits> hits, Supplier<UpcomingEvents> events) {
        this.kept = kept;
        this.liveSource = liveSource;
        this.imports = imports;
        this.clock = clock;
        this.worker = worker;
        this.hits = hits;
        this.events = events;
        this.demo = new DemoSectorBoard(clock);
        this.boards = new SectorBoards(new Sources(), clock);
        if (kept != null) {
            kept.load().values().forEach(board -> boards.restore(new MarketUniverse(board.universe(), board.universeLabel()), board));
        }
    }

    /** The universes the automatic source fills by itself. */
    public List<MarketUniverse> liveUniverses() {
        SectorBoardPort live = live();
        try {
            return live == null ? List.of() : live.universes();
        } catch (RuntimeException unavailable) {
            return List.of();
        }
    }

    /** True when the universe has data without the user doing anything first. */
    public boolean serves(MarketUniverse universe) {
        return universe.id().equals(DemoSectorBoard.UNIVERSE.id()) || hasImport(universe) || boards.view(universe).board() != null
                || liveUniverses().stream().anyMatch(known -> known.id().equals(universe.id()));
    }

    /** The connected automatic source; a lookup that fails counts as "not connected". */
    private SectorBoardPort live() {
        try {
            return liveSource.get().orElse(null);
        } catch (RuntimeException | LinkageError unavailable) {
            return null;
        }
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
        return live() != null;
    }

    /** The configured universes, then the example universe. */
    /** Universes the automatic source fills first, then the remaining well-known ones, the example last. */
    public List<MarketUniverse> universes() {
        List<MarketUniverse> universes = new ArrayList<>(liveUniverses());
        for (MarketUniverse universe : MarketUniverse.defaults()) {
            if (universes.stream().noneMatch(known -> known.id().equals(universe.id()))) universes.add(universe);
        }
        universes.add(DemoSectorBoard.UNIVERSE);
        return universes;
    }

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
            SectorBoardPort live = live();
            return live != null ? live.name() : "Tabellenimport";
        }

        @Override public List<MarketUniverse> universes() {
            return MarketDesk.this.universes();
        }

        @Override public SectorBoard load(MarketUniverse universe) {
            if (universe.id().equals(DemoSectorBoard.UNIVERSE.id())) return demo.load(universe);
            SectorBoard imported = imports.load().get(universe.id());
            SectorBoardPort live = live();
            if (live != null && live.universes().stream().anyMatch(known -> known.id().equals(universe.id()))) {
                try {
                    SectorBoard loaded = live.load(universe);
                    if (kept != null && loaded != null && !loaded.isEmpty()) {
                        try {
                            kept.save(loaded);
                        } catch (RuntimeException unwritable) {
                            // The board is shown anyway; it is just not there after a restart.
                        }
                    }
                    return loaded;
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
