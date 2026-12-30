package com.aresstack.aitrader.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/** Where an entry stands after it was put somewhere: its group, its neighbours, and the order of the groups. */
class WatchlistPlaceTest {
    private static WatchlistEntry entry(String name, String group) {
        return new WatchlistEntry(name, new Listing(new ListingId(name + ".ETR"), name, "ETR", "Xetra", "EUR", null), group, "", "");
    }

    /** "x:A x:B y:C D" is A and B in the group x, C in the group y, and D in none. */
    private static Watchlist list(String text) {
        return new Watchlist("list", "Liste", List.of(text.split(" ")).stream().map(each -> each.contains(":")
                ? entry(each.substring(each.indexOf(':') + 1), each.substring(0, each.indexOf(':'))) : entry(each, "")).toList());
    }

    private static String text(Watchlist list) {
        return list.entries().stream().map(entry -> (entry.grouped() ? entry.group() + ":" : "") + entry.instrumentName()).collect(Collectors.joining(" "));
    }

    private static Watchlist put(String text, String group, String before, String... names) {
        Watchlist list = list(text);
        List<WatchlistEntry> moved = List.of(names).stream().map(name -> list.entries().stream().filter(entry -> entry.instrumentName().equals(name))
                .findFirst().orElseGet(() -> entry(name, ""))).toList();
        return list.place(moved, new WatchlistPlace(group, before == null ? null : new ListingId(before + ".ETR")));
    }

    @Test void anEntryGoesIntoAGroupAndOutOfItAgain() {
        assertEquals("x:A x:D y:B C", text(put("x:A y:B C D", "x", null, "D")));
        assertEquals("x:B y:C D A", text(put("x:A x:B y:C D", "", null, "A")));
    }

    @Test void theEntryItStandsInFrontOfSaysWhere() {
        assertEquals("x:A x:D x:B y:C", text(put("x:A x:B y:C D", "x", "B", "D")));
        assertEquals("C A B D", text(put("A B C D", "", "A", "C")));
        assertEquals("B C A D", text(put("A B C D", "", "D", "A")));
    }

    @Test void severalStayTogetherInTheirOrder() {
        assertEquals("x:D x:A x:C B", text(put("A B x:C D", "x", "C", "D", "A")));
    }

    @Test void anEntryThatMovesItselfMarksNoPlaceButTheNextOneThatStaysDoes() {
        assertEquals("A C B D", text(put("A B C D", "", "B", "C", "B")), "in front of D, behind A");
        assertEquals("A B C D", text(put("A B C D", "", "B", "B")), "where it stood");
        assertEquals("A B C D", text(put("A B C D", "", "D", "D")));
    }

    @Test void groupsKeepTheirOrderAlsoWithoutTheirFirstMember() {
        assertEquals("x:B y:C y:A", text(put("x:A x:B y:C", "y", null, "A")));
        assertEquals("y:C y:A y:B", text(put("x:A x:B y:C", "y", null, "A", "B")), "an empty group is gone");
        assertEquals("x:A y:B neu:C D", text(put("x:A y:B C D", " neu ", null, "C")), "a new one is the last");
    }

    @Test void whatWasNotThereJoinsAtThePlace() {
        assertEquals("x:A x:E x:B C", text(put("x:A x:B C", "x", "B", "E")));
        assertEquals("x:A x:B C E", text(put("x:A x:B C", "", null, "E")));
    }

    @Test void aMarkInAnotherGroupIsNone() {
        assertEquals("x:A x:D y:B C", text(put("x:A y:B C D", "x", "B", "D")));
    }

    @Test void nothingToPutChangesNothing() {
        Watchlist list = list("A B");
        assertSame(list, list.place(List.of(), WatchlistPlace.END));
    }

    @Test void theDaySinceWhichAValueIsWatchedMovesWithIt() {
        WatchlistEntry watched = entry("A", "").startingAt(LocalDate.of(2026, 12, 14), new BigDecimal("50"));
        Watchlist moved = new Watchlist("list", "Liste", List.of(watched, entry("B", "x"))).place(List.of(watched), WatchlistPlace.in("x"));
        assertEquals(Optional.of(LocalDate.of(2026, 12, 14)), moved.entries().getLast().since());
        assertEquals("x", moved.entries().getLast().group());
    }
}
