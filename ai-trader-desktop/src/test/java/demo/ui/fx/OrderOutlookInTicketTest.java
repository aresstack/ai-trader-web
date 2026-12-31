package demo.ui.fx;

import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.practice.PracticeDesk;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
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
 * The order ticket says what comes of an order after all fees: from which price on it pays, what the target brings and the
 * stop costs, and what a sale has earned. It knows how many pieces lose no more than the user allows. Invented prices.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class OrderOutlookInTicketTest {
    /** The demo's call; from 1,000 euros on it is bought without a fee from the bank itself, everything else here costs 3.90. */
    private static final String CALL = "DEMO-DC1";
    @TempDir Path home;

    @Test void theTicketSaysWhatComesOfAnOrder() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            PracticeDesk practice = desk.services().find(PracticeDesk.class).orElseThrow();
            AccountId account = practice.broker().ownAccounts().getFirst();
            practice.broker().startOver(account, new BigDecimal("5000"));
            Instrument call = desk.instrument(CALL);
            Listing bank = venue(desk, call, "DEMO-LT"), exchange = venue(desk, call, "DEMO-STU");
            desk.quote(bank, "0.82", "0.83");
            desk.quote(exchange, "0.90", "0.91");
            choose(desk, account);
            desk.run(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true));
            show(desk, call, bank);

            enter(OrderDraft.Type.LIMIT, "1300", "0,83");
            await("where it begins to pay", () -> "Im Plus ab 0,84 € (+1,2 %)".equals(text("order-practice-outlook")));
            assertTrue(onFx(() -> risk().isDisable()), "without a stop nobody knows what may be lost");

            onFx(() -> {
                control("order-follow-up", CheckBox.class).orElseThrow().setSelected(true);
                return null;
            });
            type("order-follow-up-limit", "1,00");
            type("order-follow-up-stop", "0,70");
            await("both ends", () -> "Am Ziel etwa +217 €, am Stopp etwa −173 €".equals(text("order-practice-outlook")));
            assertEquals("", offer(), "who has not said what a trade may lose is not warned");
            assertFalse(onFx(() -> risk().isDisable()));

            // From now on one trade may lose 90 euros, and the ticket says so at once.
            desk.services().find(TraderProfiles.class).orElseThrow().change(profile -> profile.withLossPerTrade(Money.eur("90")));
            await("fewer pieces", () -> "Mit 632 Stück höchstens 90 € Verlust".equals(offer()));
            press("order-safer");
            await("taken over", () -> "632".equals(onFx(() -> control("order-quantity", TextField.class).orElseThrow().getText())));
            await("less to lose", () -> "Am Ziel etwa +100 €, am Stopp etwa −90 €".equals(text("order-practice-outlook")));
            assertEquals("", offer());
            type("order-quantity", "1300");
            assertEquals("Höchstens 90 € Verlust", onFx(() -> risk().getText()));
            onFx(() -> {
                risk().fire();
                return null;
            });
            await("the same from the menu", () -> "632".equals(onFx(() -> control("order-quantity", TextField.class).orElseThrow().getText())));

            press("order-send");
            await("the question says it as well", () -> question().contains("Am Ziel etwa +100 €, am Stopp etwa −90 €"));
            press("order-confirm-send");
            await("bought", () -> practice.broker().held(account, CALL).compareTo(new BigDecimal("632")) == 0);

            // 568.80 less the fee, against 524.56 and the fee.
            show(desk, call, exchange);
            sell("632");
            await("what the sale has earned", () -> "Ergebnis etwa +36 €".equals(text("order-practice-outlook")));

            // The bank's own ticket reckons with its price list, and for a sale with the price the depot states: 1,000 for 2.02 each.
            choose(desk, new AccountId("DEMO-DEPOT-1"));
            await("the bank's ticket", () -> text("order-practice").isEmpty());
            sell("1000");
            await("the bank's sale", () -> "Ergebnis etwa −1.124 €".equals(text("order-outlook")));
            assertEquals("", text("order-practice-outlook"));
            // The depot may say something new without any price or balance changing.
            desk.application().demoBroker().supply().account().position(new AccountId("DEMO-DEPOT-1"), CALL, "1000", "0.50");
            await("the new price of the pieces", () -> "Ergebnis etwa +396 €".equals(text("order-outlook")));
            show(desk, call, bank);
            onFx(() -> {
                control("order-buy", ToggleButton.class).orElseThrow().setSelected(true);
                return null;
            });
            enter(OrderDraft.Type.LIMIT, "1300", "0,83");
            await("the bank's purchase", () -> "Im Plus ab 0,84 € (+1,2 %)".equals(text("order-outlook")));
        }
    }

    private static Listing venue(DemoDesk desk, Instrument instrument, String exchange) {
        return desk.context().overview().listings(instrument).stream().filter(listing -> listing.exchangeId().equals(exchange)).findFirst().orElseThrow();
    }

    private static void choose(DemoDesk desk, AccountId account) throws Exception {
        onFx(() -> {
            desk.context().accountOverview().select(account);
            return null;
        });
    }

    private static void show(DemoDesk desk, Instrument instrument, Listing listing) throws Exception {
        desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, instrument, listing));
        await("the ticket is about " + listing.exchangeId(), () -> listing.equals(onFx(() -> control("order-listings", ComboBox.class).map(ComboBox::getValue).orElse(null))));
    }

    private static void sell(String pieces) throws Exception {
        onFx(() -> {
            control("order-sell", ToggleButton.class).orElseThrow().setSelected(true);
            return null;
        });
        enter(OrderDraft.Type.MARKET, pieces, null);
    }

    @SuppressWarnings("unchecked")
    private static void enter(OrderDraft.Type type, String pieces, String limit) throws Exception {
        onFx(() -> {
            ((ComboBox<OrderDraft.Type>) control("order-type", ComboBox.class).orElseThrow()).setValue(type);
            if (limit != null) control("order-limit", TextField.class).orElseThrow().setText(limit);
            control("order-quantity", TextField.class).orElseThrow().setText(pieces);
            return null;
        });
    }

    private static void type(String id, String value) throws Exception {
        onFx(() -> {
            control(id, TextField.class).orElseThrow().setText(value);
            return null;
        });
    }

    /** The entry that reckons by the allowed loss, from the menu as it opens now. */
    private static MenuItem risk() {
        MenuButton menu = control("order-quantity-unit", MenuButton.class).orElseThrow();
        menu.show();
        menu.hide();
        return menu.getItems().stream().filter(item -> "order-quantity-risk".equals(item.getId())).findFirst().orElseThrow();
    }

    /** What the ticket offers instead of the pieces entered; empty for nothing. */
    private static String offer() throws Exception {
        return onFx(() -> control("order-safer", Hyperlink.class).map(ButtonBase::getText).orElse(""));
    }

    private static String text(String id) throws Exception {
        return onFx(() -> control(id, Label.class).map(Label::getText).orElse(""));
    }

    /** The text of the open question; empty while nothing is asked. */
    private static String question() throws Exception {
        return onFx(() -> {
            for (Window window : List.copyOf(Window.getWindows())) {
                Node root = window.getScene() == null ? null : window.getScene().getRoot();
                Node pane = root == null || !window.isShowing() ? null : root.lookup(".dialog-pane");
                if (pane instanceof DialogPane dialog && dialog.getContentText() != null) return dialog.getContentText();
            }
            return "";
        });
    }
}
