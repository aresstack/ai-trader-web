package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertRequest;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.conditions.EntryCondition;
import com.aresstack.aitrader.domain.alerts.conditions.NearOrderCondition;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.theme.ThemeManager;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The alarms in the whole running program: set, gone off, clicked, and told after a restart. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class AlertsInTheProgramTest {
    @TempDir Path home;
    private DemoDesk program;

    @AfterEach void close() throws Exception {
        onFx(() -> {
            ThemeManager.get().preview(Theme.METAL);
            return null;
        });
        if (program != null) program.close();
    }

    private AlertDesk desk() {
        return program.services().find(AlertDesk.class).orElseThrow();
    }

    private boolean offered(String kind, Instrument instrument) {
        return desk().kinds().find(kind).orElseThrow().unavailable(instrument).isEmpty();
    }

    /** The words on the cards at the lower right, one string for each. */
    private List<String> cards() throws Exception {
        return onFx(() -> program.stage().getScene().getRoot().lookupAll(".notice-card").stream()
                .map(card -> String.join(" | ", card.lookupAll(".label").stream().filter(Label.class::isInstance)
                        .map(AlertsInTheProgramTest::words).filter(text -> text != null && !text.isBlank()).toList())).toList());
    }

    /** What a label says; a number and its unit are kept on one line by a space of their own. */
    private static String words(Node label) {
        String text = ((Labeled) label).getText();
        return text == null ? null : text.replace('\u00a0', ' ');
    }

    /** The card with this heading. */
    private Optional<Node> card(String words) throws Exception {
        return onFx(() -> program.stage().getScene().getRoot().lookupAll(".notice-card").stream()
                .filter(card -> words.equals(words(card.lookup(".notice-title")))).findFirst());
    }

    private boolean unread() throws Exception {
        return onFx(() -> program.stage().getScene().getRoot().lookup("#notice-bell").lookup(".notice-dot").isVisible());
    }

    /** The cards come in within a moment. */
    private void shot(String name) throws Exception {
        Thread.sleep(400);
        program.shot(name);
    }

    private static void click(Node node) {
        node.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 5, 5, 5, 5, MouseButton.PRIMARY, 1, false, false, false, false,
                true, false, false, true, false, true, null));
    }

    @Test void anAlarmIsSetGoesOffAndItsCardOpensTheChart() throws Exception {
        program = DemoDesk.open(home);
        Instrument other = program.instrument("DEMO-T1");
        BigDecimal price = program.price(other);
        BigDecimal mark = price.multiply(new BigDecimal("0.98")).setScale(2, java.math.RoundingMode.HALF_UP);
        Alert alert = desk().add(AlertRequest.below(other, null, mark));
        await("the desk follows the price", () -> desk().view(alert.id()).orElseThrow().spot() != null);
        await("a card says that it is set", () -> cards().stream().anyMatch(card -> card.startsWith("Alarm gesetzt")));
        shot("alerts-set.png");

        program.price(other, mark.subtract(new BigDecimal("0.40")).toPlainString());
        await("the card of the alarm is up", () -> cards().stream().anyMatch(card -> card.contains(" unter ") && !card.startsWith("Alarm gesetzt")));
        assertTrue(unread(), "the bell says so too");
        shot("alerts-gone-off.png");
        onFx(() -> {
            ThemeManager.get().preview(Theme.DARK);
            return null;
        });
        shot("alerts-gone-off-dark.png");

        Node card = card(other.name() + " unter " + com.aresstack.aitrader.domain.alerts.AlertText.price(mark, "EUR")).orElseThrow();
        onFx(() -> {
            click(card);
            return null;
        });
        await("it is confirmed", () -> !desk().find(alert.id()).orElseThrow().unseen());
        await("the chart of that security is in front", () -> Stagehand.get().window(PanelKind.CHART.id())
                .map(id -> Stagehand.get().read(id, 1, 1, "").contains(other.name())).orElse(false));
        assertFalse(unread());
    }

    @Test void anExecutedOrderIsToldWithoutHavingToAskForIt() throws Exception {
        program = DemoDesk.open(home);
        Instrument share = program.instrument("DEMO-A");
        BigDecimal price = program.price(share);
        assertTrue(cards().isEmpty(), "what the program brings along is no news: " + cards());
        assertEquals(List.of("eine Order wird ausgeführt"), desk().all().stream().map(Alert::text).toList());
        AccountId depot = program.context().accountOverview().selectedProperty().get();
        program.account().workingOrder(depot, "DEMO-OWN", share.id(), OrderDraft.Side.BUY, "10", price.toPlainString());
        await("the order is known", () -> program.context().orders().feed().state().orders().stream()
                .anyMatch(order -> order.id().equals("DEMO-OWN")));
        assertTrue(offered(NearOrderCondition.KIND, share), "there is an order now that the price can come close to");
        program.account().fill(depot, "DEMO-OWN", "10", price.toPlainString());
        await("the card is up", () -> cards().stream().anyMatch(card -> card.startsWith("Order ausgeführt")));
        String said = cards().stream().filter(card -> card.startsWith("Order ausgeführt")).findFirst().orElseThrow();
        assertTrue(said.contains("Kauf 10 Stück " + share.name() + " zu "), said);
        await("the entry price is known", () -> offered(EntryCondition.KIND, share));
        shot("alerts-order.png");
    }

    @Test void whatHappenedWhileTheProgramWasOffIsToldAtTheNextStart() throws Exception {
        program = DemoDesk.open(home, "2026-03-02T09:00:00Z");
        Instrument share = program.instrument("DEMO-A");
        BigDecimal price = program.price(share);
        // Close enough on both sides that one of them is reached by the evening.
        desk().add(AlertRequest.above(share, null, price.multiply(new BigDecimal("1.002")).setScale(2, java.math.RoundingMode.HALF_UP)));
        desk().add(AlertRequest.below(share, null, price.multiply(new BigDecimal("0.998")).setScale(2, java.math.RoundingMode.HALF_UP)));
        await("both are watched", () -> desk().views().stream().filter(view -> view.alert().instrument() != null).allMatch(view -> view.spot() != null));
        program.close();

        program = DemoDesk.open(home, "2026-03-02T16:00:00Z");
        await("the card is up", () -> cards().stream().anyMatch(card -> card.contains("während du weg warst")));
        shot("alerts-missed.png");
        assertTrue(desk().all().stream().anyMatch(Alert::unseen));
        assertEquals(1, cards().size(), cards().toString());
    }
}
