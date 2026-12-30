package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The workspace sends every change back; only what really comes from outside may change the window. */
class WatchLayoutTest {
    private final List<WatchlistSettings> told = new ArrayList<>();
    private final WatchLayout layout = new WatchLayout(WatchlistSettings.defaults(), told::add);

    @Test void theEchoOfItsOwnChangesIsNoNews() {
        layout.change(WatchOrder.NAME::in);
        layout.change(WatchOrder.MOVE::in);
        assertEquals(2, told.size());
        assertFalse(layout.accept(told.get(0)), "late, and already overtaken");
        assertFalse(layout.accept(told.get(1)));
        assertEquals(WatchOrder.MOVE, WatchOrder.of(layout.now()));

        // The same settings again, this time from somebody else.
        assertTrue(layout.accept(told.get(0)));
        assertEquals(WatchOrder.NAME, WatchOrder.of(layout.now()));
        assertEquals(2, told.size(), "what came from outside is not sent back");
    }

    @Test void nothingIsToldThatHasNotChanged() {
        layout.change(settings -> settings);
        layout.report();
        assertEquals(List.of(), told);
        layout.quietly(() -> layout.change(WatchOrder.NAME::in));
        assertEquals(List.of(), told, "what the controls say while they are set is no choice of the user");
        assertEquals(WatchOrder.of(WatchlistSettings.defaults()), WatchOrder.of(layout.now()));
    }
}
