package demo.ui.fx.window;

import com.aresstack.aitrader.application.workspace.WindowPlacement;
import demo.ui.fx.workspace.JsonWindowPlacementStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The main window comes back where it was, unless today's screens would hide it. */
class WindowPlacementTest {
    private static final WindowPlacement.Area LAPTOP = new WindowPlacement.Area(0, 0, 1920, 1040);
    private static final WindowPlacement.Area SECOND = new WindowPlacement.Area(1920, 0, 2560, 1400);

    @TempDir Path home;

    @Test void thePlaceIsWrittenAndReadBack() {
        Path file = home.resolve("nested").resolve("window.json");
        WindowPlacement placed = new WindowPlacement(2100.5, 40, 1800, 1200, false);
        new JsonWindowPlacementStore(file).save(placed);
        assertEquals(Optional.of(placed), new JsonWindowPlacementStore(file).load());
        WindowPlacement maximized = new WindowPlacement(100, 80, 1500, 900, true);
        new JsonWindowPlacementStore(file).save(maximized);
        assertEquals(Optional.of(maximized), new JsonWindowPlacementStore(file).load());
    }

    @Test void aMissingOrBrokenFileMeansNoPlace() throws Exception {
        Path file = home.resolve("window.json");
        assertTrue(new JsonWindowPlacementStore(file).load().isEmpty());
        Files.writeString(file, "{ \"x\": 5, \"y\": ");
        assertTrue(new JsonWindowPlacementStore(file).load().isEmpty());
        Files.writeString(file, "{ \"x\": 5, \"y\": 5, \"width\": \"wide\", \"height\": 500 }");
        assertTrue(new JsonWindowPlacementStore(file).load().isEmpty());
    }

    @Test void theSameScreensGiveTheSamePlace() {
        WindowPlacement onSecond = new WindowPlacement(2100, 40, 1800, 1200, false);
        assertEquals(Optional.of(onSecond), onSecond.onScreens(List.of(LAPTOP, SECOND)));
        // A zone manager may push the frame a few pixels over the edge; that is still the same place.
        WindowPlacement snapped = new WindowPlacement(-7, 0, 974, 1047, false);
        assertEquals(Optional.of(snapped), snapped.onScreens(List.of(LAPTOP)));
    }

    @Test void aWindowOnAScreenThatIsGoneStartsAtTheDefaultPlace() {
        WindowPlacement onSecond = new WindowPlacement(2100, 40, 1800, 1200, false);
        assertTrue(onSecond.onScreens(List.of(LAPTOP)).isEmpty(), "the second screen was unplugged");
        WindowPlacement above = new WindowPlacement(200, -900, 1500, 800, false);
        assertTrue(above.onScreens(List.of(LAPTOP)).isEmpty(), "the title bar would be above the screen");
        WindowPlacement sliver = new WindowPlacement(1900, 100, 1500, 800, false);
        assertTrue(sliver.onScreens(List.of(LAPTOP)).isEmpty(), "twenty pixels are not enough to grab it");
        assertTrue(onSecond.onScreens(List.of()).isEmpty());
    }

    @Test void brokenRecordsAreNotUsed() {
        assertTrue(new WindowPlacement(0, 0, 120, 30, false).onScreens(List.of(LAPTOP)).isEmpty());
        assertTrue(new WindowPlacement(Double.NaN, 0, 1500, 900, false).onScreens(List.of(LAPTOP)).isEmpty());
        assertTrue(new WindowPlacement(-32000, -32000, 1500, 900, false).onScreens(List.of(LAPTOP)).isEmpty(),
                "the place a minimized window reports");
    }
}
