package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.application.watchlist.WatchHint;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings;
import com.aresstack.aitrader.domain.WatchlistPlace;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where rows go when they are let go, and what line, frame and words say about it before. */
class WatchLandingTest {
    private static final Set<String> ELSEWHERE = Set.of();

    private final WatchRow alpha = Rows.row("Alpha", "Technik", "100", "100"), beta = Rows.row("Beta", "Technik", "90", "100"),
            gamma = Rows.row("Gamma", "Handel", "103", "100"), delta = Rows.row("Delta", "", "99", "100");
    private final List<WatchRow> grouped = List.of(alpha, beta, gamma, delta);

    private static WatchLanding.Shown shown(List<WatchRow> rows, WatchOrder order, String... folded) {
        WatchlistSettings settings = order.in(WatchlistSettings.defaults());
        return new WatchLanding.Shown(WatchSection.of(rows, settings, row -> true), QuoteColumn.parse(settings.sortColumn()).orElse(null), Set.of(folded));
    }

    private static WatchLanding upper(WatchLanding.Shown shown, WatchRow at, String... from) {
        return WatchLanding.at(shown, at, false, Set.of(from));
    }

    private static WatchLanding lower(WatchLanding.Shown shown, WatchRow at, String... from) {
        return WatchLanding.at(shown, at, true, Set.of(from));
    }

    private static WatchRow head(WatchLanding.Shown shown, String group) {
        return shown.sections().stream().map(WatchSection::head).filter(head -> head.group().equals(group)).findFirst().orElseThrow();
    }

    private static void line(WatchLanding landing, String group, String before, WatchRow beside, boolean below) {
        assertEquals(new WatchlistPlace(group, before == null ? null : Rows.id(before)), landing.place());
        assertTrue(beside.same(landing.beside()), landing.toString());
        assertEquals(below, landing.below(), landing.toString());
    }

    @Test void aLineShowsThePlaceBetweenTwoRows() {
        WatchLanding.Shown shown = shown(grouped, WatchOrder.OWN);
        line(upper(shown, beta, ""), "Technik", "Beta", beta, false);
        line(lower(shown, alpha, ""), "Technik", "Beta", alpha, true);
        line(lower(shown, beta, ""), "Technik", null, beta, true);
        line(upper(shown, delta, "Technik"), "", "Delta", delta, false);
    }

    @Test void aFrameShowsTheGroupTheRowsJoin() {
        WatchLanding.Shown shown = shown(grouped, WatchOrder.OWN);
        assertEquals("Technik", upper(shown, beta, "").into());
        assertEquals("Technik", upper(shown, beta, "Technik", "Handel").into(), "one of them comes from another group");
        assertNull(upper(shown, beta, "Technik").into(), "they only change their place");
        assertEquals("Technik", WatchLanding.at(shown, beta, false, ELSEWHERE).into());
        assertEquals("", upper(shown, delta, "Technik").into(), "out of the group");
    }

    @Test void theTitleOfAGroupStandsForItsFirstPlaceAndForTheGroupWhereItIsFolded() {
        WatchLanding.Shown open = shown(grouped, WatchOrder.OWN);
        line(upper(open, head(open, "Technik"), ""), "Technik", "Alpha", head(open, "Technik"), true);

        WatchLanding.Shown shut = shown(grouped, WatchOrder.OWN, "Technik");
        WatchLanding into = upper(shut, head(shut, "Technik"), "");
        assertEquals(WatchlistPlace.in("Technik"), into.place(), "behind its last one, as nobody sees the others");
        assertNull(into.beside());
        assertEquals("Technik", into.into());
        WatchLanding there = upper(shut, head(shut, "Technik"), "Technik");
        assertFalse(there.possible());
        assertEquals("Steht schon in „Technik“.", there.words());
    }

    @Test void belowAllRowsNothingHasAGroup() {
        line(WatchLanding.at(shown(grouped, WatchOrder.OWN), null, false, Set.of("Technik")), "", null, delta, true);

        List<WatchRow> all = List.of(alpha, beta, gamma);
        WatchLanding first = WatchLanding.at(shown(all, WatchOrder.OWN), null, false, Set.of("Technik"));
        line(first, "", null, gamma, true);
        assertEquals("Ohne Gruppe", first.words(), "that title is not there yet");
        WatchLanding.Shown shut = shown(all, WatchOrder.OWN, "Handel");
        line(WatchLanding.at(shut, null, false, Set.of("Technik")), "", null, head(shut, "Handel"), true);
    }

    @Test void inASortedListOnlyTheGroupIsChosen() {
        WatchLanding.Shown shown = shown(grouped, WatchOrder.MOVE);
        WatchLanding into = upper(shown, gamma, "Technik");
        assertEquals(WatchlistPlace.in("Handel"), into.place());
        assertNull(into.beside(), "the order says where in it");
        assertEquals("Handel", into.into());
        WatchLanding there = upper(shown, alpha, "Technik");
        assertFalse(there.possible());
        assertEquals("Sortiert nach „Größte Bewegung“, der Platz liegt fest.", there.words());

        List<WatchRow> plain = List.of(Rows.row("Chemie", "", "100", "100"), Rows.row("Auto", "", "90", "100"));
        assertFalse(upper(shown(plain, WatchOrder.NAME), plain.getFirst(), "").possible());
        WatchLanding joins = WatchLanding.at(shown(plain, WatchOrder.NAME), plain.getFirst(), false, ELSEWHERE);
        assertEquals(WatchlistPlace.END, joins.place(), "what is new can be put there all the same");
        assertEquals("", joins.into(), "a frame around everything");
    }

    @Test void whatIsUrgentStandsAboveTheUsersOwnOrder() {
        WatchRow chemie = Rows.row("Chemie", "", "100", "100"), auto = Rows.row("Auto", "", "90", "100", WatchHint.ACT, "Alarm ausgelöst"),
                pharma = Rows.row("Pharma", "", "99", "100", WatchHint.ACT, "Alarm ausgelöst"), bank = Rows.row("Bank", "", "99", "100");
        WatchLanding.Shown shown = shown(List.of(chemie, auto, bank, pharma), WatchOrder.URGENT);
        assertEquals(List.of(auto, pharma, chemie, bank), shown.sections().getFirst().rows());
        for (WatchRow urgent : List.of(auto, pharma)) line(upper(shown, urgent, ""), "", "Chemie", pharma, true);
        line(upper(shown, bank, ""), "", "Bank", bank, false);
        assertEquals(Set.of(Rows.id("Chemie"), Rows.id("Bank")), shown.settled());
        line(upper(shown(List.of(auto, pharma), WatchOrder.URGENT), auto, ""), "", null, pharma, true);
    }

    @Test void whatIsUrgentInAListWithGroupsHasASectionThatFillsItself() {
        WatchRow auto = Rows.row("Auto", "Technik", "90", "100", WatchHint.ACT, "Alarm ausgelöst");
        WatchLanding.Shown shown = shown(List.of(alpha, auto, gamma), WatchOrder.URGENT);
        WatchLanding own = upper(shown, auto, "Handel");
        assertFalse(own.possible());
        assertEquals("„Heute wichtig“ füllt sich selbst.", own.words());
        WatchLanding joins = WatchLanding.at(shown, head(shown, WatchSection.URGENT), false, ELSEWHERE);
        assertEquals(WatchlistPlace.END, joins.place(), "a value from elsewhere joins the list wherever it is let go");
        assertEquals("Ohne Gruppe", joins.words());
    }

    @Test void anEmptyListTakesEverything() {
        WatchLanding landing = WatchLanding.at(shown(List.of(), WatchOrder.URGENT), null, false, ELSEWHERE);
        assertEquals(WatchlistPlace.END, landing.place());
        assertNull(landing.beside());
        assertEquals("", landing.into());
    }
}
