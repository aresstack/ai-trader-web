package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.practice.PracticePosition;
import com.aresstack.aitrader.application.pullback.PullbackList;
import com.aresstack.aitrader.application.pullback.PullbackRadar;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackCase;
import com.aresstack.aitrader.domain.pullback.PullbackMark;
import com.aresstack.aitrader.domain.pullback.PullbackReview;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.PullbackUniverse;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.ui.ChoiceMenu;
import javafx.geometry.Orientation;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Menu;
import javafx.scene.input.MouseButton;
import javafx.scene.robot.Robot;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static demo.ui.fx.DemoDesk.press;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The window "Rücksetzer" used the way one uses it in the evening: look, understand, decide, and see later whether it was right. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PullbackWindowTest {
    @TempDir Path home;
    private DemoDesk desk;
    private Robot robot;

    @AfterEach void close() throws Exception {
        if (desk != null) desk.close();
    }

    private void start(String time) throws Exception {
        desk = DemoDesk.open(home, time);
        robot = onFx(() -> {
            desk.stage().setWidth(1920);
            desk.stage().setHeight(1080);
            return new Robot();
        });
    }

    /** Opens the window and waits until it is filled, without anything being pressed in it. */
    private String open() throws Exception {
        String panel = desk.run(WorkspaceCommand.OpenPanel.of(PanelKind.PULLBACKS));
        await("the list is filled", () -> !rows().isEmpty());
        await("a fall is explained beside it", () -> shown().isPresent());
        return panel;
    }

    // ---- what is on screen

    @SuppressWarnings("unchecked") private static TableView<PullbackTable.Line> table() {
        return control("pullback-table", TableView.class).orElseThrow();
    }

    private static List<Pullback> rows() throws Exception {
        return onFx(() -> control("pullback-table", TableView.class).isEmpty() ? List.of() : table().getItems().stream().map(PullbackTable.Line::getValue).toList());
    }

    private static Optional<PullbackCase> shown() throws Exception {
        return onFx(() -> control("pullback-view", PullbackView.class).map(view -> view.detail().shown()));
    }

    private static Pullback fall() throws Exception {
        return shown().orElseThrow().pullback();
    }

    private static void awaitDetail(String isin, PullbackSpan span) throws Exception {
        await(isin + " " + span + " is explained", () -> shown().filter(found -> found.pullback().isin().equals(isin) && found.pullback().span() == span).isPresent());
    }

    /** Everything one can read in a part of the window. */
    private static String text(String id) throws Exception {
        return onFx(() -> {
            List<String> texts = new ArrayList<>();
            control(id, Node.class).ifPresent(node -> collect(node, texts));
            return String.join("\n", texts);
        });
    }

    private static void collect(Node node, List<String> texts) {
        if (!node.isVisible()) return;
        if (node instanceof Labeled label && label.getText() != null && !label.getText().isBlank()) texts.add(label.getText());
        if (node instanceof Parent parent) parent.getChildrenUnmodifiable().forEach(child -> collect(child, texts));
    }

    @SuppressWarnings("unchecked") private static void choose(String menu, String text) throws Exception {
        onFx(() -> {
            control(menu, ChoiceMenu.class).orElseThrow().getItems().stream().filter(item -> text.equals(((MenuItem) item).getText())).findFirst()
                    .ifPresentOrElse(item -> ((MenuItem) item).fire(), () -> { throw new AssertionError(text + " is not offered"); });
            return null;
        });
    }

    private static boolean sideways(TableView<?> table) {
        return table.lookupAll(".scroll-bar").stream().anyMatch(node -> node instanceof ScrollBar bar && bar.getOrientation() == Orientation.HORIZONTAL && bar.isVisible());
    }

    /** What a label really draws: the text, or what is left of it before the dots. */
    private static String drawn(Label label) {
        return label.lookup(".text") instanceof Text text ? text.getText() : "";
    }

    /** On a notebook the tile is small. Which company it is about can still be read, in the list and above the detail. */
    private void smallScreen() throws Exception {
        onFx(() -> {
            desk.stage().setWidth(1366);
            desk.stage().setHeight(728);
            return null;
        });
        Thread.sleep(900);
        onFx(() -> {
            Label name = (Label) control("pullback-name", Label.class).orElseThrow();
            assertEquals(name.getText(), drawn(name), "above the detail");
            List<Label> names = table().lookupAll(".stock-name").stream().map(Label.class::cast).filter(label -> !label.getText().isEmpty() && label.getWidth() > 0).toList();
            assertTrue(names.size() >= 5, "rows on screen: " + names.size());
            for (Label one : names) assertEquals(one.getText(), drawn(one).replace('\n', ' '), "in the list, " + one.getWidth() + " wide");
            assertFalse(sideways(table()));
            return null;
        });
        desk.shot("pullback-window-small.png");
        onFx(() -> {
            desk.stage().setWidth(1920);
            desk.stage().setHeight(1080);
            return null;
        });
        Thread.sleep(300);
    }

    private static boolean selected(String toggle) throws Exception {
        return onFx(() -> control(toggle, ToggleButton.class).orElseThrow().isSelected());
    }

    // ---- the mouse

    private void move(Point2D at) throws Exception {
        onFx(() -> {
            robot.mouseMove(at);
            return null;
        });
        Thread.sleep(60);
    }

    private void click(Point2D at) throws Exception {
        move(at);
        onFx(() -> { robot.mousePress(MouseButton.PRIMARY); return null; });
        Thread.sleep(40);
        onFx(() -> { robot.mouseRelease(MouseButton.PRIMARY); return null; });
    }

    /** A click into the row of the table, on the name. */
    private void click(int row) throws Exception {
        click(onFx(() -> table().lookupAll(".table-row-cell").stream().map(TableRow.class::cast).filter(one -> one.getIndex() == row && !one.isEmpty()).findFirst().orElseThrow().localToScreen(40, 20)));
    }

    /** A right-click on a row, and one of the entries it offers. Returns all of them. */
    private List<String> rightClick(TableView<?> table, int row, String chosen) throws Exception {
        move(onFx(() -> table.lookupAll(".table-row-cell").stream().map(TableRow.class::cast).filter(one -> one.getIndex() == row && !one.isEmpty()).findFirst().orElseThrow().localToScreen(40, 20)));
        onFx(() -> { robot.mousePress(MouseButton.SECONDARY); robot.mouseRelease(MouseButton.SECONDARY); return null; });
        await("the menu of the row", () -> onFx(() -> menu().isPresent()));
        return onFx(() -> {
            ContextMenu menu = menu().orElseThrow();
            List<String> offers = menu.getItems().stream().map(MenuItem::getText).filter(text -> text != null && !text.isBlank()).toList();
            menu.getItems().stream().filter(item -> chosen.equals(item.getText())).findFirst().orElseThrow(() -> new AssertionError(chosen + " in " + offers)).fire();
            menu.hide();
            return offers;
        });
    }

    private static Optional<ContextMenu> menu() {
        return Window.getWindows().stream().filter(window -> window instanceof ContextMenu && window.isShowing()).map(ContextMenu.class::cast).findFirst();
    }

    // ---- what one does

    @Test void inTheEveningOneSeesWhatFellAndWhyAndDecides() throws Exception {
        start("2026-03-02T21:30:00Z");
        String panel = open();
        PullbackView view = onFx(() -> control("pullback-view", PullbackView.class).orElseThrow());
        assertEquals("Rücksetzer – USA", onFx(() -> view.titleProperty().get()), "after half past three it is America's turn, without a click");
        await("a real fall stands beside the list, not one of 1 %", () -> shown().filter(found -> found.pullback().clear()).isPresent());
        assertTrue(onFx(() -> new TwoLines(false).show("Labrenza Diagnostics", "Gesundheit").prefWidth(-1)) > 90, "the columns know how wide a name is before it is drawn");
        Thread.sleep(700);
        assertFalse(onFx(() -> sideways(table())), "in the place it opens in, nothing has to be scrolled sideways");
        desk.shot("pullback-window-tile.png");
        smallScreen();
        desk.run(new WorkspaceCommand.MaximizePanel(panel, true));

        choose("pullback-span", "1 Woche");
        await("the falls of a week", () -> !rows().isEmpty() && rows().stream().allMatch(row -> row.span() == PullbackSpan.WEEK) && rows().size() >= 8);
        await("their reasons", () -> rows().stream().limit(8).allMatch(row -> row.finding().done() || row.slight() || row.noLoss()));
        await("nobody has picked anything yet, so the detail goes with the list", () -> shown().filter(found -> found.pullback().span() == PullbackSpan.WEEK).isPresent());
        List<Pullback> week = rows();
        assertEquals(week.stream().sorted(Comparator.comparingDouble(row -> row.drop().percent())).toList(), week, "the largest fall stands on top");
        assertTrue(week.stream().filter(ReasonWords::told).count() >= 8, "at least eight falls with something to tell: " + week.stream().filter(ReasonWords::told).count());

        // A click on a row: half a minute later one knows whether it deserves a second look.
        int second = onFx(() -> table().getSelectionModel().getSelectedIndex() == 1) ? 2 : 1;
        Pullback clicked = week.get(second);
        click(second);
        awaitDetail(clicked.isin(), PullbackSpan.WEEK);
        await("everything about it", () -> shown().orElseThrow().plan() != null || fall().noLoss());
        assertTrue(text("pullback-name").contains(clicked.stock().name()));
        assertTrue(text("pullback-causes").contains(" Uhr") || !clicked.finding().causes().isEmpty(), text("pullback-causes"));
        assertTrue(text("pullback-after").contains("%"), text("pullback-after"));
        assertFalse(text("pullback-points").isBlank());
        assertTrue(text("pullback-plan").contains("Einstiegszone") && text("pullback-plan").contains("Stopp"), text("pullback-plan"));
        assertFalse(text("pullback-verdict").isBlank());
        await("a warrant for it, or why there is none", () -> !text("pullback-product").isBlank());
        desk.shot("pullback-window-week.png");

        // What the guides of the school and the advisors point at is really there.
        for (String target : List.of("Grund", "Rückgang", "Woraus der Rückgang besteht", "Danach meist", "Einstieg")) desk.call("view_point", Map.of("window", "pullbacks", "target", target));

        // Another span of the same stock, and back to the row.
        press("pullback-span-1m");
        awaitDetail(clicked.isin(), PullbackSpan.MONTH);
        assertTrue(onFx(() -> table().getSelectionModel().isEmpty()), "the list still shows the week, so none of its rows is meant");
        click(second);
        awaitDetail(clicked.isin(), PullbackSpan.WEEK);

        // Watched: it stays in the list and is remembered.
        press("pullback-watch");
        await("it is watched", () -> rows().stream().anyMatch(row -> row.isin().equals(clicked.isin()) && row.mark() != null && row.mark().kind() == PullbackMark.Kind.WATCHED));
        assertTrue(selected("pullback-watch"));

        // The bell of the entry sets an alarm and takes it back.
        AlertDesk alarms = desk.services().find(AlertDesk.class).orElseThrow();
        press("pullback-alarm");
        await("the alarm is set", () -> alarms.find("pullback/" + clicked.isin()).isPresent());
        await("the bell shows it", () -> selected("pullback-alarm"));
        assertTrue(alarms.find("pullback/" + clicked.isin()).orElseThrow().text().matches("über \\d+,\\d\\d \\$ zum Tagesschluss"), alarms.find("pullback/" + clicked.isin()).orElseThrow().text());
        press("pullback-alarm");
        await("the alarm is gone", () -> alarms.find("pullback/" + clicked.isin()).isEmpty());

        // What one can do with it now.
        List<String> offers = onFx(() -> {
            MenuButton trade = control("pullback-trade", MenuButton.class).orElseThrow();
            trade.show();
            List<String> found = trade.getItems().stream().map(MenuItem::getText).filter(text -> text != null && !text.isBlank()).toList();
            trade.hide();
            return found;
        });
        for (String offer : List.of("Optionsscheine suchen", "Im neuen Chart zeigen", "hinzufügen", "Alarm", "Im Übungskonto kaufen", "Berater fragen")) {
            assertTrue(offers.stream().anyMatch(text -> text.contains(offer)) || offer.equals("hinzufügen") && offers.stream().anyMatch(text -> text.contains("entfernen")), offer + " in " + offers);
        }

        // Dismissed: it goes, the next one is looked at, and one click brings it back.
        press("pullback-dismiss");
        await("it has left the list", () -> rows().stream().noneMatch(row -> row.isin().equals(clicked.isin())));
        await("the next one is looked at", () -> shown().filter(found -> !found.pullback().isin().equals(clicked.isin())).isPresent());
        await("the way back is offered", () -> onFx(() -> control("pullback-undo", Hyperlink.class).isPresent()));
        press("pullback-undo");
        await("it is back", () -> rows().stream().anyMatch(row -> row.isin().equals(clicked.isin())));
        awaitDetail(clicked.isin(), PullbackSpan.WEEK);
        assertEquals(PullbackMark.Kind.WATCHED, rows().stream().filter(row -> row.isin().equals(clicked.isin())).findFirst().orElseThrow().mark().kind(), "with what the user had decided before");

        // Only large falls: the list says why it is empty and offers the way out.
        onFx(() -> {
            Menu least = (Menu) view.options().stream().filter(item -> "Mindestrückgang".equals(item.getText())).findFirst().orElseThrow();
            ((RadioMenuItem) least.getItems().getLast()).fire();
            return null;
        });
        List<Pullback> large = week.stream().filter(row -> row.drop().percent() <= -19.95).toList();
        await("only falls of 20 %", () -> large.isEmpty() ? text("pullback-view").contains("Keine Aktie ist um 20 % oder mehr gefallen.") : rows().size() == large.size());
        onFx(() -> {
            Menu least = (Menu) view.options().stream().filter(item -> "Mindestrückgang".equals(item.getText())).findFirst().orElseThrow();
            ((RadioMenuItem) least.getItems().getFirst()).fire();
            return null;
        });
        await("all of them again", () -> rows().size() >= week.size());

        // The window is closed and opened again: it stands there as it was left.
        choose("pullback-universe", "Deutschland");
        await("Germany's falls", () -> onFx(() -> view.titleProperty().get()).equals("Rücksetzer – Deutschland") && rows().stream().findFirst().filter(row -> row.stock().market().equals("de")).isPresent());
        assertEquals(clicked.isin(), fall().isin(), "what the user has picked stays, whatever the list shows");
        desk.run(new WorkspaceCommand.ClosePanel(panel));
        await("it is closed", () -> onFx(() -> control("pullback-view", PullbackView.class).isEmpty()));
        open();
        assertEquals("Deutschland", onFx(() -> control("pullback-universe", ChoiceMenu.class).orElseThrow().getText()));
        assertEquals("1 Woche", onFx(() -> control("pullback-span", ChoiceMenu.class).orElseThrow().getText()));
    }

    @Test void fromAWarrantOneGetsToTheFallOfItsShare() throws Exception {
        start("2026-03-02T11:30:00Z");
        // A discount call on the shares of Demo Industrie AG.
        Instrument warrant = desk.instrument("DEMO-DC1");
        onFx(() -> {
            InstrumentActions actions = desk.services().find(InstrumentActions.class).orElseThrow();
            actions.items(new InstrumentActions.Target(warrant, null, null, PanelKind.WATCHLIST, desk.stage().getScene().getRoot())).stream()
                    .filter(item -> "pullback-why".equals(item.getId())).findFirst().orElseThrow().fire();
            return null;
        });
        await("its share is explained", () -> shown().filter(found -> found.pullback().stock().name().equals("Demo Industrie AG")).isPresent());
        await("the list beside it", () -> !rows().isEmpty());

        // The chart is a chart: dragged, it shows earlier days, and nothing in it can be moved away.
        String panel = desk.run(WorkspaceCommand.OpenPanel.of(PanelKind.PULLBACKS));
        desk.run(new WorkspaceCommand.MaximizePanel(panel, true));
        Pullback fallen = rows().getFirst();
        click(0);
        awaitDetail(fallen.isin(), PullbackSpan.TODAY);
        CandleChart chart = onFx(() -> control("pullback-chart-canvas", CandleChart.class).orElseThrow());
        await("the chart is drawn", () -> onFx(() -> chart.projection() != null && chart.getWidth() > 200));
        Thread.sleep(400);
        int first = onFx(chart::firstVisible);
        List<?> marks = onFx(() -> List.copyOf(chart.drawings().drawings()));
        assertFalse(marks.isEmpty(), "the fall is marked");
        Point2D middle = onFx(() -> chart.localToScreen(chart.getWidth() * 0.7, chart.getHeight() * 0.5));
        move(middle);
        onFx(() -> { robot.mousePress(MouseButton.PRIMARY); return null; });
        for (int step = 1; step <= 10; step++) move(middle.add(15 * step, 0));
        onFx(() -> { robot.mouseRelease(MouseButton.PRIMARY); return null; });
        await("earlier days", () -> onFx(chart::firstVisible) < first);
        assertEquals(marks, onFx(() -> List.copyOf(chart.drawings().drawings())));
        desk.shot("pullback-window-dragged.png");
    }

    @Test void theFittingWarrantIsPractisedWithOneClickAndSentByNobodyButTheUser() throws Exception {
        start("2026-03-02T16:00:00Z");
        PracticeDesk practice = desk.services().find(PracticeDesk.class).orElseThrow();
        AccountId account = practice.broker().ownAccounts().getFirst();
        practice.broker().startOver(account, new BigDecimal("10000"));
        String panel = open();
        desk.run(new WorkspaceCommand.MaximizePanel(panel, true));
        choose("pullback-span", "1 Woche");
        await("the falls of a week", () -> rows().size() >= 5 && rows().stream().allMatch(row -> row.span() == PullbackSpan.WEEK));

        // Right after a fall warrants are often dear. Which share it is depends on the demo; one of the largest falls is.
        Pullback fallen = null;
        for (int row = 0; row < Math.min(7, rows().size()) && fallen == null; row++) {
            int index = row;
            Pullback next = rows().get(row);
            onFx(() -> { table().getSelectionModel().clearAndSelect(index); return null; });
            awaitDetail(next.isin(), PullbackSpan.WEEK);
            await("the search for " + next.stock().name() + " is over", () -> onFx(() -> !control("pullback-view", PullbackView.class).orElseThrow().detail().product().searching()));
            if (onFx(() -> control("pullback-product-practise", Button.class).isEmpty())) continue;
            long patience = System.currentTimeMillis() + 5_000;
            while (fallen == null && System.currentTimeMillis() < patience) {
                if (onFx(() -> control("pullback-product-dear", Hyperlink.class).filter(link -> link.getText().equals("Optionsscheine sind gerade teuer.")).isPresent())) fallen = next;
                else Thread.sleep(100);
            }
        }
        assertNotNull(fallen, "none of the largest falls has made its warrants dear");
        String box = text("pullback-product");
        assertTrue(box.matches("(?s).*\\d Stück für [\\d.,]+ €.*"), box);
        desk.shot("pullback-window-dear.png");

        // One click fills the ticket of the practice account in; the window about the fall stays where it is.
        press("pullback-product-practise");
        await("the ticket is filled in", () -> onFx(() -> control("order-practice", Label.class).isPresent()
                && control("order-quantity", TextField.class).filter(field -> !field.getText().isEmpty()).isPresent()));
        desk.shot("pullback-window-practise.png");
        assertTrue(practice.broker().practiceOrders(account).isEmpty() && practice.broker().positions(account).isEmpty(), "nothing is sent");
        assertTrue(shown().isPresent(), "the fall is still there");
        press("order-send");
        press("order-confirm-send");
        await("the warrant is in the account", () -> practice.broker().positions(account).size() == 1);
        assertEquals(List.of("Rücksetzer: " + PullbackDetail.title(fallen)), practice.positions().stream().map(PracticePosition::origin).distinct().toList(), "where the idea came from is kept");

        // Why they are dear is a window of its own.
        press("pullback-product-dear");
        await("the window about the fluctuation of this share", () -> onFx(() -> desk.workspace().state().panels().stream().anyMatch(open -> open.kind() == PanelKind.VOLATILITY)));
    }

    @Test void outOfSightItRestsAndComesBackAsItWasLeft() throws Exception {
        start("2026-03-02T21:30:00Z");
        open();
        choose("pullback-span", "1 Woche");
        await("the falls of a week", () -> rows().size() >= 8 && rows().stream().allMatch(row -> row.span() == PullbackSpan.WEEK));
        await("their reasons", () -> rows().stream().limit(8).allMatch(row -> row.finding().done() || row.slight() || row.noLoss()));
        PullbackView view = onFx(() -> control("pullback-view", PullbackView.class).orElseThrow());
        int before = rows().size();
        String explained = fall().isin();

        // With another perspective in front nobody sees the list, and after a moment nothing is fetched for it any more.
        List<Boolean> atOnce = new ArrayList<>();
        onFx(() -> { view.sceneProperty().addListener((scene, seen, gone) -> atOnce.add(view.resting())); return null; });
        desk.run(new WorkspaceCommand.ActivatePerspective("trading"));
        await("it is out of the window", () -> onFx(() -> view.getScene() == null));
        // On a busy machine the other perspective may take longer than the moment itself, so it is asked when it goes.
        assertFalse(onFx(atOnce::getFirst), "whoever only looks something up finds a list that has gone on");
        await("it rests", () -> onFx(view::resting));

        // Back again it stands there at once, and nothing goes away while the prices are read anew.
        desk.run(new WorkspaceCommand.ActivatePerspective(DemoDesk.DESK));
        assertFalse(onFx(view::resting));
        long watched = System.currentTimeMillis() + 3_000;
        while (System.currentTimeMillis() < watched) {
            assertTrue(rows().size() >= before, rows().size() + " rows instead of " + before);
            assertEquals(explained, fall().isin());
            Thread.sleep(40);
        }
        await("it is up to date again", () -> onFx(() -> control("pullback-busy", Node.class).isEmpty()));
        assertTrue(rows().stream().limit(8).allMatch(row -> row.finding().done() || row.slight() || row.noLoss()), "with their reasons");
    }

    /** Presses the button that stands there in place of what is missing. */
    private void logIn(String part) throws Exception {
        await("the login is offered in " + part, () -> onFx(() -> offered(part, "Anmelden").isPresent()));
        onFx(() -> { offered(part, "Anmelden").orElseThrow().fire(); return null; });
        await("logged in", () -> connection() == ConnectionController.State.CONNECTED);
    }

    private void logOut() throws Exception {
        onFx(() -> { desk.context().connection().disconnect(); return null; });
        await("logged out", () -> connection() == ConnectionController.State.DISCONNECTED);
    }

    private static Optional<Button> offered(String part, String button) {
        return control(part, Node.class).stream().flatMap(node -> node.lookupAll(".empty-action").stream()).map(Button.class::cast)
                .filter(action -> action.isVisible() && button.equals(action.getText())).findFirst();
    }

    private ConnectionController.State connection() throws Exception {
        return onFx(() -> desk.context().connection().state());
    }

    @Test void theLoginIsOfferedWhereItIsMissingAndAfterItTheWindowGoesOnByItself() throws Exception {
        start("2026-03-02T21:30:00Z");
        open();
        int before = rows().size();
        logOut();
        await("the prices are not the newest any more", () -> text("pullback-note").equals("Keine Verbindung, Kurse vom Mo 02.03."));
        assertEquals(before, rows().size(), "what is stored stays");

        // Neither the share behind this warrant nor a price of it is known. That is said at once, and looked for as soon as somebody is logged in.
        PullbackDesk real = desk.services().find(PullbackDesk.class).orElseThrow();
        Instrument warrant = new Instrument("DEMO-FREMD-CALL", "Demo Call auf Fremde AG", "", "EUR", "DE000DEMO998", "DEMO98", BigDecimal.ONE, List.of(), "", "Optionsschein", "Demo Bank");
        long asked = System.nanoTime();
        onFx(() -> { real.show(desk.workspace(), warrant); return null; });
        await("it says what the login brings", () -> text("pullback-detail").contains("Worauf sich „Demo Call auf Fremde AG“ bezieht, ist erst nach der Anmeldung bekannt."));
        assertTrue(System.nanoTime() - asked < 5_000_000_000L, "nobody has to wait for an answer that cannot come");
        logIn("pullback-detail");
        await("the question was asked once more", () -> text("pullback-detail").contains("Worauf sich „Demo Call auf Fremde AG“ bezieht, ist nicht bekannt."));
        assertFalse(onFx(() -> offered("pullback-detail", "Anmelden").isPresent()));
        Thread.sleep(500);
        assertTrue(text("pullback-detail").contains("Demo Call auf Fremde AG"), "the list does not put its first fall in place of the answer");

        logOut();
        Instrument stranger = new Instrument("DEMO-FREMD", "Demo Fremde AG", "", "EUR", "DE000DEMO999", "", BigDecimal.ONE, List.of());
        onFx(() -> { real.show(desk.workspace(), stranger); return null; });
        await("the share has no prices yet", () -> text("pullback-detail").contains("Zu „Demo Fremde AG“ gibt es noch keine Tageskurse. Nach der Anmeldung kommen sie von selbst."));
        logIn("pullback-detail");
        await("they were looked for once more", () -> text("pullback-detail").contains("Zu „Demo Fremde AG“ gibt es keine Tageskurse."));

        // The same in place of the list, on a computer where nothing is stored yet.
        logOut();
        PullbackDesk fresh = onFx(() -> new PullbackDesk(new NothingStored(real.radar()), real.files(), real.markets(), real.services(), real.valuation(), real.clock()));
        Stage stage = onFx(() -> {
            PullbackView view = new PullbackView(fresh, desk.context(), desk.workspace());
            view.setId("pullback-alone");
            Stage created = new Stage();
            created.setScene(new Scene(view, 700, 500));
            created.show();
            return created;
        });
        try {
            await("the list says what the login brings", () -> text("pullback-alone").contains(NothingStored.NOTE));
            logIn("pullback-alone");
            await("the prices are on their way", () -> text("pullback-alone").contains("Kurse werden gelesen …"));
            assertFalse(text("pullback-alone").contains(NothingStored.NOTE));
        } finally {
            onFx(() -> {
                ((PullbackView) stage.getScene().getRoot()).close();
                stage.close();
                fresh.close();
                return null;
            });
        }
    }

    @Test void aStarBringsAShareIntoMyListAtOnce() throws Exception {
        start("2026-03-02T21:30:00Z");
        open();
        Pullback worst = rows().getFirst();
        choose("pullback-universe", "Meine Werte");
        await("my own shares", () -> onFx(() -> control("pullback-view", PullbackView.class).orElseThrow().titleProperty().get()).equals("Rücksetzer – Meine Werte") && !rows().isEmpty());
        await("all of them", () -> onFx(() -> control("pullback-busy", Node.class).isEmpty()));
        assertTrue(rows().stream().noneMatch(row -> row.isin().equals(worst.isin())), worst.stock().name() + " is not on a list of the demo");
        long starred = System.nanoTime();
        desk.run(new WorkspaceCommand.AddToWatchlist(null, worst.stock().name(), worst.stock().listing(), worst.isin(), worst.stock().instrument().wkn()));
        await("the new one", () -> rows().stream().anyMatch(row -> row.isin().equals(worst.isin())));
        assertTrue(System.nanoTime() - starred < 8_000_000_000L, "not only with the next round of the radar");
    }

    /** The radar on a computer where nobody has ever logged in. */
    private record NothingStored(PullbackRadar radar) implements PullbackRadar {
        private static final String NOTE = "Noch keine Kurse gespeichert.";

        @Override public PullbackList list(PullbackUniverse universe, PullbackSpan span, int limit) {
            return new PullbackList(universe, span, List.of(), 0, new PullbackList.Progress(PullbackList.State.OFFLINE, 60, 0, 0, 0, NOTE), "", null, null, java.time.Instant.EPOCH);
        }

        @Override public PullbackList await(PullbackUniverse universe, PullbackSpan span, int limit, java.time.Duration patience) {
            return list(universe, span, limit);
        }

        @Override public Subscription follow(PullbackUniverse universe, PullbackSpan span, int limit, Consumer<PullbackList> listener) {
            listener.accept(list(universe, span, limit));
            return () -> { };
        }

        @Override public Optional<PullbackCase> explain(Instrument instrument, PullbackSpan span) {
            return radar.explain(instrument, span);
        }

        @Override public Map<PullbackSpan, Double> changes(Instrument instrument) {
            return radar.changes(instrument);
        }

        @Override public Subscription examine(Instrument instrument, PullbackSpan span, Consumer<PullbackCase> listener, Consumer<String> nothing) {
            return radar.examine(instrument, span, listener, nothing);
        }

        @Override public void mark(Pullback pullback, PullbackMark.Kind kind) {
            radar.mark(pullback, kind);
        }

        @Override public List<PullbackReview> reviews() {
            return List.of();
        }
    }

    @Test void fiveWeeksLaterTheReviewSaysWhatBecameOfThem() throws Exception {
        start("2026-03-02T21:30:00Z");
        open();
        choose("pullback-span", "1 Woche");
        await("the falls of a week", () -> rows().size() >= 8 && rows().stream().allMatch(row -> row.span() == PullbackSpan.WEEK));
        Pullback watched = rows().getFirst();
        onFx(() -> { table().getSelectionModel().clearAndSelect(0); return null; });
        awaitDetail(watched.isin(), PullbackSpan.WEEK);
        press("pullback-watch");
        await("it is watched", () -> rows().stream().anyMatch(row -> row.isin().equals(watched.isin()) && row.mark() != null && row.mark().kind() == PullbackMark.Kind.WATCHED));
        Pullback dismissed = rows().get(1);
        onFx(() -> { table().getSelectionModel().clearAndSelect(1); return null; });
        awaitDetail(dismissed.isin(), PullbackSpan.WEEK);
        press("pullback-dismiss");
        await("it has left the list", () -> rows().stream().noneMatch(row -> row.isin().equals(dismissed.isin())));
        press("pullback-review");
        await("too early to judge, but both are listed", () -> onFx(() -> control("pullback-reviews", TableView.class).filter(table -> table.getItems().size() == 2).isPresent())
                || text("pullback-view").contains("Noch ist keiner dabei"));
        desk.close();

        start("2026-04-07T19:00:00Z");
        open();
        await("two are old enough", () -> onFx(() -> control("pullback-fresh", Hyperlink.class).map(Hyperlink::getText).orElse("")).equals("2 neue Rückblicke"));
        press("pullback-fresh");
        await("the review", () -> onFx(() -> control("pullback-reviews", TableView.class).filter(table -> table.getItems().size() == 2).isPresent()));
        @SuppressWarnings("unchecked") List<PullbackReview> reviews = onFx(() -> List.copyOf((List<PullbackReview>) control("pullback-reviews", TableView.class).orElseThrow().getItems()));
        assertTrue(reviews.stream().allMatch(PullbackReview::due), reviews.toString());
        await("what became of them in one line", () -> text("pullback-note").matches("(?s)Nach 20 Tagen 1 beobachtet: [+−]?\\d+,\\d %.*1 verworfen: [+−]?\\d+,\\d %"));
        onFx(() -> { control("pullback-reviews", TableView.class).orElseThrow().getSelectionModel().clearAndSelect(0); return null; });
        awaitDetail(reviews.getFirst().mark().isin(), PullbackSpan.WEEK);
        Thread.sleep(500);
        desk.shot("pullback-window-review.png");
        // Forgotten, it is no longer reviewed; the line above goes on speaking about the review and not about the list behind it.
        assertEquals(PullbackMark.Kind.DISMISSED, reviews.getFirst().mark().kind(), "what was decided last stands on top");
        List<String> offers = rightClick(control("pullback-reviews", TableView.class).orElseThrow(), 0, "Aus dem Rückblick entfernen");
        assertTrue(offers.containsAll(List.of("Optionsscheine suchen", "Im neuen Chart zeigen", "Berater fragen")), offers.toString());
        await("only what is watched", () -> onFx(() -> control("pullback-reviews", TableView.class).filter(table -> table.getItems().size() == 1).isPresent()));
        await("and its line", () -> text("pullback-note").matches("Nach 20 Tagen 1 beobachtet: [+−]?\\d+,\\d %"));
        press("pullback-review");
        await("back to the falls of today", () -> !rows().isEmpty());
        assertTrue(rows().stream().noneMatch(row -> row.span() != PullbackSpan.WEEK), "with the span chosen five weeks ago");
    }
}
