package com.aresstack.aitrader.application.shortcut;

import com.aresstack.aitrader.application.port.ShortcutStore;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WindowPlaces;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ShortcutsTest {
    /** In-memory store standing in for the JSON file. */
    static final class MemoryStore implements ShortcutStore {
        Map<String, String> saved = new HashMap<>();

        @Override public Map<String, String> load() {
            return Map.copyOf(saved);
        }

        @Override public void save(Map<String, String> overrides) {
            saved = new HashMap<>(overrides);
        }
    }

    @Test void parsesAndFormatsCombinations() {
        KeyChord chord = KeyChord.parse("ctrl + shift + k");
        assertEquals(KeyChord.ctrlShift("K"), chord);
        assertEquals("Ctrl+Shift+K", chord.text());
        assertEquals("Strg+Umschalt+K", chord.display());
        assertEquals(chord, KeyChord.parse("Strg+Umschalt+K"));
        assertEquals("Page Up", KeyChord.parse("Alt+PAGE UP").key());
        assertEquals("Strg+,", KeyChord.ctrl("Comma").display());
        assertTrue(KeyChord.tryParse("Hyper+K").isEmpty());
        assertTrue(KeyChord.tryParse("").isEmpty());
        assertTrue(KeyChord.tryParse("+").isEmpty());
        assertTrue(KeyChord.tryParse("++").isEmpty());
        assertTrue(KeyChord.tryParse("Ctrl+").isEmpty());
    }

    @Test void refusesCombinationsThatFireWhileTypingOrEditing() {
        assertTrue(KeyChord.plain("K").problem().isPresent());
        assertTrue(new KeyChord(false, false, true, false, "K").problem().isPresent());
        assertTrue(KeyChord.ctrl("C").problem().isPresent());
        assertTrue(KeyChord.ctrl("V").problem().isPresent());
        assertTrue(KeyChord.parse("Alt+F4").problem().isPresent());
        assertTrue(KeyChord.plain("F11").problem().isEmpty());
        assertTrue(KeyChord.ctrlShift("C").problem().isEmpty());
        assertTrue(KeyChord.ctrl("K").problem().isEmpty());
        assertTrue(KeyChord.ctrl("Z").problem().isEmpty(), "a field with the keyboard takes it first");
    }

    @Test void catalogKeepsExistingDefaultsAndHasNoConflicts() {
        Shortcuts shortcuts = new Shortcuts(DeskShortcuts.catalog(), new MemoryStore());
        assertEquals(KeyChord.ctrl("K"), shortcuts.binding(DeskShortcuts.SEARCH).orElseThrow());
        assertEquals(KeyChord.ctrl("F"), shortcuts.binding(DeskShortcuts.SEARCH_ALTERNATIVE).orElseThrow());
        assertEquals(KeyChord.ctrl("T"), shortcuts.binding(DeskShortcuts.PERSPECTIVE_NEW).orElseThrow());
        assertEquals(KeyChord.ctrl("W"), shortcuts.binding(DeskShortcuts.PERSPECTIVE_CLOSE).orElseThrow());
        assertEquals(KeyChord.ctrl("Tab"), shortcuts.binding(DeskShortcuts.PERSPECTIVE_NEXT).orElseThrow());
        assertEquals(KeyChord.ctrl("3"), shortcuts.binding(DeskShortcuts.perspective(3)).orElseThrow());
        assertEquals(KeyChord.ctrlShift("C"), shortcuts.binding(DeskShortcuts.view(PanelKind.CHART)).orElseThrow());
        assertEquals(KeyChord.ctrl("Z"), shortcuts.binding(DeskShortcuts.UNDO).orElseThrow());
        assertEquals(KeyChord.ctrlShift("1"), shortcuts.binding(DeskShortcuts.arrange(WindowPlaces.Arrangement.COLUMNS)).orElseThrow());
        assertTrue(Shortcuts.conflicts(shortcuts.defaults()).isEmpty());
        assertTrue(shortcuts.problems(shortcuts.defaults()).isEmpty());
        assertEquals(shortcuts.defaults(), shortcuts.bindings());
    }

    @Test void catalogOffersOnlyNavigationNoOrderTransmission() {
        for (ShortcutAction action : DeskShortcuts.catalog()) {
            assertTrue(List.of("Suche", "Ansichten", "Perspektiven", "Chart", "Fenster", "Allgemein").contains(action.category()),
                    action.id());
            assertFalse(action.id().startsWith("order."), action.id());
        }
    }

    @Test void mapsEveryActionIdToOneCommand() {
        var ids = DeskShortcuts.catalog().stream().map(ShortcutAction::id).toList();
        assertEquals(ids.size(), ids.stream().distinct().count());
        assertThrows(IllegalArgumentException.class, () -> new Shortcuts(List.of(
                new ShortcutAction("a", "A", "Suche", null), new ShortcutAction("a", "B", "Suche", null)), new MemoryStore()));
    }

    @Test void persistsOnlyOverridesAndRestoresThemAfterRestart() {
        MemoryStore store = new MemoryStore();
        Shortcuts shortcuts = new Shortcuts(DeskShortcuts.catalog(), store);
        AtomicInteger notified = new AtomicInteger();
        shortcuts.observe(notified::incrementAndGet);
        Map<String, KeyChord> proposed = new LinkedHashMap<>(shortcuts.bindings());
        proposed.put(DeskShortcuts.SEARCH, KeyChord.parse("Ctrl+Alt+S"));
        proposed.remove(DeskShortcuts.SEARCH_ALTERNATIVE);
        proposed.put(DeskShortcuts.CHART_NEW, KeyChord.parse("Ctrl+Alt+C"));
        shortcuts.apply(proposed);

        assertEquals(1, notified.get());
        assertEquals(Map.of(DeskShortcuts.SEARCH, "Ctrl+Alt+S", DeskShortcuts.SEARCH_ALTERNATIVE, "",
                DeskShortcuts.CHART_NEW, "Ctrl+Alt+C"), store.saved);
        Shortcuts restarted = new Shortcuts(DeskShortcuts.catalog(), store);
        assertEquals(KeyChord.parse("Ctrl+Alt+S"), restarted.binding(DeskShortcuts.SEARCH).orElseThrow());
        assertTrue(restarted.binding(DeskShortcuts.SEARCH_ALTERNATIVE).isEmpty());
        assertEquals(KeyChord.parse("Ctrl+Alt+C"), restarted.binding(DeskShortcuts.CHART_NEW).orElseThrow());
        assertEquals(KeyChord.ctrl("T"), restarted.binding(DeskShortcuts.PERSPECTIVE_NEW).orElseThrow());

        restarted.resetAll();
        assertTrue(store.saved.isEmpty());
        assertEquals(restarted.defaults(), restarted.bindings());
    }

    @Test void reportsConflictsBeforeSavingAndChangesNothing() {
        MemoryStore store = new MemoryStore();
        Shortcuts shortcuts = new Shortcuts(DeskShortcuts.catalog(), store);
        Map<String, KeyChord> proposed = new LinkedHashMap<>(shortcuts.bindings());
        proposed.put(DeskShortcuts.CHART_RESET, KeyChord.ctrl("K"));

        var conflicts = Shortcuts.conflicts(proposed);
        assertEquals(1, conflicts.size());
        assertEquals(KeyChord.ctrl("K"), conflicts.get(0).chord());
        assertEquals(List.of(DeskShortcuts.SEARCH, DeskShortcuts.CHART_RESET), conflicts.get(0).actionIds());
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> shortcuts.apply(proposed));
        assertTrue(refused.getMessage().contains("Strg+K ist mehrfach belegt"), refused.getMessage());
        assertTrue(store.saved.isEmpty());
        assertEquals(KeyChord.ctrl("0"), shortcuts.binding(DeskShortcuts.CHART_RESET).orElseThrow());

        proposed.put(DeskShortcuts.CHART_RESET, KeyChord.ctrl("C"));
        assertThrows(IllegalArgumentException.class, () -> shortcuts.apply(proposed));
    }

    @Test void ignoresDamagedOrUnsafeStoredEntries() {
        MemoryStore store = new MemoryStore();
        store.saved.put(DeskShortcuts.SEARCH, "Nonsense+K");
        store.saved.put(DeskShortcuts.CHART_RESET, "K");
        store.saved.put(DeskShortcuts.SETTINGS, "++");
        store.saved.put("removed.action", "Ctrl+J");
        store.saved.put(DeskShortcuts.CHART_NEW, "Ctrl+T");
        Shortcuts shortcuts = new Shortcuts(DeskShortcuts.catalog(), store);
        assertEquals(KeyChord.ctrl("K"), shortcuts.binding(DeskShortcuts.SEARCH).orElseThrow());
        assertEquals(KeyChord.ctrl("0"), shortcuts.binding(DeskShortcuts.CHART_RESET).orElseThrow());
        assertEquals(KeyChord.ctrl("Comma"), shortcuts.binding(DeskShortcuts.SETTINGS).orElseThrow());
        // Ctrl+T stays with "Neue Perspektive", listed first in the catalog.
        assertTrue(shortcuts.binding(DeskShortcuts.CHART_NEW).isEmpty());
        assertTrue(Shortcuts.conflicts(shortcuts.bindings()).isEmpty());
    }
}
