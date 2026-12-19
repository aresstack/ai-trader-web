package com.aresstack.aitrader.domain;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class WatchlistGroupsTest {
    private static WatchlistEntry entry(String id, String group) {
        return new WatchlistEntry(id, new Listing(new ListingId(id), id, "X", "Venue", "EUR", null), group, "", "");
    }

    private static List<String> ids(Watchlist list) {
        return list.entries().stream().map(entry -> entry.listing().id().value()).toList();
    }

    private static Watchlist sample() {
        return new Watchlist("w", "Liste", List.of(entry("A", "DAX"), entry("B", ""), entry("C", "US"),
                entry("D", "DAX"), entry("E", "")));
    }

    @Test void groupsAppearInOrderOfFirstMember() {
        assertEquals(List.of("DAX", "US"), sample().groups());
        assertEquals(List.of(), new Watchlist("w", "Leer", List.of(entry("A", ""))).groups());
    }

    @Test void regroupPlacesEntriesAfterTheTargetGroup() {
        Watchlist regrouped = sample().regroup(List.of(new ListingId("E"), new ListingId("B")), "DAX");
        assertEquals(List.of("A", "D", "B", "E", "C"), ids(regrouped));
        assertEquals("DAX", regrouped.entries().get(2).group());
        assertEquals(List.of("DAX", "US"), regrouped.groups(), "group order is stable");
        Watchlist cleared = regrouped.regroup(List.of(new ListingId("A")), " ");
        assertFalse(cleared.entries().stream().filter(e -> e.listing().id().value().equals("A")).findFirst().orElseThrow().grouped());
        Watchlist created = sample().regroup(List.of(new ListingId("A")), "Strategie");
        assertEquals(List.of("DAX", "US", "Strategie"), created.groups(), "groups keep their order when the first member leaves");
    }

    @Test void movingWithinAGroupSkipsOtherGroups() {
        Watchlist list = sample();
        assertEquals(List.of("D", "B", "C", "A", "E"), ids(list.moveWithinGroup(new ListingId("D"), -1)));
        assertSame(list, list.moveWithinGroup(new ListingId("A"), -1), "first in group stays");
        assertEquals(List.of("A", "E", "C", "D", "B"), ids(list.moveWithinGroup(new ListingId("B"), 1)));
    }

    @Test void groupsCanBeMovedRenamedAndDissolved() {
        Watchlist list = sample();
        assertEquals(List.of("US", "DAX"), list.moveGroup("DAX", 1).groups());
        assertEquals(List.of("C", "A", "D", "B", "E"), ids(list.moveGroup("US", -1)));
        assertSame(list, list.moveGroup("DAX", -1));
        assertEquals(List.of("Deutschland", "US"), list.renameGroup("DAX", "Deutschland").groups());
        assertEquals(List.of("US"), list.renameGroup("DAX", "US").groups(), "renaming onto a group merges");
        assertEquals(List.of("US"), list.renameGroup("DAX", "").groups());
    }

    @Test void entryKeepsOptionalIdentifiers() {
        WatchlistEntry plain = new WatchlistEntry("SAP", new Listing(new ListingId("SAP.X"), "SAP", "X", "", "", null));
        assertEquals("", plain.group());
        assertEquals("", plain.isin());
        WatchlistEntry full = new WatchlistEntry("SAP", plain.listing(), " DAX ", "DE0007164600", "716460");
        assertEquals("DAX", full.group());
        assertEquals("716460", full.withGroup("").wkn());
    }
}
