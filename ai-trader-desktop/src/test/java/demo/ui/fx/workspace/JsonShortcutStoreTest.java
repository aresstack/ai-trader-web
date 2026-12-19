package demo.ui.fx.workspace;

import com.aresstack.aitrader.application.shortcut.DeskShortcuts;
import com.aresstack.aitrader.application.shortcut.KeyChord;
import com.aresstack.aitrader.application.shortcut.Shortcuts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class JsonShortcutStoreTest {
    @Test void keepsRebindingAcrossRestart(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("shortcuts.json");
        Shortcuts first = new Shortcuts(DeskShortcuts.catalog(), new JsonShortcutStore(file));
        Map<String, KeyChord> proposed = new LinkedHashMap<>(first.bindings());
        proposed.put(DeskShortcuts.CHART_RESET, KeyChord.parse("Ctrl+Alt+R"));
        proposed.remove(DeskShortcuts.SEARCH_ALTERNATIVE);
        first.apply(proposed);

        String stored = Files.readString(file);
        assertTrue(stored.contains("\"chart.reset\" : \"Ctrl+Alt+R\""), stored);
        assertTrue(stored.contains("\"search.global.alternative\" : \"\""), stored);
        assertFalse(stored.contains("search.global\" :"), "defaults are not written: " + stored);

        Shortcuts restarted = new Shortcuts(DeskShortcuts.catalog(), new JsonShortcutStore(file));
        assertEquals(KeyChord.parse("Ctrl+Alt+R"), restarted.binding(DeskShortcuts.CHART_RESET).orElseThrow());
        assertTrue(restarted.binding(DeskShortcuts.SEARCH_ALTERNATIVE).isEmpty());
        assertEquals(KeyChord.ctrl("K"), restarted.binding(DeskShortcuts.SEARCH).orElseThrow());
    }

    @Test void missingOrDamagedFileFallsBackToDefaults(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("shortcuts.json");
        assertTrue(new JsonShortcutStore(file).load().isEmpty());
        Files.writeString(file, "{ kaputt");
        Shortcuts shortcuts = new Shortcuts(DeskShortcuts.catalog(), new JsonShortcutStore(file));
        assertEquals(shortcuts.defaults(), shortcuts.bindings());
    }
}
