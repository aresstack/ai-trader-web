package demo.ui.fx.trading;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.trading.position.PositionNote;
import com.aresstack.aitrader.application.trading.position.PositionWatch;
import com.aresstack.aitrader.application.trading.position.WatchedPosition;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.practice.PracticeOrder;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.research.ideas.IdeasDesk;
import demo.ui.fx.ui.ChoiceMenu;
import javafx.css.PseudoClass;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The positions window in the whole program: what it says about the demo depot and the practice account, and what its buttons do. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PositionsViewTest {
    private static final AccountId BANK = new AccountId("DEMO-DEPOT-1");
    private static final String SHARE = "depot:DEMO-G", CALL = "depot:DEMO-OC1", BOUND = "depot:DEMO-C", PRACTISED = "UEBUNG-1:DEMO-J";

    @TempDir Path home;

    @Test void everyPositionSaysHowItStandsAndHelpIsOneClickAway() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home); Window window = Window.open(desk, 1000)) {
            List<WatchedPosition> all = window.cards().stream().map(PositionCard::held).toList();
            assertTrue(all.stream().anyMatch(held -> held.position().practising()) && all.stream().anyMatch(held -> !held.position().practising()), "both accounts in one list");
            assertTrue(all.stream().allMatch(held -> held.state().isPresent()), "none without a word");
            assertEquals(all.stream().map(WatchedPosition::urgency).sorted().toList(), all.stream().map(WatchedPosition::urgency).toList(), "the most pressing first");
            assertEquals(all.stream().filter(WatchedPosition::urgent).count() + " zum Ansehen", text(window.root(), "positions-summary"));
            assertTrue(words(window.card(PRACTISED)).contains("Übungskonto · 10 Stück"), "play money is named as such: " + words(window.card(PRACTISED)));

            // One click: the position beside the list. The other windows stay as they are.
            window.click(SHARE);
            await("the detail shows it", () -> text(window.root(), "position-title").equals("Demo Automobil AG"));
            assertTrue(onFx(() -> window.root().lookup("#position-chart").isVisible()));
            Thread.sleep(300);
            assertFalse("DEMO-G".equals(picked(desk)), "a click only shows it here");
            // Two clicks: also in the windows that go by lists. The frame says which position these show.
            window.click(SHARE, 1);
            window.click(SHARE, 2);
            await("the chart goes along", () -> "DEMO-G".equals(picked(desk)));
            await("it has the frame", () -> framed(window.card(SHARE)));
            window.click(CALL);
            await("the detail shows another one", () -> text(window.root(), "position-title").startsWith("Call"));
            assertTrue(framed(window.card(SHARE)) && !framed(window.card(CALL)), "the frame stays");
            assertEquals("DEMO-G", picked(desk));
            window.click(SHARE);

            // Without a stop there is a button in its place; a click sets it, and the window says what would be left then.
            AlertDesk alarms = desk.services().find(AlertDesk.class).orElseThrow();
            press(window.root(), "position-set-stop");
            await("the stop is watched", () -> alarms.find(SHARE.replace("depot", "position:depot") + ":stop").isPresent());
            await("the window knows it", () -> onFx(() -> window.root().lookup("#position-at-stop").getParent().isVisible())
                    && window.held(SHARE).range().stop() != null);
            press(window.root(), "position-set-target");
            await("the target, too", () -> window.held(SHARE).range().target() != null && window.held(SHARE).state().orElseThrow().text().contains("bis zum Ziel"));
            Alert stop = alarms.find("position:" + SHARE + ":stop").orElseThrow();
            assertEquals(0, ((PriceCondition) stop.condition()).price().compareTo(window.held(SHARE).range().stop().price()));
            // The trade ideas know it, and with them the watchlist, so nobody advises one any more.
            await("the trade ideas know it", () -> advice(desk, "DEMO-G").position().stop() != null);

            // Moved or deleted elsewhere, this window follows.
            alarms.remove(stop.id());
            await("the button is back", () -> onFx(() -> window.root().lookup("#position-set-stop").getParent().isVisible()));
        }
    }

    @Test void aSaleIsFilledInWhereThePositionLiesAndNothingIsSent() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home); Window window = Window.open(desk, 1000)) {
            PracticeDesk practice = desk.services().find(PracticeDesk.class).orElseThrow();
            AccountId account = practice.broker().ownAccounts().getFirst();
            List<PracticeOrder> practised = practice.broker().practiceOrders(account);
            var ordered = List.copyOf(desk.account().orders(BANK));

            window.help(CALL).fire();
            await("the ticket of the bank is filled in", () -> "400".equals(text("order-quantity")));
            assertEquals(BANK, selected(desk));
            assertFalse(onFx(() -> control("order-practice", Node.class).isPresent()));

            window.help(PRACTISED).fire();
            await("the ticket of the practice account is filled in", () -> onFx(() -> control("order-practice", Node.class).isPresent()) && "10".equals(text("order-quantity")));
            assertEquals(account, selected(desk));

            window.help(CALL).fire();
            await("and back again", () -> onFx(() -> control("order-practice", Node.class).isEmpty()) && "400".equals(text("order-quantity")) && BANK.equals(selected(desk)));

            // Every piece of this one waits in an order already, so that order is what helps.
            assertEquals("Order ansehen", onFx(() -> window.help(BOUND).getText()));
            window.help(BOUND).fire();
            await("the list of orders is open", () -> desk.workspace().state().panels().stream().anyMatch(panel -> panel.kind() == PanelKind.ORDERS)
                    || onFx(() -> control("own-orders", Node.class).isPresent()));
            Thread.sleep(500);
            assertEquals(ordered, desk.account().orders(BANK), "nothing was sent");
            assertEquals(practised, practice.broker().practiceOrders(account), "nothing was sent");
        }
    }

    @Test void aNarrowWindowShowsTheListOrOnePosition() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home); Window window = Window.open(desk, 330)) {
            assertTrue(onFx(() -> window.root().lookup("#position-detail") == null));
            window.click(CALL);
            await("the position stands in the list's place", () -> onFx(() -> window.root().lookup("#position-detail") != null && window.root().lookup("#positions-list") == null));
            // The second of two clicks goes to what stands there now. It still means the card, not the button under the mouse.
            Button sell = (Button) onFx(() -> window.root().lookup("#position-sell"));
            mouse(sell, MouseEvent.MOUSE_PRESSED, 2);
            assertFalse(onFx(sell::isArmed));
            mouse(sell, MouseEvent.MOUSE_RELEASED, 2);
            mouse(sell, MouseEvent.MOUSE_CLICKED, 2);
            await("the windows that go by lists show it", () -> "DEMO-OC1".equals(picked(desk)));
            mouse(sell, MouseEvent.MOUSE_PRESSED, 1);
            assertTrue(onFx(sell::isArmed), "later it is a button like any other");
            onFx(() -> {
                sell.disarm();
                return null;
            });
            assertEquals("Call 70,00 € auf Demo Chemie AG", text(window.root(), "position-title"));
            assertTrue(onFx(() -> window.root().lookup("#position-successor").isVisible()), "a warrant that ends can be replaced");
            press(window.root(), "position-back");
            assertTrue(onFx(() -> window.root().lookup("#positions-list") != null && window.root().lookup("#position-detail") == null));

            // By keyboard: down to the next, Enter opens it and passes it on.
            PositionCard first = window.cards().getFirst(), second = window.cards().get(1);
            key(first, KeyCode.DOWN);
            key(second, KeyCode.ENTER);
            await("the second one is open", () -> onFx(() -> window.root().lookup("#position-detail") != null)
                    && text(window.root(), "position-title").endsWith(onFx(() -> PositionWords.name(second.held()))));
            String wanted = onFx(() -> second.held().position().instrument().id());
            await("the others show it, too", () -> wanted.equals(picked(desk)));

            // Wider, there is room for both.
            onFx(() -> {
                window.stage.setWidth(1000);
                return null;
            });
            await("list and position side by side", () -> onFx(() -> window.root().lookup("#position-detail") != null && window.root().lookup("#positions-list") != null));
            assertFalse(onFx(() -> window.root().lookup("#position-back").isVisible()));
        }
    }

    @Test void oneAccountCanBeLookedAtAlone() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            try (Window window = Window.open(desk, 1000)) {
                int all = window.cards().size();
                choose(window, "Übungskonto");
                await("only the practice account", () -> window.cards().stream().allMatch(card -> card.held().position().practising()));
                int practised = window.cards().size();
                choose(window, "Depot");
                await("only the depot", () -> window.cards().stream().noneMatch(card -> card.held().position().practising()));
                assertEquals(all, practised + window.cards().size());
            }
            // The next window begins with what was chosen last.
            try (Window window = Window.open(desk, 1000)) {
                assertTrue(window.cards().stream().noneMatch(card -> card.held().position().practising()));
            }
        }
    }

    @Test void aReachedStopComesToTheTop() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home); Window window = Window.open(desk, 1000)) {
            window.click(SHARE);
            press(window.root(), "position-set-stop");
            await("the stop is set", () -> window.held(SHARE).range().stop() != null);
            BigDecimal below = window.held(SHARE).range().stop().price().subtract(BigDecimal.ONE);
            var listing = window.held(SHARE).position().listing();
            desk.quote(listing, below.toPlainString(), below.add(new BigDecimal("0.02")).toPlainString());
            await("it comes first", () -> window.cards().getFirst().held().position().key().equals(SHARE));
            WatchedPosition held = window.held(SHARE);
            assertEquals("Stopp unterschritten", held.state().orElseThrow().title());
            assertEquals(PositionNote.Urgency.ACT, held.urgency());
            assertTrue(text(window.root(), "positions-summary").startsWith("1 dringend"), text(window.root(), "positions-summary"));
            assertEquals("Verkaufen", onFx(() -> window.help(SHARE).getText()));
        }
    }

    // ---- the window ----

    /** The view in a window of its own, so that its width can be chosen. */
    private record Window(DemoDesk desk, Stage stage, PositionsView root) implements AutoCloseable {
        static Window open(DemoDesk desk, double width) throws Exception {
            Window window = onFx(() -> {
                PositionsView view = new PositionsView(desk.context(), desk.workspace());
                Stage stage = new Stage();
                stage.setScene(new Scene(view, width, 640));
                stage.getScene().getStylesheets().setAll(desk.stage().getScene().getStylesheets());
                stage.show();
                return new Window(desk, stage, view);
            });
            PositionWatch watch = desk.services().find(PositionWatch.class).orElseThrow();
            // The trade ideas need a moment after the start until they advise something about each of them.
            await("everything was looked at", () -> watch.now().complete() && !window.cards().isEmpty()
                    && window.cards().stream().allMatch(card -> card.held().seen() && card.held().advice() != null));
            return window;
        }

        List<PositionCard> cards() throws Exception {
            return onFx(() -> Optional.ofNullable((Parent) root.lookup("#positions-list")).map(list -> list.getChildrenUnmodifiable().stream()
                    .map(PositionCard.class::cast).toList()).orElse(List.of()));
        }

        PositionCard card(String key) throws Exception {
            return cards().stream().filter(card -> card.held().position().key().equals(key)).findFirst().orElseThrow();
        }

        WatchedPosition held(String key) throws Exception {
            return card(key).held();
        }

        Help help(String key) throws Exception {
            return new Help(card(key).state().button());
        }

        void click(String key) throws Exception {
            click(key, 1);
        }

        /** @param count 1 for the first of two clicks, 2 for the second */
        void click(String key, int count) throws Exception {
            mouse(card(key).lookup(".position-name"), MouseEvent.MOUSE_CLICKED, count);
        }

        @Override public void close() throws Exception {
            onFx(() -> {
                stage.close();
                root.close();
                return null;
            });
        }
    }

    /** The one button of a card. */
    private record Help(Button button) {
        void fire() throws Exception {
            onFx(() -> {
                assertFalse(button.isDisabled(), button.getText());
                button.fire();
                return null;
            });
        }

        String getText() {
            return button.getText();
        }
    }

    private static void choose(Window window, String label) throws Exception {
        onFx(() -> {
            ((ChoiceMenu<?>) window.root().lookup("#positions-place")).getItems().stream().filter(item -> label.equals(item.getText())).findFirst().orElseThrow().fire();
            return null;
        });
    }

    private static void mouse(Node node, EventType<MouseEvent> type, int count) throws Exception {
        onFx(() -> {
            var at = node.localToScene(4, 4);
            Event.fireEvent(node, new MouseEvent(type, at.getX(), at.getY(), 0, 0, MouseButton.PRIMARY, count,
                    false, false, false, false, true, false, false, true, false, true, null));
            return null;
        });
    }

    /** What the windows that go by lists show. */
    private static String picked(DemoDesk desk) throws Exception {
        return onFx(() -> desk.workspace().selection(WorkspaceState.DEFAULT_GROUP).map(selection -> selection.instrument().id()).orElse(null));
    }

    private static boolean framed(PositionCard card) throws Exception {
        return onFx(() -> card.getPseudoClassStates().contains(PseudoClass.getPseudoClass("picked")));
    }

    private static void key(Node node, KeyCode code) throws Exception {
        onFx(() -> {
            node.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
            return null;
        });
    }

    private static void press(Parent root, String id) throws Exception {
        await(id + " can be pressed", () -> onFx(() -> root.lookup("#" + id) instanceof Button button && !button.isDisabled()));
        onFx(() -> {
            ((Button) root.lookup("#" + id)).fire();
            return null;
        });
    }

    private static String text(Parent root, String id) throws Exception {
        return onFx(() -> root.lookup("#" + id) instanceof Labeled label ? label.getText() : "");
    }

    private static String text(String id) throws Exception {
        return onFx(() -> control(id, Node.class).map(node -> node instanceof TextField field ? field.getText() : node instanceof Labeled label ? label.getText() : "").orElse(""));
    }

    private static String words(Parent card) throws Exception {
        return onFx(() -> String.join(" | ", card.lookupAll(".label").stream().map(node -> ((Labeled) node).getText()).toList()));
    }

    private static PositionAdvice advice(DemoDesk desk, String share) {
        return desk.services().find(IdeasDesk.class).orElseThrow().ideas().board().positions().stream()
                .filter(advice -> !advice.position().practice() && !advice.position().derivative() && advice.position().security().name().equals(desk.instrument(share).name())).findFirst().orElseThrow();
    }

    private static AccountId selected(DemoDesk desk) throws Exception {
        return onFx(() -> desk.context().accountOverview().selectedProperty().get());
    }
}
