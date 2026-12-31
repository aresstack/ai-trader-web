package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.ideas.IdeaBoard;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.ideas.WatchIdea;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.workspace.ActiveDesk;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListCell;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What is in front among the ideas is seen in the other windows too: its prices in the chart of the share, the paper itself
 * after a double click on its card, and after a right click what can be done with a security everywhere.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class IdeaInOtherWindowsTest {
    @TempDir Path home;
    private DemoDesk program;

    @AfterEach void close() throws Exception {
        look(Theme.METAL);
        if (program != null) program.close();
    }

    private IdeasDesk desk() {
        return program.services().find(IdeasDesk.class).orElseThrow();
    }

    private IdeaBoard board() {
        return desk().ideas().board();
    }

    private static String text(String id) throws Exception {
        return onFx(() -> control(id, Labeled.class).map(Labeled::getText).orElse("")).replace('\u00a0', ' ');
    }

    private static void look(Theme theme) throws Exception {
        onFx(() -> {
            ThemeManager.get().preview(theme);
            return null;
        });
        Thread.sleep(300);
    }

    private void size(double width, double height) throws Exception {
        onFx(() -> {
            program.stage().setWidth(width);
            program.stage().setHeight(height);
            return null;
        });
        Thread.sleep(500);
    }

    /** The card of a line, brought into view. */
    private static ListCell<?> card(BoardLine line) {
        IdeaList list = control("ideas-list", IdeaList.class).orElseThrow();
        list.scrollTo(list.getItems().stream().filter(one -> one.key().equals(line.key())).findFirst().orElseThrow());
        list.layout();
        return list.lookupAll(".list-cell").stream().filter(node -> node instanceof ListCell<?> cell && cell.getItem() instanceof BoardLine own && own.key().equals(line.key()))
                .map(node -> (ListCell<?>) node).findFirst().orElseThrow();
    }

    private static void twice(BoardLine line) throws Exception {
        onFx(() -> {
            IdeaList list = control("ideas-list", IdeaList.class).orElseThrow();
            list.getSelectionModel().select(list.getItems().stream().filter(one -> one.key().equals(line.key())).findFirst().orElseThrow());
            for (int count = 1; count <= 2; count++) {
                card(line).fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 5, 5, 5, 5, MouseButton.PRIMARY, count, false, false, false, false, true, false, false, true, false, true, null));
            }
            return null;
        });
    }

    /** What the menu of a right click on a card offers; it is closed again afterwards. */
    private static List<String> offered(BoardLine line) throws Exception {
        onFx(() -> {
            ListCell<?> card = card(line);
            var at = card.localToScreen(60, 20);
            card.fireEvent(new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 60, 20, at.getX(), at.getY(), false, null));
            return null;
        });
        await("the menu", () -> onFx(() -> menu().isPresent()));
        return onFx(() -> {
            ContextMenu menu = menu().orElseThrow();
            List<String> entries = menu.getItems().stream().map(MenuItem::getText).filter(Objects::nonNull).toList();
            menu.hide();
            return entries;
        });
    }

    private static Optional<ContextMenu> menu() {
        return Window.getWindows().stream().filter(window -> window instanceof ContextMenu && window.isShowing()).map(window -> (ContextMenu) window).findFirst();
    }

    private static void mode(String name) throws Exception {
        onFx(() -> {
            control("ideas-mode", MenuButton.class).orElseThrow().getItems().stream().filter(item -> item.getText().startsWith(name)).findFirst().orElseThrow().fire();
            return null;
        });
    }

    /** What the windows show that go by the lists. */
    private Instrument picked() throws Exception {
        return onFx(() -> program.services().find(ActiveDesk.class).orElseThrow().get().selection(WorkspaceState.DEFAULT_GROUP).map(selection -> selection.instrument()).orElse(null));
    }

    /** The plot of a chart window; other windows, such as the market overview, have charts of their own. */
    private static CandleChart chart(Node node) {
        if (node instanceof CandleChart chart && "chart-plot".equals(chart.getId())) return chart;
        if (node instanceof Parent parent) for (Node child : parent.getChildrenUnmodifiable()) {
            CandleChart found = chart(child);
            if (found != null) return found;
        }
        return null;
    }

    /** The marks the chart on the screen got from the ideas. */
    private List<PriceLines.Line> marks() throws Exception {
        return onFx(() -> {
            CandleChart chart = chart(program.stage().getScene().getRoot());
            return chart == null ? List.<PriceLines.Line>of() : chart.priceLines().stream().map(PriceLines.Shown::line)
                    .filter(line -> line.label().startsWith("Idee") || line.label().startsWith("Vorschlag")).toList();
        });
    }

    private void awaitMarks(String... labels) throws Exception {
        await(String.join(", ", labels), () -> marks().size() == labels.length);
        List<PriceLines.Line> marks = marks();
        for (int i = 0; i < labels.length; i++) assertTrue(marks.get(i).label().startsWith(labels[i]), marks.toString());
        assertTrue(marks.stream().noneMatch(PriceLines.Line::movable), marks.toString());
    }

    @Test void theChartShowsItsPricesAndItsCardBehavesAsInEveryList() throws Exception {
        program = DemoDesk.open(home);
        await("the first ideas", () -> !board().buy().isEmpty());
        IdeasAtRest.await(program);
        size(1920, 1080);
        String window = Stagehand.get().open(PanelKind.IDEAS, null);
        TradeIdea best = board().buy().getFirst().idea();
        await("the best idea is in front", () -> text("idea-name").equals(best.security().name()));

        twice(new BoardLine.Buy(board().buy().getFirst()));
        await("the share in the other windows", () -> picked() != null && picked().isin().equals(best.security().isin()));
        awaitMarks("Idee: Einstieg", "Idee: Stopp", "Idee: Ziel");
        Thread.sleep(1_200);
        program.shot("ideas-lines-metal.png");
        look(Theme.DARK);
        program.shot("ideas-lines-dark.png");
        look(Theme.METAL);

        // Another idea in front: the chart still shows the first share, which has no marks of its own now.
        IdeaEntry second = board().buy().get(1);
        onFx(() -> {
            IdeaList list = control("ideas-list", IdeaList.class).orElseThrow();
            list.choose("idea:" + second.idea().id());
            return null;
        });
        awaitMarks();

        List<String> offered = offered(new BoardLine.Buy(second));
        assertTrue(offered.containsAll(List.of("Im Übungskonto kaufen", "Alarm …", "Handelsplan", "Watchlist", "Berater fragen")), offered.toString());

        // What is held is a warrant: it goes to the windows. Turned to its share, the chart shows the stop of the rules.
        for (PanelState chart : program.workspace().state().panels()) {
            if (chart.kind() == PanelKind.CHART) program.run(WorkspaceCommand.ConfigureChart.productPrices(chart.panelId(), false));
        }
        for (PositionAdvice advice : board().positions()) {
            HeldPositions.Paper paper = desk().paper(advice.position()).orElseThrow();
            twice(new BoardLine.Held(advice));
            await(advice.position().label(), () -> picked().id().equals(paper.instrument().id()));
            if (advice.stop() == null) awaitMarks();
            else awaitMarks("Vorschlag: Stopp");
        }
        program.shot("ideas-lines-held.png");
        PositionAdvice warrant = board().positions().stream().filter(advice -> advice.position().derivative()).findFirst().orElseThrow();
        offered = offered(new BoardLine.Held(warrant));
        assertTrue(offered.containsAll(List.of("Zur Aktie " + warrant.position().security().name(), "Lage des Scheins …")), offered.toString());

        for (WatchIdea watch : board().watch()) {
            twice(new BoardLine.Watched(watch));
            await(watch.security().name(), () -> picked().isin().equals(watch.security().isin()));
            awaitMarks("Idee: ab hier interessant");
        }
        program.shot("ideas-lines-watch.png");

        // The other perspectives are not bothered, and here everything is as it was.
        String front = desk().front().name();
        program.run(new WorkspaceCommand.ActivatePerspective("trading"));
        assertEquals("", desk().front().name());
        program.run(new WorkspaceCommand.ActivatePerspective(DemoDesk.DESK));
        await("in front again", () -> desk().front().name().equals(front));

        // An idea of the book says of which day it is.
        mode("Bilanz");
        IdeaEntry ended = desk().ideas().book().entries().stream().filter(entry -> !entry.open()).findFirst().orElseThrow();
        await("the book", () -> onFx(() -> control("ideas-list", IdeaList.class).orElseThrow().getItems().stream().anyMatch(line -> line.key().equals("past:" + ended.idea().id()))));
        twice(new BoardLine.Past(ended));
        await("the share of then", () -> picked().isin().equals(ended.idea().security().isin()));
        awaitMarks("Idee vom", "Idee vom", "Idee vom");
        Thread.sleep(900);
        size(1366, 768);
        program.shot("ideas-lines-past-small.png");
        for (String mode : List.of("Beraterdepots", "Ideen")) {
            mode(mode);
            Thread.sleep(1_200);
            program.shot("ideas-small-" + mode + ".png");
        }

        Stagehand.get().close(window);
        awaitMarks();
        assertEquals("", desk().front().name());
    }
}
