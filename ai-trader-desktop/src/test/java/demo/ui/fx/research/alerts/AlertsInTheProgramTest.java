package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertRequest;
import com.aresstack.aitrader.application.alerts.AlertView;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.conditions.EntryCondition;
import com.aresstack.aitrader.domain.alerts.conditions.ListCondition;
import com.aresstack.aitrader.domain.alerts.conditions.NearOrderCondition;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.theme.ThemeManager;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;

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
    private Cards cards;

    /** The program at this moment, with whatever an earlier run has left. */
    private void start(String time) throws Exception {
        program = DemoDesk.open(home, time);
        cards = new Cards(program);
    }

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

    private boolean unread() throws Exception {
        return onFx(() -> program.stage().getScene().getRoot().lookup("#notice-bell").lookup(".notice-dot").isVisible());
    }

    @Test void anAlarmIsSetGoesOffAndItsCardOpensTheChart() throws Exception {
        start("2026-03-02T11:30:00Z");
        Instrument other = program.instrument("DEMO-T1");
        BigDecimal price = program.price(other);
        BigDecimal mark = price.multiply(new BigDecimal("0.98")).setScale(2, java.math.RoundingMode.HALF_UP);
        Alert alert = desk().add(AlertRequest.below(other, null, mark));
        await("the desk follows the price", () -> desk().view(alert.id()).orElseThrow().spot() != null);
        cards.saying("Alarm gesetzt");
        cards.shot("alerts-set.png");

        program.price(other, mark.subtract(new BigDecimal("0.40")).toPlainString());
        await("the card of the alarm is up", () -> cards.any(" unter ") && !cards.any("Alarm gesetzt"));
        assertTrue(unread(), "the bell says so too");
        cards.shot("alerts-gone-off.png");
        onFx(() -> {
            ThemeManager.get().preview(Theme.DARK);
            return null;
        });
        cards.shot("alerts-gone-off-dark.png");

        cards.click(other.name() + " unter " + AlertText.price(mark, "EUR"));
        await("it is confirmed", () -> !desk().find(alert.id()).orElseThrow().unseen());
        await("the chart of that security is in front", () -> Stagehand.get().window(PanelKind.CHART.id())
                .map(id -> Stagehand.get().read(id, 1, 1, "").contains(other.name())).orElse(false));
        assertFalse(unread());
    }

    /** Whoever keeps shares wants to hear of any of them, without an alarm for each. */
    @Test void oneAlarmWatchesAWholeListAndTellsOfAllOfThemOnOneCard() throws Exception {
        start("2026-03-02T11:30:00Z");
        Instrument energy = program.instrument("DEMO-D"), bank = program.instrument("DEMO-E");
        AlertActions actions = program.services().find(AlertActions.class).orElseThrow();
        onFx(() -> {
            actions.open(program.stage().getScene().getRoot(), 500, 250, energy, null, null);
            return null;
        });
        await("the strip is there", () -> onFx(() -> actions.showing() != null));
        AlertInput strip = onFx(actions::showing);
        String each = "Jeder in „Demo-Werte“";
        MenuButton subject = onFx(() -> (MenuButton) strip.lookup("#alert-subject"));
        await("the lists are offered", () -> onFx(() -> {
            subject.show();
            boolean there = subject.getItems().stream().anyMatch(item -> each.equals(item.getText()));
            subject.hide();
            return there;
        }));
        onFx(() -> {
            subject.show();
            return null;
        });
        shot("alerts-list-choice.png");
        onFx(() -> {
            subject.getItems().stream().filter(item -> each.equals(item.getText())).findFirst().orElseThrow().fire();
            subject.hide();
            return null;
        });
        assertEquals(each, onFx(subject::getText));
        // No price fits several shares, so it is how much one of them falls today.
        assertEquals("Veränderung", onFx(() -> ((MenuButton) strip.lookup("#alert-kind")).getText()));
        String reach = onFx(() -> ((Label) strip.lookup("#alert-hint")).getText());
        assertTrue(reach.startsWith("Gilt für ") && reach.endsWith(" Werte"), reach);
        shot("alerts-list-strip.png");
        onFx(() -> {
            ((Button) strip.lookup("#alert-set")).fire();
            return null;
        });
        await("it is set", () -> desk().all().stream().anyMatch(alert -> alert.condition() instanceof ListCondition));
        Alert whole = desk().all().stream().filter(alert -> alert.condition() instanceof ListCondition).findFirst().orElseThrow();
        assertEquals(each, whole.name());
        assertTrue(whole.repeating(), "each of them, and also tomorrow");
        cards.saying(each);
        await("all of them are watched", () -> desk().view(whole.id()).filter(view -> !view.beginning() && view.parts().size() > 5).isPresent());

        fall(energy, "0.94");
        String first = cards.saying(energy.name() + " heute −6");
        assertTrue(first.contains("Aus „Demo-Werte“"), first);
        fall(bank, "0.93");
        String both = cards.saying("2 Alarme aus „Demo-Werte“");
        assertTrue(both.contains(energy.name() + " −6") && both.contains(bank.name() + " −7"), both);
        assertFalse(cards.any(energy.name() + " heute −6"), "it stands on the common card now: " + cards.all());
        cards.shot("alerts-list-card.png");
        onFx(() -> {
            ThemeManager.get().preview(Theme.DARK);
            return null;
        });
        cards.shot("alerts-list-card-dark.png");

        // A click on one of the lines is about that one only.
        cards.follow(bank.name());
        await("its chart is in front", () -> Stagehand.get().window(PanelKind.CHART.id())
                .map(id -> Stagehand.get().read(id, 1, 1, "").contains(bank.name())).orElse(false));
        await("it is done with", () -> desk().unseen().stream().map(alert -> alert.instrument().id()).toList().equals(List.of(energy.id())));
        await("the other one is still there", () -> !cards.any("2 Alarme") && cards.any(energy.name() + " −6"));
        assertEquals(AlertView.State.ARMED, desk().view(whole.id()).orElseThrow().state(), "and the list goes on being watched");
    }

    private void fall(Instrument instrument, String part) {
        program.price(instrument, program.price(instrument).multiply(new BigDecimal(part)).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString());
    }

    /** With the strip and its menus, which are windows of their own. */
    private static void shot(String name) throws Exception {
        Thread.sleep(350);
        onFx(() -> {
            UiPreview.screen(name);
            return null;
        });
    }

    @Test void anExecutedOrderIsToldWithoutHavingToAskForIt() throws Exception {
        start("2026-03-02T11:30:00Z");
        Instrument share = program.instrument("DEMO-A");
        BigDecimal price = program.price(share);
        assertTrue(cards.all().isEmpty(), "what the program brings along is no news: " + cards.all());
        assertEquals(List.of("eine Order wird ausgeführt"), desk().all().stream().map(Alert::text).toList());
        AccountId depot = program.context().accountOverview().selectedProperty().get();
        program.account().workingOrder(depot, "DEMO-OWN", share.id(), OrderDraft.Side.BUY, "10", price.toPlainString());
        await("the order is known", () -> program.context().orders().feed().state().orders().stream()
                .anyMatch(order -> order.id().equals("DEMO-OWN")));
        assertTrue(offered(NearOrderCondition.KIND, share), "there is an order now that the price can come close to");
        program.account().fill(depot, "DEMO-OWN", "10", price.toPlainString());
        String said = cards.saying("Order ausgeführt");
        assertTrue(said.contains("Kauf 10 Stück " + share.name() + " zu "), said);
        await("the entry price is known", () -> offered(EntryCondition.KIND, share));
        cards.shot("alerts-order.png");
    }

    @Test void whatHappenedWhileTheProgramWasOffIsToldAtTheNextStart() throws Exception {
        start("2026-03-02T09:00:00Z");
        Instrument share = program.instrument("DEMO-A");
        BigDecimal price = program.price(share);
        // Close enough on both sides that one of them is reached by the evening.
        desk().add(AlertRequest.above(share, null, price.multiply(new BigDecimal("1.002")).setScale(2, java.math.RoundingMode.HALF_UP)));
        desk().add(AlertRequest.below(share, null, price.multiply(new BigDecimal("0.998")).setScale(2, java.math.RoundingMode.HALF_UP)));
        await("both are watched", () -> desk().views().stream().filter(view -> view.alert().instrument() != null).allMatch(view -> view.spot() != null));
        program.close();

        start("2026-03-02T16:00:00Z");
        cards.saying("während du weg warst");
        cards.shot("alerts-missed.png");
        assertTrue(desk().all().stream().anyMatch(Alert::unseen));
        assertEquals(1, cards.all().size(), cards.all().toString());
    }
}
