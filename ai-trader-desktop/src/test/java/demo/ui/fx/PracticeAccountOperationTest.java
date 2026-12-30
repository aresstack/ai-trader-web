package demo.ui.fx;

import com.aresstack.aitrader.application.practice.PracticePosition;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import com.aresstack.aitrader.domain.practice.PracticeBooking;
import com.aresstack.aitrader.domain.practice.PracticeOrder;
import demo.ui.fx.notify.NoticeCenter;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.practice.PracticeWords;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.stage.Window;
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
 * A beginner practises: buys by right click, lets a limit and a stop order wait, sees the result after
 * fees, and finds everything unchanged after a restart. The demo depot next to it is never touched.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PracticeAccountOperationTest {
    @TempDir Path home;

    @Test void buysWaitsWinsLosesAndFindsEverythingAfterARestart() throws Exception {
        List<PracticeBooking> booked;
        List<PracticeOrder> ordered;
        AccountId account;
        try (DemoDesk desk = DemoDesk.open(home)) {
            PracticeDesk practice = desk.services().find(PracticeDesk.class).orElseThrow();
            // The demo's account has a past; this one begins anew.
            practice.broker().startOver(practice.broker().ownAccounts().getFirst(), new BigDecimal("10000"));
            Instrument bank = desk.application().context().overview().search("Demo Bank").getFirst();
            Listing xetra = desk.application().context().overview().listings(bank).stream()
                    .filter(listing -> listing.exchangeId().equals("XETRA")).findFirst().orElseThrow();
            desk.quote(xetra, "19.98", "20.00");
            var bankOrders = List.copyOf(desk.application().demoBroker().accountDataPort().orders(new AccountId("DEMO-DEPOT-1")));

            // Buying: right click on a security, number of pieces, send, yes.
            rightClick(desk, bank, xetra, null, "practice-buy");
            await("the ticket is for the practice account", () -> onFx(() -> control("order-practice", Label.class).isPresent()));
            account = onFx(() -> desk.application().context().accountOverview().selectedProperty().get());
            assertTrue(PracticeAccounts.isPractice(account), account.value());
            enter("order-quantity", "100");
            await("the costs are named while typing", () -> onFx(() -> control("order-practice-costs", Label.class)
                    .filter(label -> label.getText().contains("€")).isPresent()));
            desk.shot("practice-1-ticket.png");
            press("order-send");
            await("the overview asks", () -> onFx(() -> control("order-confirm-send", ButtonBase.class).isPresent()));
            shotOfDialog("practice-2-confirm.png");
            press("order-confirm-send");
            await("the purchase is in the account", () -> practice.broker().positions(account).size() == 1);
            PracticePosition bought = practice.broker().positions(account).getFirst();
            assertEquals(0, new BigDecimal("100").compareTo(bought.quantity()));
            assertTrue(bought.result().signum() < 0, "spread and fee are gone at once: " + bought.result());
            await("the bell knows of the purchase", () -> desk.services().find(NoticeCenter.class).orElseThrow().history().entries().stream()
                    .anyMatch(entry -> entry.notice().title().equals("Übung: Demo Bank AG gekauft")));

            assertEquals(1, desk.services().find(NoticeCenter.class).orElseThrow().history().entries().stream()
                    .filter(entry -> entry.notice().title().contains("Demo Bank AG")).count(), "told once, not by the alarms for the bank's orders, too");

            // A purchase above the price waits for the rise, and whoever takes a target for a stop hears it before anybody asks.
            rightClick(desk, bank, xetra, new BigDecimal("21.00"), "practice-buy");
            await("the price to wait for", () -> onFx(() -> control("order-stop", TextField.class).filter(field -> field.getText().equals("21,00")).isPresent()));
            assertEquals(OrderDraft.Type.STOP, type());
            rightClick(desk, bank, xetra, new BigDecimal("21.00"), "practice-sell");
            await("the profit to take", () -> onFx(() -> control("order-limit", TextField.class).filter(field -> field.getText().equals("21,00")).isPresent()));
            assertEquals(OrderDraft.Type.LIMIT, type());
            onFx(() -> {
                choice().setValue(OrderDraft.Type.STOP);
                return null;
            });
            enter("order-stop", "21");
            await("it would sell at once", () -> onFx(() -> control("order-practice-costs", Label.class)
                    .filter(label -> label.getText().endsWith("\nDer Stopp muss unter dem Kurs von 19,98 liegen, sonst wird sofort verkauft.")).isPresent()));

            // A purchase below the price waits, and so does the sale at a target or a stop.
            rightClick(desk, bank, xetra, new BigDecimal("19.00"), "practice-buy");
            await("the limit is filled in", () -> onFx(() -> control("order-limit", TextField.class).filter(field -> field.getText().equals("19,00")).isPresent()));
            onFx(() -> {
                CheckBox exits = control("order-follow-up", CheckBox.class).orElseThrow();
                exits.fire();
                assertEquals(OrderDraft.Type.OCO, control("order-follow-up-type", ComboBox.class).orElseThrow().getValue(),
                        "a purchase is usually sold again at whichever comes first");
                exits.fire();
                return null;
            });
            enter("order-quantity", "50");
            keepTicketOpen(practice, false);
            press("order-send");
            press("order-confirm-send");
            await("the limit order waits", () -> practice.broker().practiceOrders(account).stream().filter(PracticeOrder::working).count() == 1);
            await("the ticket is gone, so a card says it", () -> onFx(() -> control("order-send", ButtonBase.class).isEmpty()
                    && desk.stage().getScene().getRoot().lookupAll(".notice-title").stream()
                    .anyMatch(title -> ((Labeled) title).getText().equals("Übung: Order für Demo Bank AG wartet"))));
            keepTicketOpen(practice, true);
            rightClick(desk, bank, xetra, new BigDecimal("18.50"), "practice-sell");
            await("the stop is filled in", () -> onFx(() -> control("order-stop", TextField.class).filter(field -> field.getText().equals("18,50")).isPresent()));
            String free = PracticeWords.euros(practice.broker().available(account));
            assertTrue(practice.broker().report(account).reserved().signum() > 0);
            await("ticket and footer name the same money: " + free, () -> onFx(() ->
                    control("order-practice-money", Label.class).filter(label -> label.getText().contains(free)).isPresent()
                            && control("status-cash", Label.class).filter(label -> free.startsWith(label.getText().replaceAll("[^0-9.,]", ""))).isPresent()));
            press("order-send");
            press("order-confirm-send");
            await("the stop order waits", () -> practice.broker().practiceOrders(account).stream().filter(PracticeOrder::working).count() == 2);
            for (String tool : List.of(PerspectiveTemplates.PORTFOLIO, PanelKind.ORDERS.id())) {
                desk.application().workspaces().execute(new WorkspaceCommand.ShowTool(tool, true));
            }
            await("the order list shows them", () -> onFx(() -> control("own-orders-table", TableView.class)
                    .filter(table -> table.getItems().size() == 3).isPresent()));
            Thread.sleep(600);
            desk.shot("practice-3-waiting.png");

            // The price falls to the limit, then through the stop.
            desk.quote(xetra, "18.96", "18.98");
            await("the limit order is executed", () -> held(practice, account).compareTo(new BigDecimal("150")) == 0);
            desk.quote(xetra, "18.40", "18.42");
            await("the stop sells what it protects", () -> held(practice, account).compareTo(new BigDecimal("50")) == 0);
            var report = practice.broker().report(account);
            assertTrue(report.realisedResult().signum() < 0, "sold at a loss, fees included: " + report.realisedResult());
            Thread.sleep(600);
            desk.shot("practice-4-after-stop.png");

            // The other half is in profit now.
            desk.quote(xetra, "24.00", "24.02");
            await("the open position wins", () -> practice.broker().positions(account).getFirst().result().signum() > 0);
            assertEquals(bankOrders, desk.application().demoBroker().accountDataPort().orders(new AccountId("DEMO-DEPOT-1")),
                    "the depot beside it knows nothing of all this");
            booked = practice.broker().bookings(account);
            ordered = practice.broker().practiceOrders(account);
            assertFalse(booked.isEmpty());
        }
        try (DemoDesk again = DemoDesk.open(home)) {
            PracticeDesk practice = again.services().find(PracticeDesk.class).orElseThrow();
            await("the practice account is chosen again", () -> onFx(() -> account.equals(
                    again.application().context().accountOverview().selectedProperty().get())));
            assertEquals(booked, practice.broker().bookings(account));
            assertEquals(ordered.stream().map(PracticeOrder::id).toList(), practice.broker().practiceOrders(account).stream().map(PracticeOrder::id).toList());
            assertEquals(ordered.stream().map(PracticeOrder::state).toList(), practice.broker().practiceOrders(account).stream().map(PracticeOrder::state).toList());
            await("the depot window shows the position", () -> onFx(() -> control("portfolio-positions", TableView.class)
                    .filter(table -> table.getItems().size() == 1).isPresent()));
            Thread.sleep(600);
            again.shot("practice-5-after-restart.png");
        }
    }

    private static void keepTicketOpen(PracticeDesk practice, boolean open) throws Exception {
        onFx(() -> {
            practice.settings(practice.settingsProperty().get().keepingTicketOpen(open));
            return null;
        });
    }

    @SuppressWarnings("unchecked")
    private static ComboBox<OrderDraft.Type> choice() {
        return control("order-type", ComboBox.class).orElseThrow();
    }

    private static OrderDraft.Type type() throws Exception {
        return onFx(() -> choice().getValue());
    }

    private static BigDecimal held(PracticeDesk practice, AccountId account) {
        return practice.broker().positions(account).stream().map(PracticePosition::quantity).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static void rightClick(DemoDesk desk, Instrument instrument, Listing listing, BigDecimal price, String entry) throws Exception {
        onFx(() -> {
            MenuItem item = desk.services().find(InstrumentActions.class).orElseThrow()
                    .items(new InstrumentActions.Target(instrument, listing, price, PanelKind.CHART, desk.stage().getScene().getRoot())).stream()
                    .filter(offered -> entry.equals(offered.getId())).findFirst().orElseThrow();
            assertFalse(item.isDisable(), item.getText());
            item.fire();
            return null;
        });
    }

    private static void enter(String field, String text) throws Exception {
        await(field, () -> onFx(() -> control(field, TextField.class).isPresent()));
        onFx(() -> {
            control(field, TextField.class).orElseThrow().setText(text);
            return null;
        });
    }

    private static void shotOfDialog(String name) throws Exception {
        onFx(() -> {
            Window dialog = control("order-confirm-send", ButtonBase.class).orElseThrow().getScene().getWindow();
            UiPreview.write(dialog.getScene().getRoot(), name);
            return null;
        });
    }
}
