package demo.ui.fx;

import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import demo.ui.fx.practice.PracticeDesk;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static demo.ui.fx.DemoDesk.press;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Warrants cost no fee from 1,000 euros on. The order ticket says so when a few pieces are missing, for the practice account
 * and for the bank's depot alike, and never offers more than there is.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class CheaperOrderInTicketTest {
    /** The demo's call; it is bought without a fee from the bank itself, and sold without one at the exchange. */
    private static final String CALL = "DEMO-DC1";
    /** Longer than the ticket waits for the next digit. */
    private static final long LOOKED = 900;
    @TempDir Path home;

    @Test void aFewMorePiecesSaveTheFee() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            PracticeDesk practice = desk.services().find(PracticeDesk.class).orElseThrow();
            AccountId account = practice.broker().ownAccounts().getFirst();
            Instrument call = desk.instrument(CALL);
            Listing bank = venue(desk, call, "DEMO-LT"), exchange = venue(desk, call, "DEMO-STU");
            desk.quote(bank, "0.82", "0.83");
            choose(desk, account);
            desk.run(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true));
            desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, call, bank));
            await("the ticket is about the call", () -> bank.equals(onFx(() -> control("order-listings", ComboBox.class).map(ComboBox::getValue).orElse(null))));

            // 989.36 euros cost a fee, 1,012.60 euros do not, and with one cent less they still do not.
            buy("1192", "0,83");
            await("a few more pieces", () -> "Mit 1.220 Stück ohne Gebühr".equals(offer()));
            await("with a fee", () -> "989,36 € + 3,90 € Gebühr = 993,26 €".equals(costs()));
            desk.shot("order-cheaper.png");
            press("order-cheaper");
            await("taken over", () -> "1220".equals(entered("order-quantity")));
            await("nothing more to offer", () -> offer().isEmpty());
            await("without a fee", () -> "1.012,60 € + 0,00 € Gebühr = 1.012,60 €".equals(costs()));

            // A limit above the present price: it is executed at the present one, and that is less than 1,000 euros.
            buy("1195", "0,84");
            await("the fee of what is paid", () -> costs().startsWith("1.003,80 € + 3,90 € Gebühr"));
            await("offered here as well", () -> "Mit 1.220 Stück ohne Gebühr".equals(offer()));

            // Too far away, and more than the money is enough for.
            buy("1000", "0,83");
            Thread.sleep(LOOKED);
            assertEquals("", offer());
            practice.broker().startOver(account, new BigDecimal("1010"));
            buy("1192", "0,83");
            Thread.sleep(LOOKED);
            assertEquals("", offer(), "1,010 euros do not buy 1,220 pieces");

            // A sale: no more than there is, and with a limit exactly as many as it takes.
            practice.broker().startOver(account, new BigDecimal("5000"));
            buy("1210", "0,83");
            press("order-send");
            press("order-confirm-send");
            await("bought", () -> practice.broker().held(account, CALL).compareTo(new BigDecimal("1210")) == 0);
            desk.quote(exchange, "0.83", "0.84");
            desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, call, exchange));
            await("at the exchange", () -> exchange.equals(onFx(() -> control("order-listings", ComboBox.class).map(ComboBox::getValue).orElse(null))));
            onFx(() -> {
                control("order-sell", ToggleButton.class).orElseThrow().setSelected(true);
                return null;
            });
            enter(OrderDraft.Type.LIMIT, "1180", "0,83");
            await("a sale", () -> "Mit 1.210 Stück ohne Gebühr".equals(offer()));
            enter(OrderDraft.Type.MARKET, "1180", null);
            await("the price may still fall, and then 1,210 pieces are too few", () -> offer().isEmpty());

            // The bank's own ticket says the same below its price list. Nothing is sent.
            AccountId real = desk.context().accountOverview().accounts().stream().filter(id -> !practice.broker().ownAccounts().contains(id)).findFirst().orElseThrow();
            choose(desk, real);
            desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, call, bank));
            await("the bank's ticket", () -> onFx(() -> control("order-practice", Label.class).isEmpty()
                    && bank.equals(control("order-listings", ComboBox.class).map(ComboBox::getValue).orElse(null))));
            onFx(() -> {
                control("order-buy", ToggleButton.class).orElseThrow().setSelected(true);
                return null;
            });
            buy("1192", "0,83");
            await("the bank as well", () -> "Mit 1.220 Stück ohne Gebühr".equals(offer()));
            assertTrue(note().contains("Gebühr laut Preisliste: 3,90 €"), note());
            desk.shot("order-cheaper-bank.png");
            press("order-cheaper");
            await("the bank's fee", () -> note().contains("Gebühr laut Preisliste: 0,00 €"));
            buy("1195", "0,84");
            assertTrue(note().contains("Gebühr laut Preisliste: 3,90 €"), note());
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

    private static void buy(String pieces, String limit) throws Exception {
        enter(OrderDraft.Type.LIMIT, pieces, limit);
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

    /** What the ticket offers; empty for nothing. */
    private static String offer() throws Exception {
        return onFx(() -> control("order-cheaper", Hyperlink.class).map(ButtonBase::getText).orElse(""));
    }

    private static String costs() throws Exception {
        return onFx(() -> control("order-practice-costs", Label.class).map(Label::getText).orElse(""));
    }

    private static String note() throws Exception {
        return onFx(() -> control("order-trading-note", Label.class).map(Label::getText).orElse(""));
    }

    private static String entered(String id) throws Exception {
        return onFx(() -> control(id, TextField.class).map(TextField::getText).orElse(""));
    }
}
