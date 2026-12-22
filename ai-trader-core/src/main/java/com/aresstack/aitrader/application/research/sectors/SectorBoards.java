package com.aresstack.aitrader.application.research.sectors;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.research.sectors.SectorBoard;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Sector boards for the application: serves the last valid board per universe and refreshes it
 * from the source on request. A source that fails or answers with an empty board never clears
 * what was valid before; the view then shows the kept board with a warning. Nothing here touches
 * the broker, so a failing source leaves every other function usable.
 */
public final class SectorBoards {
    /** How current the served board is. */
    public enum State {
        /** Read successfully by the last refresh. */
        CURRENT,
        /** The last refresh failed or was empty; the board is the last valid one. */
        KEPT,
        /** No valid board yet. */
        UNAVAILABLE
    }

    /**
     * What a view shows for one universe.
     *
     * @param board   the board, null when {@code state} is UNAVAILABLE
     * @param warning text for the user when the state is not CURRENT, otherwise null
     */
    public record View(MarketUniverse universe, State state, SectorBoard board, String warning) {
        public Optional<SectorBoard> current() {
            return Optional.ofNullable(board);
        }
    }

    private final SectorBoardPort port;
    private final Clock clock;
    private final Map<String, View> views = new ConcurrentHashMap<>();
    private final List<Consumer<View>> listeners = new CopyOnWriteArrayList<>();

    public SectorBoards(SectorBoardPort port, Clock clock) {
        this.port = Objects.requireNonNull(port, "port");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public String sourceName() {
        return port.name();
    }

    public List<MarketUniverse> universes() {
        return port.universes();
    }

    public Subscription observe(Consumer<View> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /** The stored view without contacting the source. */
    public View view(MarketUniverse universe) {
        View view = views.get(universe.id());
        return view != null ? view : new View(universe, State.UNAVAILABLE, null, "Noch keine Daten geladen.");
    }

    /** Age of the served board, empty without one. */
    public Optional<Duration> age(MarketUniverse universe) {
        return view(universe).current().map(board -> Duration.between(board.asOf(), Instant.now(clock)));
    }

    /** Offer a board from outside, e.g. one restored from disk; ignored when empty. */
    public void restore(MarketUniverse universe, SectorBoard board) {
        if (board == null || board.isEmpty()) return;
        views.putIfAbsent(universe.id(), new View(universe, State.KEPT, board, "Gespeicherter Stand, noch nicht neu gelesen."));
    }

    /**
     * Read the source on the caller's thread. Never throws: a failure becomes a view that keeps
     * the last valid board.
     */
    public View refresh(MarketUniverse universe) {
        View previous = views.get(universe.id());
        View next;
        try {
            SectorBoard board = port.load(universe);
            if (board == null || board.isEmpty()) {
                next = kept(universe, previous, port.name() + " lieferte keine Daten.");
            } else {
                next = new View(universe, State.CURRENT, board, null);
            }
        } catch (RuntimeException | LinkageError failure) {
            String message = failure.getMessage() == null || failure.getMessage().isBlank()
                    ? failure.getClass().getSimpleName() : failure.getMessage();
            next = kept(universe, previous, message);
        }
        views.put(universe.id(), next);
        for (Consumer<View> listener : listeners) {
            try {
                listener.accept(next);
            } catch (RuntimeException ignored) {
                // One broken view must not keep the others from updating.
            }
        }
        return next;
    }

    private static View kept(MarketUniverse universe, View previous, String reason) {
        if (previous == null || previous.board() == null) return new View(universe, State.UNAVAILABLE, null, reason);
        return new View(universe, State.KEPT, previous.board(), reason + " Angezeigt wird der letzte gültige Stand.");
    }
}
