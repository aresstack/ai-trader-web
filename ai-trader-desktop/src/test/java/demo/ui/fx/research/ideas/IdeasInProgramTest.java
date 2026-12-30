package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceStatus;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.ideas.IdeaBoard;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.theme.ThemeManager;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuButton;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static demo.ui.fx.DemoDesk.press;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * "Was könnte ich heute kaufen?" in the running demo program: ideas with stop, target and what speaks against them,
 * two clicks into the practice account, the sale of what is held, an alarm, and an idea put aside and brought back.
 * Nothing the window does sends an order.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class IdeasInProgramTest {
    private static final AccountId BANK = new AccountId("DEMO-DEPOT-1");
    @TempDir Path home;
    private DemoDesk program;

    @AfterEach void close() throws Exception {
        onFx(() -> {
            ThemeManager.get().preview(Theme.METAL);
            return null;
        });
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

    private static BigDecimal number(String field) throws Exception {
        String text = onFx(() -> control(field, TextField.class).map(TextField::getText).orElse(""));
        return text.isBlank() ? null : new BigDecimal(text.replace(".", "").replace(',', '.'));
    }

    private static void assertPrice(BigDecimal expected, BigDecimal shown, String what) {
        assertTrue(shown != null && expected.compareTo(shown) == 0, what + ": " + expected + " expected, " + shown + " shown");
    }

    private void size(double width, double height) throws Exception {
        onFx(() -> {
            program.stage().setWidth(width);
            program.stage().setHeight(height);
            return null;
        });
        Thread.sleep(500);
    }

    /** All prices are there and measured, and the ideas know it. */
    private boolean settled() {
        EvidenceStatus measured = program.services().find(Evidence.class).orElseThrow().status();
        return measured.state() == EvidenceStatus.State.READY && measured.securities() > 60 && !desk().stale() && !desk().ideas().progress().running();
    }

    private void choose(BoardLine line) throws Exception {
        onFx(() -> {
            IdeaList list = control("ideas-list", IdeaList.class).orElseThrow();
            list.getSelectionModel().select(list.getItems().stream().filter(one -> one.key().equals(line.key())).findFirst().orElseThrow());
            return null;
        });
    }

    @Test void anIdeaIsExplainedPractisedWatchedAndPutAside() throws Exception {
        program = DemoDesk.open(home);
        await("the first ideas", () -> !board().buy().isEmpty());
        await("all prices are looked at", this::settled);
        PracticeDesk practice = program.services().find(PracticeDesk.class).orElseThrow();
        List<?> bankOrders = List.copyOf(program.account().orders(BANK));
        List<?> practiceOrders = List.copyOf(practice.broker().practiceOrders(practice.account()));

        // At most five ideas, each with its marks, reasons and what speaks against it.
        IdeaBoard board = board();
        assertTrue(board.buy().size() <= 5 && !board.buy().isEmpty());
        for (IdeaEntry entry : board.buy()) {
            TradeIdea idea = entry.idea();
            assertTrue(idea.levels().stop().compareTo(idea.levels().entry()) < 0 && idea.levels().target().compareTo(idea.levels().entry()) > 0, idea.toString());
            assertFalse(idea.reasons().isEmpty(), idea.toString());
            assertFalse(idea.objections().isEmpty(), idea.toString());
            assertFalse(idea.products().isEmpty(), "a warrant stands beside every idea: " + idea);
        }
        assertTrue(board.positions().stream().anyMatch(advice -> advice.position().practice()), "the practice account is judged as well");
        assertTrue(board.positions().stream().allMatch(advice -> advice.action() != PositionAdvice.Action.UNKNOWN), board.positions().toString());

        // The window opens with the best idea chosen and explained.
        String window = Stagehand.get().open(PanelKind.IDEAS, null);
        Thread.sleep(900);
        program.shot("ideas-opened.png");
        Stagehand.get().maximise(window, true);
        TradeIdea best = board().buy().getFirst().idea();
        await("the best idea is explained", () -> text("idea-name").equals(best.security().name()));
        assertEquals(best.summary(), text("idea-sentence"));
        String everything = Stagehand.get().read(window, 60, 0, "").toString().replace('\u00a0', ' ');
        for (String part : List.of("Kaufen", "Halten oder Verkaufen", "Dafür", "Dagegen", "Einstieg", "Stopp", "Ziel")) {
            assertTrue(everything.contains(part), part + " is missing in " + everything);
        }
        Thread.sleep(600);
        size(1366, 768);
        program.shot("ideas-metal-small.png");
        size(1920, 1080);
        press("idea-why");
        await("how it came to its place", () -> onFx(() -> control("idea-explanation", javafx.scene.layout.VBox.class).isPresent()));
        program.shot("ideas-metal-large.png");
        onFx(() -> {
            ThemeManager.get().preview(Theme.DARK);
            return null;
        });
        Thread.sleep(300);
        program.shot("ideas-dark-large.png");

        // Two clicks into the practice account: the ticket is filled in, the user sends it.
        press("idea-practice");
        await("the ticket of the practice account", () -> text("order-practice-origin").startsWith("Idee: "));
        await("the entry", () -> number("order-limit") != null);
        assertPrice(best.levels().entry(), number("order-limit"), "limit");
        assertPrice(best.levels().stop(), number("order-follow-up-stop"), "stop");
        assertPrice(best.levels().target(), number("order-follow-up-limit"), "target");
        assertTrue(number("order-quantity").signum() > 0);
        assertEquals("Idee: " + desk().ideas().sourceName(best.leadSource()), text("order-practice-origin"));
        Thread.sleep(400);
        program.shot("ideas-practice.png");

        // The same at the bank: its ticket, not that of the practice account.
        press("idea-order");
        await("the bank's ticket", () -> onFx(() -> !program.context().accountOverview().practising() && control("order-practice", Label.class).isEmpty()));
        await("the entry at the bank", () -> number("order-limit") != null && best.levels().entry().compareTo(number("order-limit")) == 0);

        // An alarm at the target and at the stop.
        AlertDesk alarms = program.services().find(AlertDesk.class).orElseThrow();
        press("idea-alarm");
        await("both alarms", () -> alarms.find("idee:" + best.id() + ":ziel").isPresent() && alarms.find("idee:" + best.id() + ":stopp").isPresent());
        await("the button says so", () -> onFx(() -> control("idea-alarm", ButtonBase.class).orElseThrow().isDisabled()));

        // Selling what is held: in the account it is held in.
        PositionAdvice held = board().positions().stream().filter(advice -> advice.position().practice() && advice.position().derivative()).findFirst().orElseThrow();
        choose(new BoardLine.Held(held));
        await("the position is explained", () -> text("idea-name").equals(held.position().label()));
        Thread.sleep(900);
        program.shot("ideas-held-warrant.png");
        press("idea-sell");
        await("the sale is filled in", () -> onFx(() -> program.context().accountOverview().practising() && control("order-sell", ToggleButton.class).orElseThrow().isSelected())
                && number("order-quantity") != null && number("order-quantity").compareTo(IdeaActions.pieces(held)) == 0);

        // Not interested: gone, and back again.
        choose(new BoardLine.Buy(board().buy().getFirst()));
        await("the idea again", () -> text("idea-name").equals(best.security().name()));
        onFx(() -> {
            control("idea-aside", MenuButton.class).orElseThrow().getItems().getFirst().fire();
            return null;
        });
        await("the idea is gone", () -> board().idea(best.id()).isEmpty());
        await("the way back", () -> onFx(() -> control("ideas-back", ButtonBase.class).isPresent()));
        program.shot("ideas-aside.png");
        press("ideas-back");
        await("the idea is back", () -> board().idea(best.id()).isPresent());

        assertEquals(bankOrders, program.account().orders(BANK), "no order went to the bank");
        assertEquals(practiceOrders, practice.broker().practiceOrders(practice.account()), "and none to the practice account");
        System.out.println("BOARD " + board().buy().stream().map(entry -> entry.idea().security().name() + " " + IdeaText.odds(entry.idea().levels())).toList());
    }
}
