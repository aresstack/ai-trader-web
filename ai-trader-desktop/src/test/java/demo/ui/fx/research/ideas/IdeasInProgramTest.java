package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.sources.PositionAlarms;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.ideas.HeldPosition;
import com.aresstack.aitrader.domain.ideas.IdeaBoard;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaProduct;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.ideas.RefusedIdea;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.workspace.ActiveDesk;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListCell;
import javafx.scene.control.MenuButton;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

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

    /** Proposes one share after the other, as an advisor would, until one passes the checks; its name. */
    private String advised() throws Exception {
        List<IdeaSecurity> shares = new ArrayList<>(board().refused().stream().map(RefusedIdea::security).toList());
        desk().ideas().book().entries().stream().filter(entry -> !entry.open()).map(entry -> entry.idea().security()).filter(share -> !shares.contains(share)).forEach(shares::add);
        List<String> answers = new ArrayList<>();
        for (IdeaSecurity share : shares) {
            String answer = tool("ideas_record", Map.of("advisor", "Politikberater", "security", share.isin(), "against", "Der Auftrag ist noch nicht unterschrieben.",
                    "reasons", List.of(Map.of("origin", "company", "text", "Der Auftragsbestand stieg um 18 %.", "source", "Demo-Geschäftsbericht vom 26.2."),
                            Map.of("origin", "news", "text", "Ein Großauftrag des Bundes steht kurz vor dem Abschluss.", "source", "Demo-Nachrichten vom 1.3."))));
            if (answer.startsWith("Eingetragen")) return share.name();
            answers.add(share.name() + ": " + answer);
        }
        throw new AssertionError("Every proposal was turned down: " + String.join("\n", answers));
    }

    /** What an advisor gets to read. */
    private String tool(String name, Map<String, Object> arguments) throws Exception {
        return program.call(name, arguments).replace('\u00a0', ' ');
    }

    private static BigDecimal number(String field) throws Exception {
        return number(field, "$");
    }

    /** @param end what the number ends at, "$" for the end of the text */
    private static BigDecimal number(String field, String end) throws Exception {
        String text = onFx(() -> control(field, TextField.class).map(TextField::getText).orElse("")).replace('\u00a0', ' ').split(end)[0];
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

    private ProductTable.Way way(TraderProfile.Product kind) throws Exception {
        return onFx(() -> control("idea-products", ProductTable.class).orElseThrow().getItems().stream().filter(way -> way.kind() == kind).findFirst().orElseThrow());
    }

    private void choose(ProductTable.Way way) throws Exception {
        onFx(() -> {
            control("idea-products", ProductTable.class).orElseThrow().getSelectionModel().select(way);
            return null;
        });
    }

    /** What the order ticket is about. */
    private String inTicket() throws Exception {
        return onFx(() -> program.services().find(ActiveDesk.class).orElseThrow().get().selection(WorkspaceState.DEFAULT_GROUP)
                .map(selection -> selection.instrument().wkn() + " " + selection.instrument().isin()).orElse(""));
    }

    private void choose(BoardLine line) throws Exception {
        onFx(() -> {
            IdeaList list = control("ideas-list", IdeaList.class).orElseThrow();
            list.getSelectionModel().select(list.getItems().stream().filter(one -> one.key().equals(line.key())).findFirst().orElseThrow());
            return null;
        });
    }

    /** What the board says about a position now; it looks at the positions again every now and then. */
    private PositionAdvice now(PositionAdvice before) {
        return board().positions().stream().filter(advice -> advice.position().label().equals(before.position().label())
                && advice.position().practice() == before.position().practice()).findFirst().orElseThrow();
    }

    private static List<IdeaReason> said(PositionAdvice advice) {
        return Stream.concat(advice.reasons().stream(), advice.objections().stream()).toList();
    }

    private static void labels(Node node, List<Label> all) {
        if (node instanceof Label label && !label.getText().isEmpty()) all.add(label);
        if (node instanceof Parent parent) for (Node child : parent.getChildrenUnmodifiable()) labels(child, all);
    }

    /** Every text of every card in view has its place; what was arranged before it knew its style has none. */
    private static List<String> hiddenTexts() throws Exception {
        return onFx(() -> {
            List<Label> all = new ArrayList<>();
            for (Node cell : control("ideas-list", IdeaList.class).orElseThrow().lookupAll(".list-cell")) {
                if (cell.isVisible() && cell instanceof ListCell<?> known && !known.isEmpty()) labels(known.getGraphic(), all);
            }
            assertFalse(all.isEmpty(), "no card in view");
            return all.stream().filter(label -> label.getHeight() < 8 || label.getWidth() < 4).map(Label::getText).toList();
        });
    }

    @Test void anIdeaIsExplainedPractisedWatchedAndPutAside() throws Exception {
        program = DemoDesk.open(home);
        await("the first ideas", () -> !board().buy().isEmpty());
        IdeasAtRest.await(program);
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
        for (PositionAdvice advice : board.positions()) {
            HeldPosition position = advice.position();
            assertTrue(position.price() != null && position.price().compareTo(advice.price()) == 0, "judged at the price of now: " + advice);
            boolean rising = position.needs() == null || position.needs().rising();
            if (advice.action() == PositionAdvice.Action.TRAIL_STOP) assertTrue(rising == advice.stop().compareTo(advice.price()) < 0, "a stop on the wrong side: " + advice);
        }

        // The window opens with the best idea chosen and explained.
        String window = Stagehand.get().open(PanelKind.IDEAS, null);
        Thread.sleep(900);
        program.shot("ideas-opened.png");
        Stagehand.get().maximise(window, true);
        TradeIdea best = board().buy().getFirst().idea();
        await("the best idea is explained", () -> text("idea-name").equals(best.security().name()));
        assertEquals(best.summary(), text("idea-sentence"));
        // Beside it real products at today's prices, the warrant first; no invented one stands next to a real one.
        await("a warrant that can be bought", () -> way(TraderProfile.Product.WARRANT).real());
        await("the other kinds", () -> way(TraderProfile.Product.KNOCK_OUT).real() && way(TraderProfile.Product.CERTIFICATE).real());
        ProductTable.Way warrant = way(TraderProfile.Product.WARRANT);
        assertEquals(List.of(TraderProfile.Product.WARRANT, TraderProfile.Product.SHARE, TraderProfile.Product.KNOCK_OUT, TraderProfile.Product.CERTIFICATE),
                onFx(() -> control("idea-products", ProductTable.class).orElseThrow().getItems().stream().map(ProductTable.Way::kind).toList()));
        assertEquals(warrant.name(), onFx(() -> control("idea-products", ProductTable.class).orElseThrow().chosenProperty().get().name()), "the buttons are about it");
        assertTrue(text("idea-paper").contains("WKN " + warrant.product().terms().product().wkn()) && text("idea-paper").contains("Hebel"), text("idea-paper"));
        assertTrue(warrant.chance() > best.levels().chancePercent(), "a warrant makes more of the way to the target than the share: " + warrant);
        // Whether it is dear at the moment, and what the rule brought with warrants so far.
        assertTrue(text("idea-paper").endsWith(" bewertet"), text("idea-paper"));
        assertEquals(warrant.calm().replace('\u00a0', ' '), text("idea-calm"));
        assertEquals(IdeaText.warrant(best.record()).replace('\u00a0', ' '), text("idea-measured-warrant"));
        String everything = Stagehand.get().read(window, 60, 0, "").toString().replace('\u00a0', ' ');
        for (String part : List.of("Kaufen", "Halten oder Verkaufen", "Dafür", "Einstieg", "Stopp", "Ziel")) {
            assertTrue(everything.contains(part), part + " is missing in " + everything);
        }
        // An advisor gives the same answer, and "this idea" is the one in front.
        String told = tool("ideas_today", Map.of());
        for (IdeaEntry entry : board().buy()) assertTrue(told.contains(entry.idea().security().name() + " (ISIN " + entry.idea().security().isin()), told);
        for (PositionAdvice advice : board().positions()) assertTrue(told.contains(advice.position().label()), told);
        String explained = tool("ideas_explain", Map.of());
        assertTrue(explained.startsWith("Im Fenster gewählt: " + best.security().name()), explained);
        for (var objection : best.objections()) assertTrue(explained.contains(objection.text().replace('\u00a0', ' ')), explained);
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

        // A chart that shows the same is not painted anew when the window around it is laid out.
        onFx(() -> {
            IdeaChart chart = (IdeaChart) program.stage().getScene().lookup(".idea-chart");
            List<Node> painted = List.copyOf(chart.getChildrenUnmodifiable());
            chart.requestLayout();
            chart.layout();
            assertTrue(painted.size() > 8 && painted.equals(chart.getChildrenUnmodifiable()), "painted anew: " + painted);
            return null;
        });

        // Two advisors weigh it up, only when they are asked, and with nothing but the figures of the idea.
        assertFalse(onFx(() -> control("idea-speech-pro", Label.class).isPresent()), "nobody speaks unasked");
        press("idea-weigh");
        await("they think about it", () -> onFx(() -> control("idea-weigh", ButtonBase.class).orElseThrow().isDisabled()));
        program.shot("ideas-weighing.png");
        await("both have spoken", () -> !text("idea-speech-pro").isEmpty() && !text("idea-speech-contra").isEmpty());
        assertTrue(text("idea-speech-pro").contains(best.reasons().getFirst().text().replace('\u00a0', ' ').split("(?<=[^\\d]\\.) ")[0]), text("idea-speech-pro"));
        IdeaProduct spoken = best.product(TraderProfile.Product.WARRANT).orElseThrow();
        assertTrue(text("idea-speech-pro").contains("bringt dir dein Optionsschein etwa " + Math.round(spoken.chancePercent()) + " %"), text("idea-speech-pro"));
        assertTrue(text("idea-speech-contra").contains("Am Stopp verlierst du mit dem Optionsschein etwa " + Math.round(spoken.riskPercent()) + " %"), text("idea-speech-contra"));
        assertTrue(tool("ideas_explain", Map.of()).contains("Handel dagegen: " + text("idea-speech-contra")), "an advisor who is asked later knows what was said");
        Thread.sleep(300);
        program.shot("ideas-weighed-dark.png");
        onFx(() -> {
            ThemeManager.get().preview(Theme.METAL);
            return null;
        });
        size(1366, 768);
        program.shot("ideas-weighed-small.png");
        size(1920, 1080);

        // Two clicks into the practice account: the ticket is filled in with the warrant, the user sends it.
        press("idea-practice");
        await("the ticket of the practice account", () -> text("order-practice-origin").startsWith("Idee: "));
        await("the warrant in the ticket", () -> inTicket().contains(warrant.product().terms().product().wkn()));
        await("its price", () -> number("order-limit") != null && BigDecimal.valueOf(way(TraderProfile.Product.WARRANT).price()).compareTo(number("order-limit")) == 0);
        assertTrue(number("order-follow-up-stop").compareTo(number("order-limit")) < 0 && number("order-follow-up-limit").compareTo(number("order-limit")) > 0,
                "stop and target are prices of the warrant");
        assertTrue(number("order-quantity").signum() > 0 && number("order-quantity").compareTo(warrant.quantity()) <= 0, number("order-quantity") + " of " + warrant.quantity());
        assertEquals("Idee: " + desk().ideas().sourceName(best.leadSource()), text("order-practice-origin"));
        // The cards are drawn anew while the ticket finds its place beside them.
        for (int i = 0; i < 3; i++) {
            desk().ideas().refreshPositions();
            Thread.sleep(300);
            assertEquals(List.of(), hiddenTexts(), "round " + i);
        }
        program.shot("ideas-practice.png");

        // The share itself instead: its own marks.
        choose(way(TraderProfile.Product.SHARE));
        press("idea-practice");
        await("the share in the ticket", () -> inTicket().contains(best.security().isin()));
        await("its entry", () -> number("order-limit") != null && best.levels().entry().compareTo(number("order-limit")) == 0);
        assertPrice(best.levels().stop(), number("order-follow-up-stop"), "stop");
        assertPrice(best.levels().target(), number("order-follow-up-limit"), "target");
        assertTrue(number("order-quantity").signum() > 0);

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
        // Not only its price is looked at: news, figures and what goes on in the world speak about it too.
        await("news and figures about it", () -> said(now(held)).stream().map(IdeaReason::origin).toList().containsAll(List.of(ReasonOrigin.NEWS, ReasonOrigin.COMPANY)));
        Thread.sleep(900);
        program.shot("ideas-held-warrant.png");
        // Whatever comes in while one reads stands there as well, and nothing of it is left out.
        await("every reason beside it", () -> {
            List<String> beside = onFx(() -> {
                List<Label> all = new ArrayList<>();
                labels(control("idea-reasons", Parent.class).orElseThrow(), all);
                return all.stream().map(label -> label.getText().replace('\u00a0', ' ')).toList();
            });
            return beside.containsAll(said(now(held)).stream().map(reason -> reason.text().replace('\u00a0', ' ')).toList());
        });
        // An advisor asked by the number of the paper speaks of the same position.
        HeldPositions.Paper paper = desk().paper(held.position()).orElseThrow();
        String judged = tool("ideas_explain", Map.of("idea", paper.instrument().wkn()));
        assertTrue(judged.startsWith("Position " + held.position().label()) && judged.contains(now(held).title() + "."), judged);
        assertTrue(tool("ideas_explain", Map.of()).startsWith("Im Fenster gewählt: Position " + held.position().label()));
        press("idea-weigh");
        await("keep or sell", () -> !text("idea-speech-pro").isEmpty() && !text("idea-speech-contra").isEmpty());
        Thread.sleep(300);
        program.shot("ideas-held-weighed.png");
        press("idea-sell");
        await("the sale is filled in", () -> onFx(() -> program.context().accountOverview().practising() && control("order-sell", ToggleButton.class).orElseThrow().isSelected())
                && number("order-quantity") != null && number("order-quantity").compareTo(IdeaActions.pieces(held)) == 0);

        // What the price lets run on, but bad news speaks against, says so in the list already.
        IdeaReason bad = new IdeaReason("news", ReasonOrigin.NEWS, "Schlechte Nachricht vom 2. März: „Erfundene Meldung: Demo Industrie AG senkt den Ausblick“", "Demo Wire", 13);
        PositionAdvice calm = new PositionAdvice(held.position(), PositionAdvice.Action.LET_RUN, "Der Aufwärtstrend ist intakt.", held.reasons(), List.of(bad), null, held.price(),
                held.session(), List.of());
        List<BoardLine> before = onFx(() -> List.copyOf(control("ideas-list", IdeaList.class).orElseThrow().getItems()));
        await("bad news in the list, not only in the detail", () -> onFx(() -> {
            IdeaList list = control("ideas-list", IdeaList.class).orElseThrow();
            // Whatever is worked out meanwhile puts the true lines back.
            if (!list.getItems().getFirst().equals(new BoardLine.Held(calm))) list.show(List.of(new BoardLine.Held(calm), new BoardLine.Held(held)), Optional.empty());
            List<Label> all = new ArrayList<>();
            labels(list, all);
            return all.stream().anyMatch(label -> label.getText().replace('\u00a0', ' ').equals("Dagegen: " + bad.text()));
        }));
        program.shot("ideas-held-warning.png");
        assertEquals(List.of(), hiddenTexts());
        onFx(() -> {
            control("ideas-list", IdeaList.class).orElseThrow().show(before, Optional.empty());
            return null;
        });

        // Not interested: gone, the next best one takes its place, and back again.
        choose(new BoardLine.Buy(board().buy().getFirst()));
        await("the idea again", () -> text("idea-name").equals(best.security().name()));
        int places = board().buy().size();
        onFx(() -> {
            control("idea-aside", MenuButton.class).orElseThrow().getItems().getFirst().fire();
            return null;
        });
        await("the idea is gone", () -> board().idea(best.id()).isEmpty());
        await("the way back", () -> onFx(() -> control("ideas-back", ButtonBase.class).isPresent()));
        await("the next best one", () -> board().idea(best.id()).isEmpty() && board().buy().size() == places);
        program.shot("ideas-aside.png");
        press("ideas-back");
        await("the idea is back", () -> board().idea(best.id()).isPresent());

        // An advisor puts an idea forward. It passes the same checks, stands in the window under the advisor's name, and nothing is bought.
        String advised = advised();
        tool("ideas_explain", Map.of("idea", advised, "show", true));
        await("the advisor's idea in front", () -> text("idea-name").equals(advised));
        Thread.sleep(900);
        program.shot("ideas-advisor.png");
        assertTrue(tool("ideas_results", Map.of("of", "Politik")).contains("Berater Politik"));

        // Whoever goes on from an idea takes its prices along: to the alarms of what he bought, and to the search for products.
        TradeIdea followed = board().buy().stream().map(IdeaEntry::idea).filter(idea -> !idea.id().equals(best.id())).findFirst().orElseThrow();
        Instrument share = program.context().overview().findInstruments(followed.security().isin()).instruments().getFirst();
        String offered = program.services().find(PositionAlarms.class).orElseThrow().stopFor(practice.account(), share, null).orElseThrow().text();
        assertTrue(offered.endsWith(", wie in der Handelsidee"), offered);
        choose(new BoardLine.Buy(board().buy().stream().filter(entry -> entry.idea().id().equals(followed.id())).findFirst().orElseThrow()));
        await("another idea", () -> text("idea-name").equals(followed.security().name()));
        await("its warrant", () -> onFx(() -> control("idea-products", ProductTable.class).orElseThrow().getItems().stream().anyMatch(way -> way.kind() == TraderProfile.Product.WARRANT)));
        choose(way(TraderProfile.Product.WARRANT));
        press("idea-search");
        await("the search starts with the target of the idea", () -> number("finder-target", " ") != null && number("finder-target", " ").compareTo(followed.levels().target()) == 0);
        assertPrice(followed.levels().stop(), number("finder-stop", " "), "stop of the search");
        program.shot("ideas-search.png");

        assertEquals(bankOrders, program.account().orders(BANK), "no order went to the bank");
        assertEquals(practiceOrders, practice.broker().practiceOrders(practice.account()), "and none to the practice account");
        System.out.println("BOARD " + board().buy().stream().map(entry -> entry.idea().security().name() + " " + IdeaText.odds(entry.idea().levels())).toList());
    }
}
