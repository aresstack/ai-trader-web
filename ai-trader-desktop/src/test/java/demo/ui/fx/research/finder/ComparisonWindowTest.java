package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.finder.ComparisonSheet.Cell;
import demo.ui.fx.research.finder.ComparisonTable.Column;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The window with several products beside each other in the running program: filled at once, and then in the user's hands. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ComparisonWindowTest extends FinderProgram {
    private Runnable back;

    /** Every test begins as on the first day. */
    @BeforeEach void afresh() throws Exception {
        back = onFx(() -> shared().rehearse(true));
    }

    @AfterEach void backToTheUsersOwn() throws Exception {
        onFx(() -> {
            back.run();
            return null;
        });
    }

    private static FinderDesk shared() {
        return desk.services().find(FinderDesk.class).orElseThrow();
    }

    // ── The user ────────────────────────────────────────────────

    private static ComparisonView window(String panel) {
        return (ComparisonView) desk.stage().getScene().getRoot().lookup("#comparison-" + panel);
    }

    private static <T> T now(String panel, Function<ComparisonView, T> question) throws Exception {
        return onFx(() -> question.apply(window(panel)));
    }

    private static boolean such(String panel, Predicate<ComparisonView> question) throws Exception {
        return onFx(() -> question.test(window(panel)));
    }

    /** Waits until nothing is on its way any more, and gives the products without the share itself. */
    private static List<Column> products(String panel) throws Exception {
        await("the products stand beside each other", () -> onFx(() -> window(panel) != null && window(panel).settled() && !window(panel).table().columns().isEmpty()));
        return now(panel, view -> view.table().columns().stream().filter(column -> column.slot() != Compared.SHARE).toList());
    }

    private static List<String> keys(String panel) throws Exception {
        return products(panel).stream().map(Column::key).toList();
    }

    private static String cell(String panel, String product, Question question) throws Exception {
        return now(panel, view -> view.table().cell(product, question).map(Cell::text).orElse("nothing"));
    }

    /** A click on the answer of a product to a question. */
    private static void click(String panel, String product, Question question) throws Exception {
        now(panel, view -> {
            view.table().reveal(product, question.label());
            Bounds place = view.table().area(product, question.label());
            Point2D middle = view.table().localToScene(place.getCenterX(), place.getCenterY());
            Node figure = view.table().lookupAll(".figure").stream().filter(node -> node.isVisible() && node.localToScene(node.getBoundsInLocal()).getMinY() <= middle.getY() && node.localToScene(node.getBoundsInLocal()).getMaxY() >= middle.getY()
                    && Math.abs(node.localToScene(node.getBoundsInLocal()).getMinX() - view.table().localToScene(place).getMinX()) < 20).findFirst().orElseThrow();
            for (var kind : List.of(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)) mouse(figure, kind, new Point2D(2, 4));
            return null;
        });
        products(panel);
    }

    private static void key(String panel, KeyCode code) throws Exception {
        now(panel, view -> {
            view.table().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
            return null;
        });
        products(panel);
    }

    private static void away(String panel, String product) throws Exception {
        now(panel, view -> {
            ((ButtonBase) view.table().lookup("#comparison-away-" + product)).fire();
            return null;
        });
        products(panel);
    }

    /** What the plus offers. */
    private static List<MenuItem> offered(String panel) throws Exception {
        now(panel, view -> {
            ((ButtonBase) view.table().lookup("#comparison-add")).fire();
            return null;
        });
        await("something is offered", () -> such(panel, view -> view.settled() && view.offered().isShowing()));
        return now(panel, view -> List.copyOf(view.offered().getItems()));
    }

    private static void pick(String panel, MenuItem item) throws Exception {
        now(panel, view -> {
            item.fire();
            view.offered().hide();
            return null;
        });
        products(panel);
    }

    private static String shownBelow(String panel) throws Exception {
        return now(panel, view -> ((Label) view.chosen().lookup(".heading")).getText());
    }

    // ── What he sees ────────────────────────────────────────────

    @Test void itBeginsWithAChoiceAndSaysWhichIsBestForWhat() throws Exception {
        String panel = open(PanelKind.PRODUCT_COMPARISON, desk.instrument(SHARE));
        List<Column> products = products(panel);
        assertEquals(3, products.size());
        assertEquals(3, products.stream().map(Column::kind).distinct().count(), "One of every kind is more of a choice than three of one.");
        assertTrue(products.stream().allMatch(column -> column.how().equals("Vorschlag") && column.doubts().isEmpty()), products.toString());
        assertEquals("Produktvergleich – " + desk.instrument(SHARE).name(), now(panel, view -> view.titleProperty().getValue()));
        String verdict = now(panel, ComparisonView::verdict);
        assertTrue(verdict.matches("Kommt es wie erwartet, bringt „.+“ am meisten: \\+[\\d.,]+ €\\. .+"), verdict);

        // The table, the picture and the sentence below speak of the same purchase.
        Column first = products.getFirst();
        List<PayoffLegend.Entry> legend = now(panel, view -> view.payoff().legend().entries());
        assertEquals(4, legend.size(), "The share itself stands beside them to measure them by.");
        for (Column product : products) {
            assertEquals(cell(panel, product.key(), Question.TARGET), legend.stream().filter(entry -> entry.key().equals(product.key())).findFirst().orElseThrow().result());
        }
        assertTrue(legend.getFirst().chosen());
        String story = now(panel, view -> ((Label) view.chosen().lookup("#finder-story")).getText());
        assertTrue(story.contains("verlierst du etwa " + cell(panel, first.key(), Question.BAD).substring(1)), story);
        assertFalse(such(panel, view -> view.chosen().lookup("#finder-practise").isDisabled()));
        desk.shot("comparison.png");
    }

    @Test void aClickOrAnArrowKeyChoosesAProduct() throws Exception {
        String panel = open(PanelKind.PRODUCT_COMPARISON, desk.instrument(SHARE));
        List<Column> products = products(panel);
        String first = shownBelow(panel);
        click(panel, products.get(1).key(), Question.COSTS);
        assertEquals(products.get(1).key(), now(panel, view -> view.table().chosen()));
        assertNotEquals(first, shownBelow(panel));
        assertTrue(such(panel, view -> view.payoff().legend().entries().get(1).chosen()), "The picture brings its line forward.");
        assertEquals(keys(panel), products.stream().map(Column::key).toList(), "Nothing moves.");
        key(panel, KeyCode.LEFT);
        assertEquals(first, shownBelow(panel));
        key(panel, KeyCode.LEFT);
        assertEquals(first, shownBelow(panel), "There is nothing further to the left.");
        key(panel, KeyCode.END);
        assertEquals(products.getLast().key(), now(panel, view -> view.table().columns().get(2).key()));
        key(panel, KeyCode.HOME);
        assertEquals(products.getFirst().key(), now(panel, view -> view.table().chosen()));
    }

    @Test void whoeverPutsThemTogetherHimselfGetsNothingMoreByItself() throws Exception {
        String panel = open(PanelKind.PRODUCT_COMPARISON, desk.instrument(SHARE));
        List<String> suggested = keys(panel);
        away(panel, suggested.get(1));
        assertEquals(List.of(suggested.get(0), suggested.get(2)), keys(panel));
        assertTrue(products(panel).stream().allMatch(column -> column.how().isEmpty()), "He left them there, so they are his.");
        assertEquals(2, onFx(() -> shared().held(desk.instrument(SHARE)).size()));

        // Another target changes the figures, not the choice.
        String before = cell(panel, suggested.getFirst(), Question.TARGET);
        onFx(() -> {
            Instrument share = desk.instrument(SHARE);
            shared().say(share, shared().opinion(share).withDays(60));
            return null;
        });
        await("the figures are for the other day", () -> !cell(panel, suggested.getFirst(), Question.TARGET).equals(before));
        assertEquals(List.of(suggested.get(0), suggested.get(2)), keys(panel));

        List<MenuItem> offered = offered(panel);
        assertTrue(offered.getFirst().getText().matches(".+: [+−][\\d.,]+ € am Ziel"), offered.getFirst().getText());
        assertEquals(List.of("Optionsscheine durchsuchen …", "Zertifikate durchsuchen …"), offered.subList(offered.size() - 2, offered.size()).stream().map(MenuItem::getText).toList());
        pick(panel, offered.getFirst());
        assertEquals(3, keys(panel).size());
        assertEquals(keys(panel).getLast(), now(panel, view -> view.table().chosen()), "What was added is what he wants to look at.");
        assertEquals(3, products(panel).stream().map(Column::slot).distinct().count());

        // Down to one: that one stays, whatever else goes.
        away(panel, keys(panel).get(2));
        away(panel, keys(panel).get(1));
        assertEquals(1, products(panel).size());
        assertFalse(products(panel).getFirst().leaves());
    }

    @Test void moreThanFiveDoNotFit() throws Exception {
        String panel = open(PanelKind.PRODUCT_COMPARISON, desk.instrument(SHARE));
        while (keys(panel).size() < Lineup.MOST) pick(panel, offered(panel).getFirst());
        List<MenuItem> offered = offered(panel);
        assertTrue(offered.getFirst().isDisable());
        assertEquals("Mehr als fünf Produkte passen nicht nebeneinander", offered.getFirst().getText());
        now(panel, view -> {
            view.offered().hide();
            return null;
        });
        assertEquals(5, products(panel).stream().map(Column::slot).distinct().count(), "Every product has a colour of its own.");
        desk.shot("comparison-five.png");
    }

    @Test void whatIsLookedAtAndKeptInTheSearchStandsHere() throws Exception {
        Instrument share = desk.instrument(SHARE);
        String finder = open(PanelKind.WARRANTS, share);
        List<ProductRow> found = found(finder).stream().filter(ProductRow::buyable).toList();
        String kept = found.get(0).key(), looked = found.get(2).key();
        in(finder, view -> view.table().choose(kept));
        in(finder, view -> {
            view.table().getContextMenu().getItems().stream().filter(item -> "finder-keep".equals(item.getId())).findFirst().orElseThrow().fire();
            return null;
        });
        in(finder, view -> view.table().choose(looked));
        await("the picture shows both", () -> is(finder, view -> view.payoff().settled() && view.payoff().legend().entries().size() == 3));
        press(finder, "finder-payoff-compare");
        await("the comparison opens", () -> onFx(() -> desk.workspace().state().panels().stream().anyMatch(state -> state.kind() == PanelKind.PRODUCT_COMPARISON)));
        String panel = onFx(() -> desk.workspace().state().panels().stream().filter(state -> state.kind() == PanelKind.PRODUCT_COMPARISON).findFirst().orElseThrow().panelId());
        opened.add(panel);
        desk.run(new WorkspaceCommand.MaximizePanel(panel, true));
        List<Column> products = products(panel);
        assertEquals(List.of(kept, looked), products.subList(0, 2).stream().map(Column::key).toList());
        assertEquals("Vorschlag", products.get(2).how(), "One chosen product and one that is only looked at leave room for a suggestion.");
        assertTrue(is(finder, view -> view.payoff().legend().entries().stream().anyMatch(entry -> entry.key().equals(kept) && entry.slot() == products.getFirst().slot())), "The same colour in every window.");
    }

    @Test void anotherExpectationBringsOtherSuggestions() throws Exception {
        String panel = open(PanelKind.PRODUCT_COMPARISON, desk.instrument(SHARE));
        List<String> rising = keys(panel);
        now(panel, view -> {
            @SuppressWarnings("unchecked") ComboBox<View> direction = (ComboBox<View>) view.sentence().lookup("#finder-view");
            direction.setValue(View.FALLS);
            return null;
        });
        await("other products", () -> !keys(panel).equals(rising));
        List<Column> falling = products(panel);
        assertTrue(falling.stream().noneMatch(column -> column.kind().equals("Call") || column.kind().equals("Turbo Long")), falling.toString());
        assertTrue(falling.stream().allMatch(column -> column.doubts().isEmpty()), falling.toString());
        assertEquals(View.FALLS, onFx(() -> shared().opinion(desk.instrument(SHARE)).view()), "The search windows speak of the same expectation.");
    }

    @Test void whoeverTurnsBackToAnIssuerSeesItsProductsAgain() throws Exception {
        String panel = open(PanelKind.PRODUCT_COMPARISON, desk.instrument(SHARE));
        List<String> first = of(panel, "Musterbank"), others = of(panel, "Beispiel Securities");
        assertTrue(first.stream().noneMatch(others::contains), first + " and " + others);
        assertEquals(first, of(panel, "Musterbank"), "What was found a moment ago stands there again, not the products of the issuer in between.");
    }

    /** The products beside each other once only those of this issuer are looked for. */
    private static List<String> of(String panel, String issuer) throws Exception {
        onFx(() -> {
            shared().issuer(issuer);
            return null;
        });
        List<Column> products = products(panel);
        assertTrue(products.stream().allMatch(column -> column.tip().contains(issuer)), "Products of " + issuer + " are wanted: " + products);
        return products.stream().map(Column::key).toList();
    }

    @Test void whatALessonLooksAtStaysWithTheLesson() throws Exception {
        String finder = open(PanelKind.WARRANTS, desk.instrument(SHARE));
        List<ProductRow> found = found(finder).stream().filter(ProductRow::buyable).toList();
        // No window is about this share, so only what is remembered counts.
        Instrument share = desk.instrument("DEMO-QNDL");
        List<String> looked = onFx(() -> {
            shared().look(FinderKind.WARRANTS, share, found.get(0).product(), 0);
            Runnable home = shared().rehearse(false);
            shared().look(FinderKind.WARRANTS, share, found.get(1).product(), 1);
            home.run();
            return shared().looked(share).stream().map(FinderDesk.Held::key).toList();
        });
        assertEquals(List.of(found.get(0).key()), looked);
    }

    @Test void theWindowFollowsTheDeskAndKnowsWhatWasThere() throws Exception {
        String panel = desk.run(WorkspaceCommand.OpenPanel.fresh(PanelKind.PRODUCT_COMPARISON));
        opened.add(panel);
        desk.run(new WorkspaceCommand.MaximizePanel(panel, true));
        Instrument one = desk.instrument("DEMO-QNDL"), two = desk.instrument("DEMO-NBSC");
        desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, one));
        await("the first share", () -> onFx(() -> window(panel) != null && one.sameAs(window(panel).share())));
        List<String> first = keys(panel);
        desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, two));
        await("the second share", () -> such(panel, view -> two.sameAs(view.share())));
        List<String> second = keys(panel);
        assertTrue(first.stream().noneMatch(second::contains));
        List<String> atOnce = now(panel, view -> {
            view.follow(one);
            return view.table().columns().stream().filter(column -> column.slot() != Compared.SHARE).map(Column::key).toList();
        });
        assertEquals(first, atOnce, "Nobody waits twice for the same.");
        assertEquals(first, keys(panel));
    }

    @Test void theProductItIsOpenedWithComesFirst() throws Exception {
        Instrument share = desk.instrument(SHARE);
        String finder = open(PanelKind.WARRANTS, share);
        ProductRow third = found(finder).stream().filter(ProductRow::buyable).toList().get(2);
        Instrument product = in(finder, view -> {
            view.table().choose(third.key());
            return desk.context().overview().findInstruments(third.product().product().wkn()).instruments().getFirst();
        });
        desk.run(new WorkspaceCommand.ClosePanel(finder));
        // Nobody has looked at anything any more, only the product itself is known.
        back.run();
        back = onFx(() -> shared().rehearse(true));
        String panel = open(PanelKind.PRODUCT_COMPARISON, product);
        List<Column> products = products(panel);
        assertEquals(third.key(), products.getFirst().key());
        assertEquals("", products.getFirst().how());
        assertEquals(3, products.size());
        assertEquals(share.name(), now(panel, view -> view.share().name()));
    }

    @Test void severalHitsOfTheProvidersListStandBesideEachOther() throws Exception {
        onFx(() -> {
            shared().criteria(FinderKind.WARRANTS, true);
            return null;
        });
        open(PanelKind.WARRANTS, desk.instrument(SHARE));
        await("the list is there", () -> onFx(() -> criteria() != null && !criteria().isBusy() && criteria().shown() != null));
        List<DerivativeHit> marked = onFx(() -> {
            var table = criteria().hits().table();
            table.getSelectionModel().clearSelection();
            table.getSelectionModel().selectIndices(0, 3, 6);
            List<DerivativeHit> chosen = List.copyOf(criteria().hits().several());
            table.getContextMenu().getItems().stream().filter(item -> "Vergleichen".equals(item.getText())).findFirst().orElseThrow().fire();
            return chosen;
        });
        await("the comparison opens", () -> onFx(() -> desk.workspace().state().panels().stream().anyMatch(state -> state.kind() == PanelKind.PRODUCT_COMPARISON)));
        String panel = onFx(() -> desk.workspace().state().panels().stream().filter(state -> state.kind() == PanelKind.PRODUCT_COMPARISON).findFirst().orElseThrow().panelId());
        opened.add(panel);
        desk.run(new WorkspaceCommand.MaximizePanel(panel, true));
        await("the marked hits", () -> products(panel).size() == 3 && products(panel).stream().allMatch(column -> column.how().isEmpty()));
        assertEquals(marked.stream().map(DerivativeHit::wkn).sorted().toList(), products(panel).stream().map(Column::number).sorted().toList());
        for (Column product : products(panel)) assertNotEquals("nothing", cell(panel, product.key(), Question.TARGET));
    }

    private static CriteriaView criteria() {
        return (CriteriaView) desk.stage().getScene().getRoot().lookupAll(".criteria").stream().filter(CriteriaView.class::isInstance).findFirst().orElse(null);
    }

    @Test void anAdvisorFindsEveryProductAndEveryAnswer() throws Exception {
        String panel = open(PanelKind.PRODUCT_COMPARISON, desk.instrument(SHARE));
        Column second = products(panel).get(1);
        List<String> missing = now(panel, view -> {
            Presentable shown = view.presentable();
            List<String> wrong = new ArrayList<>();
            for (String id : List.of(second.key(), "Schlechter Fall", "Schlechter Fall · " + second.key(), "Auszahlungsbild", "payoff:" + second.key())) {
                if (shown.all().stream().noneMatch(item -> item.id().equals(id))) wrong.add(id + " is not named");
                else if (shown.show(id).map(spot -> spot.area().get() == null || spot.area().get().getWidth() < 1).orElse(true)) wrong.add(id + " has no place");
            }
            shown.release();
            return wrong;
        });
        assertEquals(List.of(), missing);
        String bad = now(panel, view -> view.presentable().items().stream().filter(item -> item.id().equals("Schlechter Fall")).findFirst().orElseThrow().text());
        assertTrue(bad.contains(second.name() + " " + cell(panel, second.key(), Question.BAD)) && bad.contains("(am besten)"), bad);
    }

    @Test void theMenuOfAProductKnowsTheComparison() throws Exception {
        String panel = open(PanelKind.PRODUCT_COMPARISON, desk.instrument(SHARE));
        List<String> before = keys(panel);
        List<String> entries = now(panel, view -> {
            Point2D at = view.table().localToScreen(200, 60);
            view.table().fireEvent(new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 200, 60, at.getX(), at.getY(), false, null));
            var menu = view.table().menu();
            assertTrue(menu.isShowing());
            List<String> texts = menu.getItems().stream().filter(MenuItem::isVisible).filter(item -> !(item instanceof SeparatorMenuItem)).map(MenuItem::getText).toList();
            menu.getItems().stream().filter(item -> "comparison-keep".equals(item.getId())).findFirst().orElseThrow().fire();
            menu.hide();
            return texts;
        });
        assertTrue(entries.containsAll(List.of("Üben …", "Kaufen …", "Chart öffnen", "Im Vergleich behalten", "Aus dem Vergleich nehmen")), entries.toString());
        assertEquals(before, keys(panel));
        assertEquals(List.of("", "Vorschlag", "Vorschlag"), products(panel).stream().map(Column::how).toList());
    }
}
