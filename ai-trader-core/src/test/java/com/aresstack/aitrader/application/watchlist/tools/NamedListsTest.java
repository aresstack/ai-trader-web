package com.aresstack.aitrader.application.watchlist.tools;

import com.aresstack.aitrader.domain.Watchlist;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which list somebody means by what they say. */
class NamedListsTest {
    private final NamedLists lists = new NamedLists(List.of(list("a", "Tech"), list("b", "Tech USA"), list("c", "Beobachten 2026"), list("d", "Liste 1")), "b");

    private static NamedList list(String id, String name) {
        return NamedList.of(new Watchlist(id, name, List.of()), id.equals("c"));
    }

    private String called(String words) {
        return lists.called(words).map(NamedList::name).orElse("");
    }

    @Test void aListIsFoundByItsNameWhateverIsSaidAroundIt() {
        for (String words : List.of("Tech", "tech", "„Tech“", "meine Liste Tech", "die Techliste", "Tech-Watchlist", "a")) assertEquals("Tech", called(words), words);
        assertEquals("Tech USA", called("auf meine Tech USA"));
        assertEquals("Liste 1", called("Liste 1"));
        assertEquals("", called("Technik"));
        assertEquals("", called("Watchlist"));
    }

    private String refused(String words) {
        return assertThrows(IllegalArgumentException.class, () -> lists.one(words)).getMessage();
    }

    @Test void someWordsNameNoListAndSomeMeanAll() {
        assertTrue(NamedLists.general("meine Watchlist"));
        assertFalse(NamedLists.general("meine Techliste"));
        assertTrue(NamedLists.every("alle"));
        assertTrue(NamedLists.every("alle meine Listen"));
        assertFalse(NamedLists.every("alle Techwerte"));
        assertFalse(NamedLists.every("Watchlist"));
    }

    @Test void aPartOfTheNameIsEnoughWhereOnlyOneFits() {
        assertEquals("Beobachten 2026", lists.one("Beobachten").name());
        assertEquals("Tech USA", lists.one("USA Tech").name(), "it has more in common with it than „Tech“");
        assertEquals("„Techwerte“ kann mehrere Listen meinen. Eigene Listen: „Tech“ (leer), „Tech USA“ (leer, auf dem Bildschirm), „Beobachten 2026“ (leer, Standardliste), "
                + "„Liste 1“ (leer).", refused("Techwerte"));
        assertTrue(refused("Rohstoffe").startsWith("Eine Liste „Rohstoffe“ gibt es nicht. Eigene Listen: "));
    }
}
