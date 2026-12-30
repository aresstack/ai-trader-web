package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.world.CaseDirection;
import com.aresstack.aitrader.domain.world.WorldCase;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.ui.SearchField;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TabPane;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeTableView;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** The window "Weltlage" in the running program with the demo's data, used as a person does. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class WorldWindowTest {
    @TempDir static Path home;
    private static DemoDesk desk;
    private static WorldPanel panel;

    private interface Act {
        void run() throws Exception;
    }

    private static void fx(Act act) throws Exception {
        onFx(() -> {
            act.run();
            return null;
        });
    }

    @BeforeAll static void open() throws Exception {
        desk = DemoDesk.open(home);
        fx(() -> {
            desk.stage().setWidth(1700);
            desk.stage().setHeight(1000);
        });
        desk.run(new WorkspaceCommand.ActivatePerspective("world"));
        await("the window", () -> onFx(() -> desk.stage().getScene().lookup(".world-panel") != null));
        panel = onFx(() -> (WorldPanel) desk.stage().getScene().lookup(".world-panel").getUserData());
        await("the events", () -> onFx(() -> panel.view().entries().size() > 10));
    }

    @AfterAll static void close() throws Exception {
        if (desk != null) desk.close();
    }

    @BeforeEach void everything() throws Exception {
        fx(() -> {
            panel.globe().time().showDay(0);
            panel.filters().reset();
            type("-");
            type("");
            node("#world-tabs", TabPane.class).getSelectionModel().select(0);
        });
        await("all events", () -> onFx(() -> panel.list().rows().size() > 10));
    }

    // ── Hands and eyes ──────────────────────────────────────────

    private static <T extends Node> T node(String selector, Class<T> kind) {
        return kind.cast(panel.node().lookup(selector));
    }

    /** Into the text filter. */
    private static void type(String text) {
        node("#world-search", SearchField.class).setText(text);
    }

    /** Clicks the line with this title in the list of events. */
    @SuppressWarnings("unchecked") private static void click(String title) throws Exception {
        fx(() -> {
            ListView<CaseRow> list = (ListView<CaseRow>) node("#world-cases", ListView.class);
            CaseRow row = list.getItems().stream().filter(item -> item.title().equals(title)).findFirst().orElseThrow();
            list.requestFocus();
            list.getSelectionModel().select(row);
            Event.fireEvent(list, new MouseEvent(MouseEvent.MOUSE_CLICKED, 5, 5, 5, 5, MouseButton.PRIMARY, 1,
                    false, false, false, false, false, false, false, true, false, true, null));
        });
        await("the page of " + title, () -> onFx(() -> title.equals(node("#world-title", Label.class).getText())));
        await("its prices", () -> onFx(() -> panel.caseView().state().reaction() != null && !panel.caseView().state().loading()));
    }

    @SuppressWarnings("unchecked") private static TreeItem<ImpactRow> root() {
        return ((TreeTableView<ImpactRow>) node(".world-impact", TreeTableView.class)).getRoot();
    }

    /** What stands below a heading of the table. */
    private static List<ImpactRow> below(String heading) throws Exception {
        return onFx(() -> root().getChildren().stream().filter(item -> item.getValue().name().equals(heading)).findFirst().orElseThrow()
                .getChildren().stream().map(TreeItem::getValue).toList());
    }

    private static List<String> names(List<ImpactRow> rows) {
        return rows.stream().map(ImpactRow::name).toList();
    }

    private static List<String> titles() throws Exception {
        return onFx(() -> panel.list().rows().stream().map(CaseRow::title).toList());
    }

    /** Everything written in a part of the window. */
    private static String texts(String selector) throws Exception {
        return onFx(() -> node(selector, Node.class).lookupAll(".label").stream().filter(Label.class::isInstance)
                .map(label -> ((Label) label).getText()).collect(Collectors.joining("\n")));
    }

    // ── What the window is for ──────────────────────────────────

    @Test void aClickOnAnEventShowsTheOwnSharesTheAmericanIndustriesAndWhy() throws Exception {
        click("US-Zölle auf Halbleiter");

        List<ImpactRow> own = below("Deine Werte");
        assertEquals(List.of("Lumoptic Devices", "Pixelmoor Semiconductor", "Demo US Corp", "Marlowick Motors"), names(own));
        for (ImpactRow share : own) {
            assertTrue(share.price().endsWith("$"), share + " has a price: " + share.price());
            assertNotNull(share.since(), share + " has moved since the event began");
            assertFalse(share.priced().isEmpty(), share + ": already priced in?");
        }
        assertTrue(names(below("US-Branchen")).containsAll(List.of("Halbleiter", "Autohersteller")), names(below("US-Branchen")).toString());

        // The first own share is chosen, and beside it stands why the event reaches it.
        String why = texts(".reason-pane");
        assertTrue(why.contains("Lumoptic Devices"), why);
        for (String step : List.of("Vorgang", "Land", "Branche", "Firma", "Kurs")) assertTrue(why.contains(step), step + " in " + why);
        assertTrue(why.contains("wahrscheinlich") && why.contains("belegt"), "every step says how sure it is: " + why);
        assertTrue(onFx(() -> !node(".reason-pane", Node.class).lookupAll(".reason-source").isEmpty()), "and where that was read");
    }

    @Test void whatIfTheOtherWayRoundTurnsTheEffect() throws Exception {
        click("Ölpreis");
        ComboBox<CaseDirection> assumption = assumption();
        assertEquals(CaseDirection.TOWARDS, onFx(assumption::getValue), "at first the direction of the reports");
        assertEquals("↗ Rückenwind", producers());

        fx(() -> assumption.setValue(CaseDirection.BACK));
        await("the other direction", () -> onFx(() -> panel.caseView().state().impact().assumed() == CaseDirection.BACK));
        assertEquals("↘ Gegenwind", producers());

        // The assumption belongs to this event and is there again after a look at another one.
        click("Zinspolitik der Fed");
        click("Ölpreis");
        await("the assumption", () -> onFx(() -> panel.caseView().state().impact().assumed() == CaseDirection.BACK));
        fx(() -> assumption.setValue(CaseDirection.TOWARDS));
        await("the reported direction", () -> "↗ Rückenwind".equals(producers()));
    }

    /** What the oil price does to those who sell oil. */
    private static String producers() throws Exception {
        List<ImpactRow> industries = below("US-Branchen");
        return CaseText.effect(industries.stream().filter(row -> row.name().equals("Öl- und Gasförderer")).findFirst()
                .orElseThrow(() -> new AssertionError(names(industries).toString())).effect());
    }

    @SuppressWarnings("unchecked") private static ComboBox<CaseDirection> assumption() {
        return (ComboBox<CaseDirection>) node("#world-assumption", ComboBox.class);
    }

    @Test void theMoveIsMeasuredFromTheMomentTheUserChooses() throws Exception {
        click("US-Zölle auf Halbleiter");
        Double before = below("Deine Werte").get(0).since();
        ComboBox<?> since = onFx(() -> node("#world-since", ComboBox.class));
        assertTrue(onFx(() -> since.getItems().size() > 2), "the beginning, the last report and fixed periods");
        fx(() -> since.getSelectionModel().selectLast());
        await("other prices", () -> onFx(() -> !panel.caseView().state().loading() && panel.caseView().state().reaction() != null));
        Double month = below("Deine Werte").get(0).since();
        assertNotEquals(before, month);
        fx(() -> since.getSelectionModel().selectFirst());
        await("the first prices", () -> onFx(() -> before.equals(ImpactRow.findCompany(panel.caseView().table().rows(),
                panel.caseView().table().rows().get(0).children().get(0).company().company().isin()).orElseThrow().since())));
    }

    @Test void aClickOnACountryShowsItsEvents() throws Exception {
        int all = titles().size();
        // The click itself needs a picture of the globe; what it does is the same.
        fx(() -> {
            panel.globe().globe().select("FR");
            panel.filters().place("FR");
            type("-");
            type("");
        });
        await("fewer events", () -> titles().size() < all);
        List<String> france = titles();
        assertTrue(france.contains("Wahl in Frankreich"), france.toString());
        assertFalse(france.contains("Zinspolitik der Fed"), france.toString());
        assertEquals("Region: Frankreich", onFx(() -> node("#world-place", Button.class).getText()));
    }

    @Test void theNumberOnACountryIsWhatAClickOnItFinds() throws Exception {
        for (String code : List.of("US", "CN", "DE", "FR")) {
            int number = onFx(() -> panel.view().byCountry().getOrDefault(code, 0));
            fx(() -> {
                panel.filters().place(code);
                type("-");
                type("");
            });
            long running = onFx(() -> panel.list().rows().stream().filter(row -> row instanceof CaseRow.Event event
                    && event.entry().worldCase().state(panel.view().moment()) != WorldCase.State.QUIET).count());
            assertEquals(number, running, code);
        }
    }

    @Test void reportsAreReadInGerman() throws Exception {
        click("US-Zölle auf Halbleiter");
        fx(() -> node("#world-tabs", TabPane.class).getSelectionModel().select(1));
        String german = "USA wollen ab nächstem Monat 25 Prozent Zoll auf importierte Chips erheben";
        await("the German headline", () -> texts(".world-reports").contains(german));
        assertFalse(texts(".world-reports").contains("US to impose"), "and the English one is only in the tooltip");
    }

    @Test void nothingFoundLeadsBackToEverything() throws Exception {
        fx(() -> type("gibt es nicht"));
        await("an empty list", () -> titles().isEmpty());
        assertTrue(texts(".world-list").contains("Kein Vorgang passt zu den Filtern."));
        fx(() -> ((Button) panel.list().empty().lookup(".button")).fire());
        await("all events", () -> titles().size() > 10);
        assertEquals("", onFx(() -> node("#world-search", SearchField.class).getText()));
    }

    @Test void askedForAShareTheWindowShowsWhatReachesIt() throws Exception {
        WorldDesk world = desk.services().find(WorldDesk.class).orElseThrow();
        Company share = world.impact().company("Lumoptic Devices").orElseThrow();
        fx(() -> world.ask(share));
        await("the page of the share", () -> onFx(() -> panel.shareView().isVisible()));
        List<String> lines = titles();
        assertEquals("Lumoptic Devices", lines.get(0));
        assertTrue(lines.contains("US-Zölle auf Halbleiter"), lines.toString());
        assertEquals("Betrifft: Lumoptic Devices", onFx(() -> node("#world-subject", Button.class).getText()));

        // From there to one of the events: its page starts with this share.
        click("US-Zölle auf Halbleiter");
        assertEquals("Lumoptic Devices", onFx(() -> panel.caseView().table().selected().orElseThrow().name()));
    }

    @Test void aWindowOpenedAgainStandsAsItWasLeft() throws Exception {
        click("Ölpreis");
        WorldPanel again = onFx(() -> new WorldPanel(desk.services().find(WorldDesk.class).orElseThrow(), desk.context(), null));
        try {
            await("the event left open", () -> onFx(() -> again.list().selected() != null && again.list().selected().title().equals("Ölpreis")));
        } finally {
            fx(again::close);
        }
    }
}
