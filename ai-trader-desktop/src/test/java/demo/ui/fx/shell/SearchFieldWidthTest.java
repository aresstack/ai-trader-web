package demo.ui.fx.shell;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.prefs.Preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the user chose for the search field of the title bar outlives the application. */
class SearchFieldWidthTest {
    private final Preferences store = Preferences.userRoot().node("aitrader-test-search-" + System.nanoTime());

    @AfterEach void forget() throws Exception {
        store.removeNode();
    }

    @Test void beginsSmallAndGrowsInUse() {
        SearchFieldWidth width = new SearchFieldWidth(store);
        assertTrue(width.grows());
        assertEquals(SearchFieldWidth.DEFAULT_RESTING, width.resting());
        assertEquals(SearchFieldWidth.DEFAULT_GROWN, width.grown());
    }

    @Test void aDraggedWidthIsKept() {
        SearchFieldWidth width = new SearchFieldWidth(store);
        width.setResting(260);
        width.setGrown(610.5);
        assertEquals(SearchFieldWidth.DEFAULT_RESTING, new SearchFieldWidth(store).resting(), "not before the drag has ended");
        width.remember();
        assertEquals(260, new SearchFieldWidth(store).resting());
        assertEquals(610.5, new SearchFieldWidth(store).grown());
    }

    @Test void growingIsSwitchedOffAtOnceAndForGood() {
        SearchFieldWidth width = new SearchFieldWidth(store);
        AtomicInteger told = new AtomicInteger();
        width.onChange(told::incrementAndGet);
        width.setGrows(false);
        assertEquals(1, told.get());
        assertFalse(new SearchFieldWidth(store).grows());
        width.setGrows(false);
        assertEquals(1, told.get(), "nothing changed, nobody is told");
    }

    @Test void aWidthNobodyCouldUseIsNotTaken() {
        SearchFieldWidth width = new SearchFieldWidth(store);
        width.setResting(3);
        width.setGrown(Double.NaN);
        assertEquals(SearchFieldWidth.DEFAULT_RESTING, width.resting());
        assertEquals(SearchFieldWidth.DEFAULT_GROWN, width.grown());
        store.put("search.width.resting", "NaN");
        store.put("search.width.grown", "nonsense");
        assertEquals(SearchFieldWidth.DEFAULT_RESTING, new SearchFieldWidth(store).resting());
        assertEquals(SearchFieldWidth.DEFAULT_GROWN, new SearchFieldWidth(store).grown());
    }
}
