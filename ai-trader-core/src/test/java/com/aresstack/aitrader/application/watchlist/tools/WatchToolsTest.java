package com.aresstack.aitrader.application.watchlist.tools;

import com.aresstack.aitrader.application.briefing.SecurityNote;
import com.aresstack.aitrader.application.watchlist.NextDate;
import com.aresstack.aitrader.application.watchlist.WatchHint;
import com.aresstack.aitrader.application.watchlist.WatchHint.Symbol;
import com.aresstack.aitrader.application.watchlist.Watched;
import com.aresstack.aitrader.application.watchlist.Watching;
import com.aresstack.aitrader.application.watchlist.smart.SmartList.Order;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.aresstack.aitrader.application.watchlist.tools.InventedWorld.BANK;
import static com.aresstack.aitrader.application.watchlist.tools.InventedWorld.CHIP;
import static com.aresstack.aitrader.application.watchlist.tools.InventedWorld.ORE;
import static com.aresstack.aitrader.application.watchlist.tools.InventedWorld.SOFT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The watchlists as an advisor hears of them and changes them. */
class WatchToolsTest {
    private static final WatchHint TONIGHT = new WatchHint(WatchHint.TODAY, Symbol.DATE, "Zahlen heute Abend", "Quartalszahlen heute nach Handelsschluss."),
            LOW = new WatchHint(WatchHint.LOOK, Symbol.LOW, "Nah am Jahrestief", "Nur 1,2 % über dem Jahrestief."),
            HELD = new WatchHint(WatchHint.KNOW, Symbol.HOLDING, "Im Depot", "10 Stück im Depot.");

    private final InventedWorld world = new InventedWorld();

    @BeforeEach void prices() {
        world.knows(CHIP, "90", "94", List.of("120", "118", "110", "100", "94"), TONIGHT, HELD);
        world.knows(SOFT, "202", "200", List.of("199", "200", "201", "200"), new NextDate(Watching.TODAY.plusDays(20), "Zahlen am 5. Januar", ""));
        world.knows(ORE, "49.5", "50", List.of("51", "50", "51", "50"), LOW);
        world.knows(BANK, "30", "30", List.of());
    }

    private String told(String tool, Object... arguments) {
        return world.call(tool, arguments).replace('−', '-').replace('\u00a0', ' ').replace('\u202f', ' ');
    }

    private String refused(String tool, Object... arguments) {
        return assertThrows(IllegalArgumentException.class, () -> world.call(tool, arguments)).getMessage();
    }

    private static void says(String text, String... parts) {
        for (String part : parts) assertTrue(text.contains(part), () -> part + "\nis missing in:\n" + text);
    }

    private static void inThisOrder(String text, String... parts) {
        int at = -1;
        for (String part : parts) {
            int next = text.indexOf(part, at + 1);
            assertTrue(next > at, () -> part + "\ncomes too early or not at all in:\n" + text);
            at = next;
        }
    }

    // ── Reading ────────────────────────────────────────────────

    @Test void whatNeedsAttentionComesFirstWithItsReason() {
        world.front = "tech";
        assertEquals("""
                „Tech“ (2 Werte, auf dem Bildschirm)
                1 steigt, 1 fällt, im Mittel -1,6 %.
                Heute wichtig:
                - Demo Chip Corp (DEMO01): 90,00 $, -4,3 %. Quartalszahlen heute nach Handelsschluss. Im Depot. Vier Wochen -25 %, 25 % unter dem Jahreshoch, am Jahrestief.
                Sonst:
                - Demo Software AG (DEMO02): 202,00 €, +1 %. Vier Wochen +1,5 %, am Jahreshoch, 1,5 % über dem Jahrestief. Nächster Termin: Zahlen am 5. Januar.
                Weitere Listen: „Rohstoffe“ (1 Wert), „DEMO 40“ (1 Wert).""", told("watchlist_read"));
        says(told("watchlist_read", "list", "Rohstoffe"), "Heute braucht keiner davon Aufmerksamkeit.\n- Demo Erz SE", "Nur 1,2 % über dem Jahrestief.");
    }

    @Test void withoutAListOnScreenItIsTheStandardOneAndElseAllOfThem() {
        world.standard = "rohstoffe";
        says(told("watchlist_read"), "„Rohstoffe“ (1 Wert, Standardliste)");
        world.standard = null;
        String all = told("watchlist_read", "list", "meine Watchlist");
        inThisOrder(all, "Alle 2 eigenen Listen zusammen, 3 Werte: „Tech“, „Rohstoffe“", "Heute wichtig:", "Demo Chip Corp", "Steht auf „Tech“.", "Sonst:", "Demo Erz SE",
                "Steht auf „Rohstoffe“.", "Demo Software AG", "Weitere Listen: „DEMO 40“ (1 Wert).");
        world.front = "tech";
        says(told("watchlist_read", "list", "alle"), "Alle 2 eigenen Listen zusammen");
        assertEquals("Eine Liste „Autos“ gibt es nicht. Eigene Listen: „Tech“ (2 Werte, auf dem Bildschirm), „Rohstoffe“ (1 Wert); folgen einem Index: „DEMO 40“ (1 Wert).",
                refused("watchlist_read", "list", "Autos"));
    }

    @Test void whatHasBecomeCheapHasFallenFurtherThanItUsuallyMoves() {
        String cheap = told("watchlist_read", "list", "alle", "order", "cheap");
        inThisOrder(cheap, "Demo Chip Corp", "25 % unter dem Hoch dieser vier Wochen, üblich sind am Tag", "Demo Erz SE", "Demo Software AG");
        assertFalse(cheap.contains("Heute wichtig"), "the question was another one");
        // Whoever waits for a price wants to hear of it first when it is there.
        world.call("watchlist_note", "value", "Demo Erz", "wish", 49.5);
        inThisOrder(told("watchlist_read", "list", "alle", "order", "günstig"), "Demo Erz SE", "Wunschkurs 49,50 €, erreicht", "Demo Chip Corp");
        inThisOrder(told("watchlist_read", "list", "alle", "order", "gestiegen"), "Demo Software AG", "Demo Erz SE", "Demo Chip Corp");
        inThisOrder(told("watchlist_read", "list", "alle", "order", "date"), "Demo Software AG", "Demo Chip Corp");
        says(refused("watchlist_read", "order", "schön"), "Eine Reihenfolge „schön“ gibt es nicht. Es gibt: urgent, falling, rising, moving, cheap, date, wish, list.");
    }

    @Test void aLongListIsCutAndSaysSo() {
        says(told("watchlist_read", "list", "alle", "most", 1), "Demo Chip Corp", "2 weitere Werte fehlen hier; mit most siehst du mehr, mit values einzelne.");
    }

    @Test void aListThatFillsItselfIsToldAsItStandsOnScreen() {
        world.automatic.add(InventedWorld.filling("ideen", "Ideen", Order.GIVEN, 2, Symbol.HOLDING, SOFT, ORE, CHIP));
        world.automatic.add(InventedWorld.filling("bewegt", "Bewegt sich", Order.MOVE, 2, null, SOFT, ORE, CHIP));
        String ideas = told("watchlist_read", "list", "Ideen");
        inThisOrder(ideas, "„Ideen“ (2 Werte), füllt sich selbst: Was gerade Ideen ist.", "Demo Software AG", "Demo Erz SE");
        assertFalse(ideas.contains("Demo Chip Corp"), "the list shows two");
        inThisOrder(told("watchlist_read", "list", "bewegt sich"), "Demo Chip Corp", "Demo");
        world.automatic.add(InventedWorld.filling("depot", "Depot", Order.WINDOW, 9, null));
        says(told("watchlist_read", "list", "Depot"), "„Depot“ ist leer. Gerade ist nichts da.");
        says(told("watchlist_read"), "füllen sich selbst: „Ideen“ (3 Werte), „Bewegt sich“ (3 Werte), „Depot“ (leer).");
    }

    @Test void aboutSingleValuesThereIsEverything() {
        world.call("watchlist_note", "value", "DEMO01", "note", "Zahlen abwarten", "dictated", true, "wish", "85,00");
        world.call("watchlist_note", "value", "DEMO01", "note", "Die Marge fällt seit zwei Quartalen.");
        String about = told("watchlist_read", "values", "Demo Chip, DEMO04, Zwilling, Gibtesnicht");
        inThisOrder(about, "Demo Chip Corp (WKN DEMO01, ISIN XX000DEMO018), steht auf „Tech“", "Kurs: 90,00 $, -4,3 %, Demobörse", "Heute wichtig: Quartalszahlen heute nach Handelsschluss.",
                "Hinweis: 10 Stück im Depot.", "Wunschkurs 85,00 $, 5,6 % tiefer, eingetragen am", "Notiz von Berater vom", "„Die Marge fällt seit zwei Quartalen.“",
                "Demo Bank AG (WKN DEMO04, ISIN XX000DEMO042), steht auf „DEMO 40“",
                "„Zwilling“ ist nicht eindeutig: Demo Zwilling AG St. (XX000DEMO059), Demo Zwilling AG Vz. (XX000DEMO067). Nenn die ISIN.",
                "„Gibtesnicht“ steht auf keiner Liste und ist auch beim Broker nicht zu finden.");
        says(about, "Notiz des Nutzers vom", "„Zahlen abwarten“");
        says(refused("watchlist_read", "values", "a1,b2,c3,d4,e5,f6,g7,h8,i9"), "Mehr als 8 auf einmal gehen nicht, das sind 9.");
    }

    @Test void beforeTheLoginThePricesAreOldAndSayIt() {
        world.online = false;
        says(told("watchlist_read", "list", "Tech"), "Der Nutzer ist nicht angemeldet, das sind die letzten bekannten Kurse.");
        says(told("watchlist_read", "values", "Zwilling"), "„Zwilling“ steht auf keiner Liste, und die Suche geht gerade nicht: Es gibt keine Verbindung zum Broker.");
    }

    // ── Onto a list ────────────────────────────────────────────

    @Test void valuesJoinAListAndWhatIsInDoubtIsAskedAbout() {
        assertEquals("""
                Neu auf „Tech“: Demo Bank AG (DEMO04). Der Nutzer kann das mit „Rückgängig“ zurücknehmen.
                Stand schon darauf: Demo Chip Corp (DEMO01).
                Nicht eindeutig und deshalb nicht aufgenommen:
                - „Zwilling“: Demo Zwilling AG St. (XX000DEMO059), Demo Zwilling AG Vz. (XX000DEMO067)
                Ruf watchlist_add für die richtigen noch einmal mit der ISIN auf. Weißt du nicht, welcher gemeint ist, frag den Nutzer.
                Nicht gefunden: „Gibtesnicht“.""", told("watchlist_add", "list", "Techliste", "values", "Demo Chip, Demo Bank, Zwilling, Gibtesnicht"));
        assertEquals(List.of("auf tech: Demo Bank AG"), world.done);
        told("watchlist_add", "list", "Tech", "values", "XX000DEMO067", "group", "Vorzüge");
        assertEquals("auf tech: Vorzüge/Demo Zwilling AG Vz.", world.done.getLast());
    }

    @Test void aNumberThatBelongsToSomebodyElseThanTheNameBesideItIsDoubted() {
        String told = told("watchlist_add", "list", "Tech", "values", "Fremde Firma (XX000DEMO042), Demo Erz (DEMO03)");
        says(told, "Neu auf „Tech“: Demo Erz SE (DEMO03).", "- „Fremde Firma (XX000DEMO042)“: Demo Bank AG (XX000DEMO042)");
        assertEquals(List.of("auf tech: Demo Erz SE"), world.done);
        told("watchlist_add", "list", "Tech", "values", "XX000DEMO042");
        assertEquals("auf tech: Demo Bank AG", world.done.getLast());
    }

    @Test void groupsCanBeNamedInTheList() {
        told("watchlist_add", "list", "Geordnet", "values", "Chips:\nDemo Chip, DEMO02\nBanken:\nDemo Bank");
        assertEquals(List.of("neu Geordnet: Chips/Demo Chip Corp, Chips/Demo Software AG, Banken/Demo Bank AG"), world.done);
    }

    @Test void aNewNameMakesANewListTheUserHasBeforeThem() {
        assertEquals("Die Liste „Chiphersteller“ ist angelegt, der Nutzer hat sie vor sich. Darauf stehen 2 Werte: Demo Chip Corp (DEMO01), Demo Software AG (DEMO02). "
                + "Der Nutzer kann das mit „Rückgängig“ zurücknehmen.", told("watchlist_add", "list", "Chiphersteller", "values", "[\"Demo Chip\", \"Demo Software\"]"));
        assertEquals(List.of("neu Chiphersteller: Demo Chip Corp, Demo Software AG"), world.done);
        assertEquals("Chiphersteller", world.lists.getLast().name());
        assertEquals(world.lists.getLast().id(), world.front);
        assertEquals("Die leere Liste „Später“ ist angelegt, der Nutzer hat sie vor sich.", told("watchlist_add", "list", "„Später“"));
        says(told("watchlist_add", "list", "Autos", "values", "Gibtesnicht"), "Die Liste „Autos“ ist nicht angelegt, weil kein Wert dafür da ist.", "Nicht gefunden: „Gibtesnicht“.");
        assertEquals(2, world.done.size());
    }

    @Test void aNameLikeAnotherOneMakesNoSecondListByAccident() {
        says(refused("watchlist_add", "list", "Tech USA", "values", "Demo Bank"), "Eine Liste „Tech USA“ gibt es nicht, aber „Tech“.", "new_list=true");
        told("watchlist_add", "list", "Tech USA", "values", "Demo Bank", "new_list", true);
        assertEquals(List.of("neu Tech USA: Demo Bank AG"), world.done);
        says(refused("watchlist_add", "list", "Tech", "values", "Demo Bank", "new_list", true), "Eine Liste „Tech“ gibt es schon.");
        says(refused("watchlist_add", "values", "Demo Bank", "new_list", true), "Eine neue Liste braucht einen Namen.");
        says(refused("watchlist_add", "list", "Tech"), "Sag mit values, was auf „Tech“ soll.");
    }

    @Test void withoutAListItIsTheOneAStarMeans() {
        says(refused("watchlist_add", "values", "Demo Bank"), "Auf welche Liste? Eigene Listen: „Tech“ (2 Werte), „Rohstoffe“ (1 Wert)");
        world.front = "rohstoffe";
        told("watchlist_add", "values", "Demo Bank");
        world.standard = "tech";
        told("watchlist_add", "list", "meine Watchlist", "values", "Demo Bank");
        assertEquals(List.of("auf rohstoffe: Demo Bank AG", "auf tech: Demo Bank AG"), world.done);
        world.lists.removeIf(list -> list.index().isEmpty());
        world.standard = world.front = null;
        says(refused("watchlist_add", "values", "Demo Bank"), "Der Nutzer hat noch keine Watchlist. Gib mit list einen Namen an, dann entsteht sie.");
    }

    @Test void whatFillsItselfTakesNothing() {
        world.automatic.add(InventedWorld.filling("ideen", "Ideen", Order.GIVEN, 9, null, SOFT));
        says(refused("watchlist_add", "list", "Ideen", "values", "Demo Bank"), "„Ideen“ füllt sich selbst, darauf kann niemand Werte setzen.");
        says(refused("watchlist_add", "list", "DEMO 40", "values", "Demo Bank"), "„DEMO 40“ folgt ihrem Index, darauf kann niemand Werte setzen.");
        says(refused("watchlist_remove", "list", "DEMO 40", "values", "Demo Bank"), "„DEMO 40“ folgt ihrem Index, davon kann niemand Werte nehmen.");
    }

    @Test void withoutAConnectionNothingIsLookedUp() {
        world.online = false;
        assertEquals("Auf „Tech“ ist nichts dazugekommen.\nNicht nachgesehen: „Demo Bank“. Es gibt keine Verbindung zum Broker.", told("watchlist_add", "list", "Tech", "values", "Demo Bank"));
        assertEquals(List.of(), world.done);
    }

    @Test void whoeverAnswersTooLateIsNamed() {
        InventedWorld slow = new InventedWorld(task -> { });
        slow.lists.removeIf(list -> !list.id().equals("tech"));
        says(slow.call("watchlist_add", "values", "Demo Bank"), "Nicht rechtzeitig nachgesehen, versuch es damit gleich noch einmal: „Demo Bank“.");
        assertEquals(List.of(), slow.done);
    }

    // ── Off a list ─────────────────────────────────────────────

    @Test void valuesLeaveTheListTheyStandOn() {
        says(told("watchlist_remove", "values", "Demo Erz, Demo Bank"), "Von „Rohstoffe“ genommen: Demo Erz SE (DEMO03). Der Nutzer kann das mit „Rückgängig“ zurücknehmen.",
                "„Demo Bank“ steht auf keiner Liste des Nutzers.");
        says(told("watchlist_remove", "values", "Demo Chip", "list", "Rohstoffe"), "„Demo Chip“ steht nicht auf „Rohstoffe“, aber auf „Tech“.");
        says(told("watchlist_remove", "values", "Demo", "list", "Tech"), "„Demo“ passt auf mehrere Werte: Demo Chip Corp (DEMO01) und Demo Software AG (DEMO02). Nenn die WKN.");
        assertEquals(List.of("von rohstoffe: Demo Erz SE"), world.done);
        world.lists.add(new com.aresstack.aitrader.domain.Watchlist("zwei", "Zweite", List.of(InventedWorld.share(CHIP))));
        says(told("watchlist_remove", "values", "Demo Chip"), "Demo Chip Corp (DEMO01) steht auf „Tech“ und „Zweite“. Von welcher Liste? Nenn sie mit list.");
        world.front = "zwei";
        told("watchlist_remove", "values", "Demo Chip");
        assertEquals("von zwei: Demo Chip Corp", world.done.getLast());
    }

    // ── Writing something down ─────────────────────────────────

    @Test void whatTheUserDictatesIsTheirOwnNoteAndTheRestTheAdvisors() {
        assertEquals("Aufgeschrieben bei Demo Chip Corp (DEMO01) als Notiz des Nutzers: „Zahlen abwarten“", told("watchlist_note", "value", "Demo Chip", "note", "Zahlen abwarten", "dictated", true));
        assertEquals("Aufgeschrieben bei Demo Chip Corp (DEMO01) als Notiz von Berater: „Marge fällt“", told("watchlist_note", "value", "Demo Chip", "note", "Marge fällt"));
        assertEquals("Zahlen abwarten", world.book.of(InventedWorld.share(CHIP)).note(), "what stands in the list is what the user has said");
        assertEquals(List.of("Demo Chip Corp: Notiz eingetragen", "Demo Chip Corp: Notiz von Berater"), List.copyOf(world.cards.keySet()));
        world.cards.get("Demo Chip Corp: Notiz eingetragen").run();
        assertEquals(List.of("Marge fällt"), world.notes.of("XX000DEMO018").stream().map(SecurityNote::text).toList());
        says(told("watchlist_note", "value", "Demo Bank", "note", "Interessant"), "Der Wert steht auf keiner Liste des Nutzers.");
        says(refused("watchlist_note", "value", "Demo Chip"), "Sag dazu, was aufgeschrieben werden soll: note, wish oder alarm.");
    }

    @Test void aWishPriceIsWrittenDownAndCanBeTakenBack() {
        assertEquals("Eingetragen bei Demo Chip Corp (DEMO01): Wunschkurs 85,00 $, 5,6 % tiefer.", told("watchlist_note", "value", "DEMO01", "wish", "85,00"));
        assertEquals("Eingetragen bei Demo Chip Corp (DEMO01): Wunschkurs 80,00 $, 11 % tiefer, vorher 85,00 $.", told("watchlist_note", "value", "DEMO01", "wish", 80));
        says(told("watchlist_note", "value", "DEMO01", "wish", 40), "Das ist weit weg vom Kurs, 90,00 $. Frag nach, ob die Währung stimmt.");
        assertEquals("Der Wunschkurs von 40,00 $ bei Demo Chip Corp (DEMO01) ist gelöscht.", told("watchlist_note", "value", "DEMO01", "wish", 0));
        assertEquals("Bei Demo Chip Corp (DEMO01) stand kein Wunschkurs.", told("watchlist_note", "value", "DEMO01", "wish", 0));
        world.cards.get("Demo Chip Corp: Wunschkurs gelöscht").run();
        says(told("watchlist_read", "values", "DEMO01"), "Wunschkurs 40,00 $");
        says(refused("watchlist_note", "value", "DEMO01", "wish", -1), "Der Wunschkurs muss größer als null sein");
        says(refused("watchlist_note", "value", "DEMO02", "alarm", true), "steht kein Wunschkurs, auf den ein Alarm passt");
        says(refused("watchlist_note", "value", "DEMO01", "alarm", true), "Alarme gibt es in diesem Programm gerade nicht.");
    }

    @Test void noteAndPriceTogetherHaveOneWayBackThatTouchesNothingElse() {
        told("watchlist_note", "value", "Demo Chip", "note", "Zahlen abwarten", "dictated", true, "wish", 85);
        assertEquals(List.of("Demo Chip Corp: Notiz und Wunschkurs eingetragen"), List.copyOf(world.cards.keySet()));
        world.notes.add("XX000DEMO018", "Demo Chip Corp", SecurityNote.USER, "Doch gekauft");
        world.cards.values().iterator().next().run();
        assertEquals(List.of("Doch gekauft"), world.notes.of("XX000DEMO018").stream().map(SecurityNote::text).toList(), "written by the user meanwhile");
        Watched value = world.look(List.of(InventedWorld.share(CHIP))).getFirst();
        assertTrue(value.wish().isEmpty());
    }
}
