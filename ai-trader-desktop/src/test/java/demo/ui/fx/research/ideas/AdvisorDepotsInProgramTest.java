package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.ideas.TradeIdeas;
import com.aresstack.aitrader.application.ideas.depots.AdvisorDepot;
import com.aresstack.aitrader.application.ideas.depots.AdvisorDepots;
import com.aresstack.aitrader.application.ideas.depots.DepotText;
import com.aresstack.aitrader.application.ideas.depots.DepotTrade;
import com.aresstack.aitrader.application.workspace.PanelKind;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.theme.ThemeManager;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuButton;
import javafx.scene.control.ScrollPane;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The practice depots of the three advisors in the running demo program: who is ahead, and why each of them bought what. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class AdvisorDepotsInProgramTest {
    @TempDir Path home;
    private DemoDesk program;

    @AfterEach void close() throws Exception {
        onFx(() -> {
            ThemeManager.get().preview(Theme.METAL);
            return null;
        });
        if (program != null) program.close();
    }

    private TradeIdeas ideas() {
        return program.services().find(IdeasDesk.class).orElseThrow().ideas();
    }

    private static String plain(String text) {
        return text.replace('\u00a0', ' ');
    }

    private static String text(String id) throws Exception {
        return plain(onFx(() -> control(id, Labeled.class).map(Labeled::getText).orElse("")));
    }

    private void size(double width, double height) throws Exception {
        onFx(() -> {
            program.stage().setWidth(width);
            program.stage().setHeight(height);
            return null;
        });
        Thread.sleep(500);
    }

    private static void look(Theme theme) throws Exception {
        onFx(() -> {
            ThemeManager.get().preview(theme);
            return null;
        });
        Thread.sleep(300);
    }

    private static List<BoardLine> lines() throws Exception {
        return onFx(() -> List.copyOf(control("ideas-list", IdeaList.class).orElseThrow().getItems()));
    }

    private static String chosen() throws Exception {
        return onFx(() -> control("ideas-list", IdeaList.class).map(list -> list.getSelectionModel().getSelectedItem()).map(BoardLine::key).orElse(""));
    }

    private static <T extends Node> List<T> inside(Parent parent, Class<T> type) {
        List<T> found = new ArrayList<>();
        for (Node child : parent.getChildrenUnmodifiable()) {
            if (type.isInstance(child)) found.add(type.cast(child));
            if (child instanceof Parent more) found.addAll(inside(more, type));
        }
        return found;
    }

    /** Scrolls what stands on the right. @param to 0 for its beginning, 1 for its end */
    private static void scroll(double to) throws Exception {
        onFx(() -> {
            inside((Parent) control("ideas-view", IdeasView.class).orElseThrow().getCenter(), ScrollPane.class).getFirst().setVvalue(to);
            return null;
        });
        Thread.sleep(300);
    }

    @Test void theBestDepotComesFirstAndEveryPurchaseHasItsReason() throws Exception {
        program = DemoDesk.open(home);
        await("the book of the demo", () -> ideas().results().all().closed() > 0);
        IdeasAtRest.await(program);
        AdvisorDepots all = ideas().depots(IdeasView.ZONE);
        assertEquals(3, all.size());
        assertTrue(all.contest(), "somebody to compare with");
        AdvisorDepot best = all.depots().getFirst(), last = all.depots().getLast();
        assertTrue(all.depots().stream().allMatch(depot -> depot.value() <= best.value() && depot.value() >= last.value()), "the best first");
        assertTrue(all.depots().stream().allMatch(depot -> !depot.sold().isEmpty() && depot.gains() < depot.sold().size()), "gains and losses, the way it is");
        assertTrue(best.open().stream().anyMatch(trade -> trade.percent() > 0) && best.open().stream().anyMatch(trade -> trade.percent() < 0), "held ones that gained and lost");

        // One choice in the menu of the window.
        String window = Stagehand.get().open(PanelKind.IDEAS, null);
        Stagehand.get().maximise(window, true);
        onFx(() -> {
            control("ideas-mode", MenuButton.class).orElseThrow().getItems().stream().filter(one -> one.getText().equals("Beraterdepots")).findFirst().orElseThrow().fire();
            return null;
        });
        await("the depots", () -> !text("depot-name").isEmpty());
        assertEquals(all.depots(), lines().stream().filter(line -> line instanceof BoardLine.Depot).map(line -> ((BoardLine.Depot) line).depot()).toList());
        assertEquals(all.deals(), lines().stream().filter(line -> line instanceof BoardLine.Deal).map(line -> ((BoardLine.Deal) line).trades()).toList());
        assertTrue(text("depot-place").startsWith("Platz 1 von 3"), text("depot-place"));
        assertEquals(plain(DepotText.euros(best.value())), text("depot-value"));
        assertEquals(plain(DepotText.says(all, best)), text("depot-speech"));
        String read = plain(Stagehand.get().read(window, 60, 0, "").toString());
        for (String part : List.of("Verlauf", "Im Depot", "Verkauft", plain(best.open().getFirst().why().text()))) assertTrue(read.contains(part), part + " is missing in " + read);
        String chart = plain(onFx(() -> control("ideas-view", IdeasView.class).orElseThrow().presentable().items().toString()));
        assertTrue(chart.contains(plain(DepotText.euros(best.value()))), "the course ends where the depot stands: " + chart);
        Thread.sleep(600);
        size(1366, 768);
        program.shot("ideas-depots-metal-small.png");
        scroll(1);
        program.shot("ideas-depots-metal-small-end.png");
        scroll(0);
        size(1920, 1080);
        program.shot("ideas-depots-metal-large.png");
        look(Theme.DARK);
        program.shot("ideas-depots-dark-large.png");

        // What it holds leads to everything about it, with the word of everybody who bought it.
        DepotTrade held = best.open().getFirst();
        onFx(() -> {
            inside((Parent) control("ideas-view", IdeasView.class).orElseThrow().getCenter(), Hyperlink.class).stream()
                    .filter(link -> link.getText().equals(held.security().name())).findFirst().orElseThrow().fire();
            return null;
        });
        await("the purchase is explained", () -> text("idea-name").equals(held.security().name()));
        assertEquals(BoardLine.Deal.key(held), chosen());
        List<DepotTrade> buyers = all.deals().stream().filter(trades -> trades.contains(held)).findFirst().orElseThrow();
        for (DepotTrade trade : buyers) assertTrue(text("deal-speech-" + trade.advisor()).contains(plain(trade.why().text())), trade.advisor() + ": " + text("deal-speech-" + trade.advisor()));
        assertEquals(ideas().board().idea(held.entry().idea().id()).isPresent(), onFx(() -> control("idea-practice", ButtonBase.class).isPresent()), "what is still proposed can be practised from here");
        Thread.sleep(600);
        program.shot("ideas-depots-deal-dark.png");

        // An advisor asked about it names the same figures and shows the depot.
        String told = plain(program.call("ideas_depots", Map.of()));
        for (AdvisorDepot depot : all.depots()) assertTrue(told.contains(plain(DepotText.euros(depot.value()))), depot.advisor() + " in " + told);
        assertTrue(plain(program.call("ideas_depots", Map.of("advisor", last.advisor(), "show", true))).contains(plain(DepotText.euros(last.value()))));
        await("the depot of the last one", () -> chosen().equals("depot:" + last.advisor()) && text("depot-value").equals(plain(DepotText.euros(last.value()))));
        assertTrue(text("depot-place").startsWith(plain(DepotText.place(all, last))), text("depot-place"));

        // The window comes back with what it showed.
        Stagehand.get().close(window);
        await("the window is gone", () -> onFx(() -> control("ideas-view", IdeasView.class).isEmpty()));
        Stagehand.get().open(PanelKind.IDEAS, null);
        await("the depots again", () -> text("ideas-mode").equals("Beraterdepots") && !text("depot-name").isEmpty());
    }
}
