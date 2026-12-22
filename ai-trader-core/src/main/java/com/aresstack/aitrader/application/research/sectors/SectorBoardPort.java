package com.aresstack.aitrader.application.research.sectors;

import com.aresstack.aitrader.domain.research.sectors.SectorBoard;

import java.util.List;

/**
 * A source of sectors, industries and their stocks for a universe. Vendor formats stay behind
 * this port; a source that cannot answer throws, and {@link SectorBoards} keeps the last valid
 * board.
 */
public interface SectorBoardPort {
    /** Name shown as the source, e.g. "Finviz" or "Tabellenimport". */
    String name();

    /** Universes this source can deliver; the first is its standard. */
    default List<MarketUniverse> universes() {
        return List.of(MarketUniverse.SP500);
    }

    /**
     * Read the current board. Blocking; callers use a worker.
     *
     * @throws RuntimeException with a message for the user when the source cannot answer
     */
    SectorBoard load(MarketUniverse universe);

    /** A port for an environment without any source. */
    static SectorBoardPort unavailable(String reason) {
        return new SectorBoardPort() {
            @Override public String name() {
                return "keine Quelle";
            }

            @Override public List<MarketUniverse> universes() {
                return List.of();
            }

            @Override public SectorBoard load(MarketUniverse universe) {
                throw new IllegalStateException(reason);
            }
        };
    }
}
