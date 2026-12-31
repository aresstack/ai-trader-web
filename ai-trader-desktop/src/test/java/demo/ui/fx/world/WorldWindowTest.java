package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.impact.IndustryGroups;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.world.CaseDirection;
import com.aresstack.aitrader.domain.world.MarketRegion;
import com.aresstack.aitrader.domain.world.WorldCase;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.ui.SearchField;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TabPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeTableView;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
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

    /** Clicks the line of the country's card that carries this name. */
    private static void clickCard(String name) throws Exception {
        String card = texts(".globe-card");
        fx(() -> {
            Node row = panel.node().lookupAll(".globe-card-link").stream()
                    .filter(link -> link.lookupAll(".globe-card-headline").stream().anyMatch(label -> name.equals(((Label) label).getText()))).findFirst()
                    .orElseThrow(() -> new AssertionError(name + " in " + card));
            Event.fireEvent(row, new MouseEvent(MouseEvent.MOUSE_CLICKED, 5, 5, 5, 5, MouseButton.PRIMARY, 1,
                    false, false, false, false, false, false, false, true, false, true, new PickResult(row, 5, 5)));
        });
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

    @Test void theEventSaysWhatItIsHeadingForAndAClickOpensTheCalendarThere() throws Exception {
        click("US-Zölle auf Halbleiter");
        assertEquals("Nächster Termin am Donnerstag, 5. März: Anhörung zu den US-Zöllen auf Halbleiter", nextDate());
        assertTrue(onFx(() -> node("#world-next-date", Hyperlink.class).getTooltip().getText()).contains("Danach:\nam Donnerstag, 19. März: Erste Stufe"),
                onFx(() -> node("#world-next-date", Hyperlink.class).getTooltip().getText()));
        String why = texts(".reason-pane");
        assertTrue(why.contains("Was ansteht\nAm Donnerstag, 5. März: Anhörung"), why);

        // Rate decisions and figures come from the calendar itself.
        click("Zinspolitik der Fed");
        assertEquals("Nächster Termin am Mittwoch, 18. März, um 19:00 Uhr: Protokoll der Fed", nextDate());
        // The oil countries have named no day, so there is nothing to open.
        click("Ölpreis");
        assertEquals("Nächster Termin voraussichtlich im Mai: OPEC+ entscheidet über die Fördermengen", nextDate());
        assertTrue(onFx(() -> node("#world-next-date", Hyperlink.class).getStyleClass().contains("bare")));

        click("Wahl in Frankreich");
        fx(node("#world-next-date", Hyperlink.class)::fire);
        await("the calendar", () -> onFx(() -> DemoDesk.control("events-detail", Node.class).isPresent()));
        await("the election in it", () -> onFx(() -> DemoDesk.control("events-detail", Node.class).orElseThrow().lookupAll(".label").stream()
                .anyMatch(label -> ((Label) label).getText().equals("Präsidentschaftswahl in Frankreich"))));
        String calendar = onFx(() -> desk.workspace().state().panels().stream().filter(open -> open.kind() == PanelKind.EVENT_CALENDAR).findFirst().orElseThrow().panelId());
        desk.run(new WorkspaceCommand.ClosePanel(calendar));
    }

    private static String nextDate() throws Exception {
        return onFx(() -> node("#world-next-date", Hyperlink.class).getText());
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
            panel.country("FR");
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
            fx(() -> panel.country(code));
            long running = onFx(() -> panel.list().rows().stream().filter(row -> row instanceof CaseRow.Event event
                    && event.entry().worldCase().state(panel.view().moment()) != WorldCase.State.QUIET).count());
            assertEquals(number, running, code);
        }
    }

    @Test void reportsAreReadInGerman() throws Exception {
        click("US-Zölle auf Halbleiter");
        fx(() -> node("#world-tabs", TabPane.class).getSelectionModel().select(1));
        String german = "USA wollen ab nächstem Monat 25 Prozent Zoll auf importierte Chips erheben";
        // Only what is on the screen is put into German, and this report is one of the older ones.
        fx(() -> {
            ListView<?> reports = node("#world-reports", ListView.class);
            reports.scrollTo(reports.getItems().size() - 1);
        });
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

        // On the globe stands where it is at home, and what it sells and buys in the world.
        GlobeArcs.Company drawn = onFx(() -> panel.globe().globe().arcs().shown());
        assertEquals("Lumoptic Devices", drawn.name());
        assertEquals(List.of("Taiwan: Einkauf 48 %", "China 22 %", "Taiwan 14 %"), drawn.ways().stream().map(way -> way.text().replace('\u00a0', ' ')).toList());
        assertEquals("Umsatz- und Lieferländer (2)", onFx(() -> panel.list().rows().get(0).lines().get(0)), "Taiwan counts once");

        // From there to one of the events: its page starts with this share.
        click("US-Zölle auf Halbleiter");
        assertEquals("Lumoptic Devices", onFx(() -> panel.caseView().table().selected().orElseThrow().name()));

        fx(() -> panel.filters().subjectChip().items().stream().filter(item -> String.valueOf(item.getText()).startsWith("Alle Vorgänge")).findFirst().orElseThrow().fire());
        assertEquals(GlobeArcs.Company.NONE, onFx(() -> panel.globe().globe().arcs().shown()), "about all events again there is no company on the globe");
    }

    /** From the menu of any security, and from an event another window has named. */
    @Test void everyShareAndEveryWarrantLeadsToTheWorldAroundIt() throws Exception {
        InstrumentActions menus = desk.services().find(InstrumentActions.class).orElseThrow();
        WorldOfShare around = desk.services().find(WorldOfShare.class).orElseThrow();
        assertFalse(around.knows(desk.instrument("DEMO-IX")), "an index is no company");
        assertTrue(onFx(() -> menus.items(new InstrumentActions.Target(desk.instrument("DEMO-IX"), null, null, PanelKind.WATCHLIST, null))).stream()
                .noneMatch(item -> "Weltlage zur Aktie".equals(item.getText())));

        fx(() -> menus.items(new InstrumentActions.Target(desk.instrument("DEMO-DC1"), null, null, PanelKind.WATCHLIST, null)).stream()
                .filter(item -> "Weltlage zur Aktie".equals(item.getText())).findFirst().orElseThrow().fire());
        await("the share behind the warrant", () -> onFx(() -> panel.shareView().isVisible()) && "Demo Industrie AG".equals(titles().get(0)));

        String event = onFx(() -> panel.view().entries().stream().filter(entry -> entry.worldCase().title().equals("Seltene Erden und kritische Rohstoffe")).findFirst().orElseThrow()
                .worldCase().id());
        fx(() -> around.show(desk.instrument("DEMO-LMOD"), event));
        await("the page of the event", () -> onFx(() -> panel.caseView().isVisible() && "Seltene Erden und kritische Rohstoffe".equals(node("#world-title", Label.class).getText())));
        assertEquals("Lumoptic Devices", onFx(() -> panel.caseView().table().selected().orElseThrow().name()));
        assertEquals("Betrifft: Lumoptic Devices", onFx(() -> node("#world-subject", Button.class).getText()));
        await("its line in the list from top to bottom", () -> onFx(() -> panel.list().revealed()));
    }

    @Test void theGlobeCanHaveTheWindowToItselfAndTheCardLeadsToTheEvents() throws Exception {
        Button turn = onFx(() -> node("#world-turn", Button.class));
        String before = onFx(() -> turn.getTooltip().getText());
        fx(turn::fire);
        try {
            await("the globe alone", () -> onFx(() -> !panel.list().isVisible() && panel.globe().getWidth() == panel.layout().getWidth()));
            assertNotEquals(before, onFx(() -> turn.getTooltip().getText()), "the button leads back");
            // The card of a country names its events now, because no list does.
            fx(() -> panel.globe().visit("TW"));
            await("the events of Taiwan", () -> texts(".globe-card").contains("US-Zölle auf Halbleiter"));
            assertFalse(onFx(() -> panel.layout().detailOpen()));
            clickCard("US-Zölle auf Halbleiter");
            await("its page beside the globe", () -> onFx(() -> panel.layout().detailOpen() && "US-Zölle auf Halbleiter".equals(node("#world-title", Label.class).getText())
                    && panel.globe().isVisible() && panel.globe().getWidth() * panel.globe().getHeight() < 0.8 * panel.layout().getWidth() * panel.layout().getHeight()));
            Button back = onFx(() -> (Button) panel.caseView().lookupAll(".icon-button").stream()
                    .filter(button -> "Zurück zur Weltkugel".equals(((Button) button).getTooltip().getText())).findFirst().orElseThrow());
            assertTrue(onFx(back::isVisible));
            fx(back::fire);
            await("the globe alone again", () -> onFx(() -> panel.globe().getHeight() == panel.layout().getHeight() && panel.globe().getWidth() == panel.layout().getWidth()));
            assertTrue(onFx(() -> desk.services().find(WorldDesk.class).orElseThrow().memory().state().look().alone()), "and the next start as well");
        } finally {
            fx(turn::fire);
        }
        await("list, globe and page", () -> onFx(() -> panel.list().isVisible() && panel.list().getWidth() > 100));
        assertFalse(texts(".globe-card").contains("US-Zölle auf Halbleiter"), "the list names them again");
    }

    // ── Together with other windows ─────────────────────────────

    /** What the title says the window is narrowed to; empty for nothing. A part without effect stands in brackets. */
    private static String chips(String id) throws Exception {
        return onFx(() -> List.of("#scope-place-" + id, "#scope-branch-" + id).stream().map(chip -> desk.stage().getScene().lookup(chip))
                .filter(chip -> chip != null && chip.isVisible()).map(Button.class::cast)
                .map(chip -> chip.getPseudoClassStates().stream().anyMatch(state -> state.getPseudoClassName().equals("unused")) ? "(" + chip.getText() + ")" : chip.getText())
                .collect(Collectors.joining(", ")));
    }

    private static String chip(String selector) throws Exception {
        return onFx(() -> node(selector, Button.class).getText());
    }

    @SuppressWarnings("unchecked") private static String shownIn(String choice) throws Exception {
        return onFx(() -> String.valueOf(((ComboBox<String>) desk.stage().getScene().lookup(choice)).getValue()));
    }

    @Test void theMarketOverviewAndTheGlobeGoByEachOther() throws Exception {
        String world = onFx(() -> desk.workspace().state().panelOfKind(PanelKind.WORLD).orElseThrow().panelId());
        String overview = Stagehand.get().open(PanelKind.INDICES.id(), "");
        ToggleButton map = onFx(() -> panel.globe().modeButton(panel.globe().mode()));
        try {
            // A region chosen there turns the globe and narrows the events here.
            Stagehand.get().set(overview, "Region", "Nord- und Südamerika");
            await("the events of America", () -> "Region: Nord- und Südamerika".equals(chip("#world-place")) && !titles().contains("Wahl in Frankreich"));
            assertTrue(onFx(() -> panel.globe().globe().marked()).containsAll(Set.of("US", "CA", "BR")));
            assertEquals("Nord- und Südamerika", chips(world));

            // An index is the country it stands for.
            Stagehand.get().select(overview, "Demo-US-Index", "Indizes");
            await("the globe turns to the USA", () -> onFx(() -> "US".equals(panel.globe().globe().selectedKey())));
            assertEquals("Region: USA", chip("#world-place"));
            assertEquals("Demo-US-Index", chips(world), "the title names what was chosen");

            // A click on a country of the globe narrows the overview; what it has nothing about it says.
            fx(() -> {
                panel.globe().globe().select("DE");
                panel.country("DE");
            });
            assertEquals("Region: Deutschland", chip("#world-place"), "at once, before anybody else knows");
            await("the German indexes", () -> "Deutschland".equals(shownIn("#market-country")));
            fx(() -> panel.country("FR"));
            await("none from France", () -> chips(overview).equals("(Frankreich)"));
            assertEquals("Frankreich", chips(world));

            // The same for an industry, both ways; the map shows where it is at home.
            await("the industries", () -> onFx(() -> !panel.globe().modeButton(GlobePane.Mode.INDUSTRIES).isDisabled()));
            Stagehand.get().set(overview, "Branche", "Technologie");
            await("technology", () -> "Branche: Technologie".equals(chip("#world-industry")));
            assertEquals(GlobePane.Mode.INDUSTRIES, onFx(() -> panel.globe().mode()));
            assertEquals("Frankreich, Technologie", chips(world));
            assertEquals("(Frankreich), Technologie", chips(overview), "a sector it lists itself is none it cannot show");
            fx(() -> panel.industry(IndustryGroups.bundled().named("Autos").orElseThrow()));
            await("cars there, too", () -> chips(overview).contains("Autos"));

            // One click in the title of either window shows everything again.
            fx(() -> ((Button) desk.stage().getScene().lookup("#scope-place-" + overview)).fire());
            await("the whole world", () -> "Region: Alle".equals(chip("#world-place")));
            fx(() -> ((Button) desk.stage().getScene().lookup("#scope-branch-" + world)).fire());
            await("all industries", () -> "Branche: Alle".equals(chip("#world-industry")) && chips(overview).isEmpty());
        } finally {
            fx(map::fire);
            desk.run(new WorkspaceCommand.ShowTool(overview, false));
        }
    }

    /** Whoever looks at Japan elsewhere and asks for a share here loses nothing there. */
    @Test void askedForAShareTheWindowLeavesTheOthersAsTheyAre() throws Exception {
        String world = onFx(() -> desk.workspace().state().panelOfKind(PanelKind.WORLD).orElseThrow().panelId());
        fx(() -> panel.country("JP"));
        await("it is told", () -> chips(world).equals("Japan"));
        WorldDesk asking = desk.services().find(WorldDesk.class).orElseThrow();
        fx(() -> asking.ask(asking.impact().company("Lumoptic Devices").orElseThrow()));
        await("the page of the share", () -> onFx(() -> panel.shareView().isVisible()));
        assertTrue(titles().contains("US-Zölle auf Halbleiter"), "from the whole world: " + titles());
        assertEquals("Region: Alle", chip("#world-place"));
        assertEquals("(Japan)", chips(world), "in grey");
        assertEquals("", onFx(() -> panel.globe().globe().selectedKey()), "the card of Japan has nothing to do with the share");
        assertEquals("Japan", onFx(() -> desk.workspace().scope().place().name()));
        assertEquals("Zu Lumoptic Devices zeigt das Fenster die Vorgänge der ganzen Welt.", onFx(() -> panel.outOfScope().get(MarketScope.Part.PLACE)));

        // About all events again it goes by the others again.
        fx(() -> panel.filters().subjectChip().items().stream().filter(item -> String.valueOf(item.getText()).startsWith("Alle Vorgänge")).findFirst().orElseThrow().fire());
        assertEquals("Region: Japan", chip("#world-place"));
        assertEquals("Japan", chips(world));
        fx(() -> panel.country(null));
        await("nothing is left", () -> chips(world).isEmpty() && onFx(() -> desk.workspace().scope().everything()));
    }

    /** As in every list: one click only marks, a double click hands the share to the linked windows. */
    @Test void aShareIsHandedToTheLinkedWindowsWithADoubleClick() throws Exception {
        click("US-Zölle auf Halbleiter");
        TreeTableView<?> table = onFx(() -> node(".world-impact", TreeTableView.class));
        String id = onFx(() -> desk.workspace().state().panelOfKind(PanelKind.WORLD).orElseThrow().panelId());
        assertEquals(0, Stagehand.get().picks(id, "Betroffene Werte"));
        assertTrue(onFx(() -> panel.caseView().table().company().isPresent()), "a share is marked");
        Stagehand.get().select(id, "Marlowick Motors", "Betroffene Werte");
        await("the linked windows show it", () -> onFx(() -> desk.workspace().selection("A").filter(chosen -> chosen.instrument().name().startsWith("Marlowick")).isPresent()));
        await("the row wears the frame", () -> onFx(() -> table.lookupAll(".tree-table-row-cell").stream()
                .anyMatch(row -> row.getPseudoClassStates().stream().anyMatch(state -> state.getPseudoClassName().equals("picked")))));
    }

    // ── Industries on the globe ─────────────────────────────────

    @Test void aChosenIndustryColoursTheGlobeAndNarrowsTheEvents() throws Exception {
        ToggleButton industries = onFx(() -> panel.globe().modeButton(GlobePane.Mode.INDUSTRIES));
        await("the industries", () -> onFx(() -> !industries.isDisabled()));
        ToggleButton before = onFx(() -> panel.globe().modeButton(panel.globe().mode()));
        Button turn = onFx(() -> node("#world-turn", Button.class));
        int all = titles().size();
        fx(turn::fire);
        try {
            await("the globe alone", () -> onFx(() -> panel.globe().getWidth() == panel.layout().getWidth()));
            Button chip = onFx(() -> node("#world-industry", Button.class));
            assertEquals("Branche: Alle", onFx(chip::getText));
            fx(() -> panel.filters().industryChip().items().stream().filter(item -> String.valueOf(item.getText()).startsWith("Autos")).findFirst().orElseThrow().fire());
            assertEquals("Branche: Autos", onFx(chip::getText));
            assertTrue(onFx(industries::isSelected), "the map shows where the industry is at home");
            await("fewer events", () -> titles().size() < all);
            assertTrue(titles().contains("US-Zölle auf Autos"), titles().toString());
            assertFalse(titles().contains("Wahl in Frankreich"), titles().toString());

            fx(() -> panel.country("DE"));
            await("its companies", () -> texts(".globe-card").contains("Mercedes-Benz"));
            assertTrue(texts(".globe-card").contains("Demo Automobil AG"), "the own ones first: " + texts(".globe-card"));
            assertFalse(texts(".globe-card").contains("Leitindex"), "nothing of the other maps");

            // From the card to another industry, and back to all of them.
            clickCard("Chemie");
            assertEquals("Branche: Chemie", onFx(chip::getText));
            await("the chemical companies", () -> texts(".globe-card").contains("BASF"));
            clickCard("Chemie");
            assertEquals("Branche: Alle", onFx(chip::getText));
            assertTrue(onFx(industries::isSelected), "the map stays");

            // A company of the demo leads to its chart; a real one cannot, and does not look as if it could.
            await("the large companies", () -> texts(".globe-card").contains("Große Firmen"));
            assertTrue(onFx(() -> panel.node().lookupAll(".globe-card-link").stream().flatMap(link -> link.lookupAll(".label").stream())
                    .noneMatch(label -> "SAP".equals(((Label) label).getText()))));
            clickCard("Demo Automobil AG");
            await("its chart", () -> onFx(() -> desk.workspace().state().panels().stream().filter(window -> window.kind() == PanelKind.CHART)
                    .anyMatch(window -> desk.workspace().state().selectionOf(window.panelId()).filter(chosen -> chosen.instrument().name().startsWith("Demo Automobil")).isPresent())));
        } finally {
            fx(turn::fire);
            fx(before::fire);
        }
    }

    @Test void theHeadlinesRunAlongTheTopAndAClickOpensTheReport() throws Exception {
        await("headlines", () -> onFx(() -> panel.ticker().shown().size() > 1));
        assertTrue(onFx(() -> panel.ticker().isVisible()));
        String first = onFx(() -> panel.ticker().shown().get(0));
        fx(() -> panel.ticker().click(0));
        await("the report among those of its event", () -> onFx(() -> panel.caseView().isVisible()
                && node("#world-tabs", TabPane.class).getSelectionModel().getSelectedIndex() == 1 && panel.caseView().chosenReport().isPresent()));
        String title = onFx(() -> node("#world-title", Label.class).getText());
        assertTrue(titles().contains(title), title + " for " + first);

        // Narrowed to a country it runs what is said about that country.
        fx(() -> panel.country("FR"));
        await("France only", () -> onFx(() -> panel.ticker().shown().stream().noneMatch(headline -> headline.equals(first))));
        // Whoever does not want it switches it off in the window's menu; the strip is gone, not empty.
        CheckMenuItem item = onFx(() -> (CheckMenuItem) panel.options().stream()
                .filter(option -> "Schlagzeilen oben durchlaufen lassen".equals(option.getText())).findFirst().orElseThrow());
        fx(() -> item.setSelected(false));
        assertFalse(onFx(() -> panel.ticker().isVisible() || panel.ticker().isManaged()));
        fx(() -> item.setSelected(true));
        assertTrue(onFx(() -> panel.ticker().isVisible()));
    }

    @Test void theCardOfTheTitleSaysWhichExchangesTradeAndWhatTheWindowKnows() throws Exception {
        await("prices and dates", () -> onFx(() -> {
            panel.titleCard();
            return panel.status().texts().stream().anyMatch(line -> line.contains("von 33 Leitindizes")) && panel.status().texts().stream().anyMatch(line -> line.contains("Termin"));
        }));
        List<String> lines = onFx(() -> panel.status().texts());
        assertEquals(3, lines.size(), lines.toString());
        assertTrue(lines.get(0).contains("laufende Vorgänge"), lines.toString());
        assertTrue(onFx(() -> panel.status().region(MarketRegion.EUROPE_AFRICA).getText()).startsWith("Europa & Afrika"));
        // Nothing of it stands on the globe any more.
        assertFalse(texts(".globe-hud").contains("offen"), texts(".globe-hud"));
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
