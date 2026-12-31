package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.briefing.SecurityNote;
import com.aresstack.aitrader.application.briefing.SecurityNotes;
import com.aresstack.aitrader.application.watchlist.Personal;
import com.aresstack.aitrader.application.watchlist.Watched;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.DemoDesk;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The advisors' tools for the watchlists: they say what the user sees, and what they do is on screen at once and can be taken back. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class WatchToolsInTheDemoTest {
    /** A Tuesday, a quarter to eight in Berlin: New York trades and one of the shares reports tonight. */
    private static final String EVENING = "2026-12-29T18:45:00Z";

    @TempDir Path home;
    private DemoDesk desk;

    @Test void anAdvisorKnowsAndFillsTheLists() throws Exception {
        try (DemoDesk opened = DemoDesk.open(home, EVENING)) {
            desk = opened;
            await("the watchlist is on screen", () -> onFx(() -> choice() != null && choice().getValue() != null));
            whatTheUserSees();
            aListNobodyHasOpened();
            aNewList();
            aNoteAndAWish();
            offTheList();
            withoutAWindow();
        }
    }

    @Test void beforeTheLoginTheLastPricesAreTold() throws Exception {
        try (DemoDesk opened = DemoDesk.signedOut(home)) {
            desk = opened;
            says(read(Map.of()), "Der Nutzer ist nicht angemeldet, das sind die letzten bekannten Kurse.", "Demo Bank AG (DEMOE1)");
        }
    }

    private void whatTheUserSees() throws Exception {
        Watchlist first = lists().getFirst();
        String told = read(Map.of());
        says(told, "„" + first.name() + "“ (" + first.entries().size() + " Werte, auf dem Bildschirm)", "Heute wichtig:", "- Demo Chemie AG (DEMOC1): ", "Sonst:");
        // The reason that stands in the row is told, and the change beside it.
        await("the row", () -> row("Demo Chemie AG").hint().isPresent() && row("Demo Chemie AG").change().isPresent());
        String why = row("Demo Chemie AG").hint().orElseThrow().detail();
        String line = told.lines().filter(each -> each.startsWith("- Demo Chemie AG")).findFirst().orElseThrow();
        says(line, why.split("[.\n]")[0]);
        assertTrue(line.contains("Nächster Termin: Zahlen"), line);
        // Prices go on while somebody reads.
        String percent = line.replaceFirst(".*?€, (\\S+) %.*", "$1");
        assertEquals(row("Demo Chemie AG").change().orElseThrow().doubleValue(), Double.parseDouble(percent.replace('−', '-').replace(',', '.')), 0.4, line);

        String cheap = read(Map.of("order", "cheap", "most", 3));
        assertEquals(3, cheap.lines().filter(each -> each.startsWith("- ")).count(), cheap);
        says(cheap, "- Demo Chemie AG", "unter dem Hoch dieser vier Wochen, üblich sind am Tag", "weitere Werte fehlen hier");
        says(read(Map.of("values", "Demo Chemie")), "Demo Chemie AG (WKN DEMOC1, ISIN ", "steht auf „" + first.name() + "“", "Kurs: ", "Verlauf: ", "Nächster Termin: Quartalszahlen am 12. Januar");
    }

    private void aListNobodyHasOpened() throws Exception {
        says(read(Map.of()), "füllen sich selbst: ", "„Zahlen diese Woche“, ");
        says(read(Map.of("list", "Zahlen diese Woche")), "„Zahlen diese Woche“ (", "füllt sich selbst: ", "Marlowick Motors (DMMLWK)", "Quartalszahlen heute");
    }

    private void aNewList() throws Exception {
        int before = lists().size();
        String told = desk.call("watchlist_add", Map.of("list", "Halbleiter", "values", "Pixelmoor Semiconductor, Lumoptic Devices, Quatschfirma"));
        says(told, "Die Liste „Halbleiter“ ist angelegt", "Pixelmoor Semiconductor (DMPXMR), Lumoptic Devices (DMLMOD)", "Nicht gefunden: „Quatschfirma“.");
        assertEquals(List.of("Pixelmoor Semiconductor", "Lumoptic Devices"), names("Halbleiter"));
        await("the user has it before them", () -> onFx(() -> choice().getValue().name()).equals("Halbleiter"));
        await("the way back is offered", () -> onFx(() -> desk.stage().getScene().lookup("#undo-hint") != null));
        desk.run(new WorkspaceCommand.Undo());
        assertEquals(before, lists().size(), "one step back and the list is gone");

        desk.call("watchlist_add", Map.of("list", "Halbleiter", "values", "Pixelmoor Semiconductor, Lumoptic Devices"));
        says(desk.call("watchlist_add", Map.of("list", "Halbleiter", "values", "Arvenix Systems, Lumoptic")), "Neu auf „Halbleiter“: Arvenix Systems (DMARVX).", "Stand schon darauf: Lumoptic Devices");
        assertEquals(List.of("Pixelmoor Semiconductor", "Lumoptic Devices", "Arvenix Systems"), names("Halbleiter"));
    }

    private void aNoteAndAWish() throws Exception {
        WatchlistEntry value = list("Halbleiter").entries().getFirst();
        says(desk.call("watchlist_note", Map.of("value", "Pixelmoor", "note", "Nach den Zahlen noch einmal ansehen.", "dictated", true, "wish", 200)),
                "Eingetragen bei Pixelmoor Semiconductor (DMPXMR): Wunschkurs 200,00 $", "als Notiz des Nutzers: „Nach den Zahlen noch einmal ansehen.“");
        Personal own = own(value);
        assertEquals("Nach den Zahlen noch einmal ansehen.", own.note());
        assertEquals(200, own.wish().price().intValue());
        back("Notiz und Wunschkurs eingetragen");
        await("both are gone", () -> own(value).wish() == null && own(value).note().isEmpty());

        // What an advisor thinks itself stands under its name, not among the user's own words.
        desk.call("watchlist_note", Map.of("value", "DMPXMR", "note", "Die Marge fällt seit zwei Quartalen."));
        assertEquals("", own(value).note());
        List<SecurityNote> notes = desk.services().find(SecurityNotes.class).orElseThrow().of(Watched.key(value));
        assertEquals(List.of("Die Marge fällt seit zwei Quartalen."), notes.stream().map(SecurityNote::text).toList());
        assertFalse(notes.getFirst().own());
    }

    private void offTheList() throws Exception {
        says(desk.call("watchlist_remove", Map.of("list", "Halbleiter", "values", "Arvenix Systems, Pixelmoor")), "Von „Halbleiter“ genommen: Arvenix Systems (DMARVX), Pixelmoor Semiconductor (DMPXMR).");
        assertEquals(List.of("Lumoptic Devices"), names("Halbleiter"));
    }

    /** Also with the watchlist put away the user sees at once what was made for them. */
    private void withoutAWindow() throws Exception {
        String panel = onFx(() -> desk.workspace().state().panels().stream().filter(each -> each.kind() == PanelKind.WATCHLIST).findFirst().orElseThrow().panelId());
        desk.run(new WorkspaceCommand.ShowTool(panel, false));
        await("it is put away", () -> onFx(() -> !desk.workspace().state().onScreen(desk.workspace().state().panel(panel).orElseThrow())));
        says(read(Map.of()), "Alle " + lists().size() + " eigenen Listen zusammen");
        desk.call("watchlist_add", Map.of("list", "Handel", "values", "Everthorn Retail"));
        await("the new list is on screen", () -> onFx(() -> desk.workspace().state().onScreen(desk.workspace().state().panel(panel).orElseThrow())
                && choice() != null && choice().getValue() != null && choice().getValue().name().equals("Handel")));
    }

    // ── What is there ──────────────────────────────────────────

    private String read(Map<String, Object> arguments) throws Exception {
        return desk.call("watchlist_read", arguments);
    }

    private static void says(String told, String... parts) {
        for (String part : parts) assertTrue(told.contains(part), "„" + part + "“ is missing in\n" + told);
    }

    private List<Watchlist> lists() {
        return desk.context().watchlists().all();
    }

    private Watchlist list(String name) {
        return lists().stream().filter(list -> list.name().equals(name)).findFirst().orElseThrow();
    }

    private List<String> names(String list) {
        return list(list).entries().stream().map(WatchlistEntry::instrumentName).toList();
    }

    private Personal own(WatchlistEntry value) throws Exception {
        return onFx(() -> WatchDesk.of(desk.context()).book().of(value));
    }

    @SuppressWarnings("unchecked")
    private ComboBox<ListChoice> choice() {
        return (ComboBox<ListChoice>) desk.stage().getScene().lookup("#watchlist-choice");
    }

    /** What the window knows about a value at the moment. */
    @SuppressWarnings("unchecked")
    private Watched row(String name) throws Exception {
        return onFx(() -> ((ListView<WatchRow>) desk.stage().getScene().lookup("#watchlist-lines")).getItems().stream()
                .filter(row -> !row.isHead() && row.entry().instrumentName().equals(name)).findFirst().orElseThrow().value());
    }

    /** Presses the way back on the card with this title. */
    private void back(String title) throws Exception {
        await("the card „" + title + "“", () -> onFx(() -> button(title).isPresent()));
        onFx(() -> {
            assertEquals("Rückgängig", button(title).orElseThrow().getText());
            button(title).orElseThrow().fire();
            return null;
        });
    }

    private Optional<ButtonBase> button(String title) {
        for (Node card : desk.stage().getScene().getRoot().lookupAll(".notice-card")) {
            if (card.lookupAll(".label").stream().anyMatch(label -> title.equals(((Labeled) label).getText()))) return Optional.of((ButtonBase) card.lookup(".notice-action"));
        }
        return Optional.empty();
    }
}
