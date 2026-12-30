package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.sources.PositionAlarms;
import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.application.practice.PracticeExit;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.notify.NoticeSettings;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.theme.ThemeManager;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** After a purchase the program asks once whether it shall watch stop and target; the answer is one click. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PositionOffersTest {
    private static final String ASKED = "Stopp und Ziel als Alarm?";
    @TempDir static Path home;
    private static DemoDesk program;
    private static Cards cards;
    private static int orders;

    @BeforeAll static void open() throws Exception {
        program = DemoDesk.open(home);
        cards = new Cards(program);
    }

    @AfterAll static void close() throws Exception {
        theme(Theme.METAL);
        program.close();
    }

    private static void theme(Theme theme) throws Exception {
        onFx(() -> {
            ThemeManager.get().preview(theme);
            return null;
        });
    }

    @BeforeEach void beginAnew() throws Exception {
        broker().startOver(account(), new BigDecimal("10000"));
        desk().all().stream().map(Alert::id).forEach(desk()::remove);
        await("no card asks", () -> !cards.any("als Alarm?"));
    }

    private static AlertDesk desk() {
        return program.services().find(AlertDesk.class).orElseThrow();
    }

    private static PracticeBroker broker() {
        return program.services().find(PracticeDesk.class).orElseThrow().broker();
    }

    private static AccountId account() {
        return broker().ownAccounts().getFirst();
    }

    private static Listing venue(Instrument instrument) {
        return program.context().overview().listings(instrument).getFirst();
    }

    private static void trade(Instrument instrument, OrderDraft.Side side, String pieces, PracticeExit exit) {
        broker().place(account(), "offer-" + ++orders, OrderDraft.builder(venue(instrument), side, OrderDraft.Type.MARKET, new BigDecimal(pieces)).build(), exit, "");
    }

    private static List<Alert> alarms(Instrument instrument) {
        return desk().alerts(instrument).stream().filter(alert -> PositionAlarms.of(alert).isPresent()).toList();
    }

    private static BigDecimal mark(Instrument instrument, boolean stop) {
        return alarms(instrument).stream().map(alert -> (PriceCondition) alert.condition()).filter(price -> (price.side() == PriceCondition.Side.BELOW) == stop)
                .map(PriceCondition::price).findFirst().orElseThrow();
    }

    @Test void onOneClickThePositionIsWatchedUntilItIsSold() throws Exception {
        Instrument share = program.instrument("DEMO-T1");
        BigDecimal price = program.price(share);
        trade(share, OrderDraft.Side.BUY, "100", null);
        String asked = cards.saying(ASKED);
        assertTrue(asked.contains(share.name() + " unter ") && asked.contains(" und über "), asked);
        cards.shot("alerts-offer.png");
        cards.press(ASKED, "Setzen");
        await("both are set", () -> alarms(share).size() == 2);
        assertTrue(mark(share, true).compareTo(price) < 0 && mark(share, false).compareTo(price) > 0);
        cards.saying("2 Alarme gesetzt");
        await("the question is answered", () -> !cards.any(ASKED));

        // The price falls through the stop; the card leads straight to the sale.
        await("the price is followed", () -> desk().views().stream().allMatch(view -> view.alert().instrument() == null || view.spot() != null));
        program.price(share, mark(share, true).subtract(new BigDecimal("0.10")).toPlainString());
        String told = cards.saying("Stopp deiner Position im Übungskonto");
        assertTrue(told.contains(share.name() + " unter "), told);
        // What the position has lost is told by the price that has set off the alarm.
        double lost = program.price(share).doubleValue() / price.doubleValue() * 100 - 100;
        String result = cards.saying("Deine Position (Übung): −").replaceAll("(?s).*Übung\\): −([\\d,]+) % seit dem Kauf.*", "$1");
        assertEquals(-lost, Double.parseDouble(result.replace(',', '.')), 0.4, "the fee of the purchase counts too");
        cards.shot("alerts-offer-stop.png");
        cards.press("Stopp deiner Position im Übungskonto", "Verkaufen");
        await("the ticket is filled in", () -> onFx(() -> control("order-quantity", TextField.class).filter(field -> field.getText().equals("100")).isPresent()
                && control("order-sell", ToggleButton.class).filter(ToggleButton::isSelected).isPresent()));
        program.shot("alerts-offer-sell.png");
        assertEquals(0, new BigDecimal("100").compareTo(broker().held(account(), share.id())), "nothing is sold before the user sends it");
        trade(share, OrderDraft.Side.SELL, "100", null);
        await("the target has gone with the position", () -> alarms(share).isEmpty());
    }

    @Test void whoHasThoughtOfBothIsNotAsked() throws Exception {
        Instrument share = program.instrument("DEMO-T1");
        BigDecimal price = program.price(share);
        BigDecimal low = price.multiply(new BigDecimal("0.9")).setScale(2, java.math.RoundingMode.HALF_UP), high = price.multiply(new BigDecimal("1.2")).setScale(2, java.math.RoundingMode.HALF_UP);
        trade(share, OrderDraft.Side.BUY, "50", new PracticeExit(low, high));
        cards.saying("Übung: " + share.name() + " gekauft");
        Thread.sleep(1200);
        assertFalse(cards.any("als Alarm?"), cards.all().toString());

        broker().startOver(account(), new BigDecimal("10000"));
        trade(share, OrderDraft.Side.BUY, "50", new PracticeExit(low, null));
        cards.saying("Ziel als Alarm?");

        broker().startOver(account(), new BigDecimal("10000"));
        NoticeSettings.get().change(choice -> choice.withExits(false));
        try {
            Instrument other = program.instrument("DEMO-A");
            trade(other, OrderDraft.Side.BUY, "10", null);
            cards.saying("Übung: " + other.name() + " gekauft");
            Thread.sleep(1200);
            assertFalse(cards.any(ASKED), "the user has switched it off");
        } finally {
            NoticeSettings.get().change(choice -> choice.withExits(true));
        }
    }

    @Test void aWarrantIsWatchedAtItsShare() throws Exception {
        Instrument warrant = program.instrument("DEMO-DC1"), share = program.instrument("DEMO-A");
        theme(Theme.DARK);
        trade(warrant, OrderDraft.Side.BUY, "100", null);
        String asked = cards.saying(ASKED);
        assertTrue(asked.contains(share.name() + " unter "), asked);
        // The question leaves by itself after a while, so there is time for one picture of it.
        cards.shot("alerts-offer-dark.png");
        cards.press(ASKED, "Setzen");
        await("the share is watched", () -> alarms(share).size() == 2);
        assertTrue(alarms(share).stream().allMatch(alert -> alert.note().contains("für " + warrant.name() + " im Übungskonto") && alert.until() != null),
                () -> alarms(share).toString());
        broker().startOver(account(), new BigDecimal("10000"));
        await("an account begun anew holds nothing", () -> alarms(share).isEmpty());
        theme(Theme.METAL);
    }

    @Test void aPurchaseAtTheBankIsAskedAboutToo() throws Exception {
        Instrument share = program.instrument("DEMO-US");
        String price = program.price(share).toPlainString();
        var depots = program.context().accountOverview();
        await("the depots are known", () -> onFx(() -> depots.bankAccountProperty().get() != null));
        AccountId bank = onFx(() -> depots.bankAccountProperty().get());
        program.account().workingOrder(bank, "OFFER-BUY", share.id(), OrderDraft.Side.BUY, "10", price);
        await("the order is known", () -> program.context().orders().feed().state().orders().stream().anyMatch(order -> order.id().equals("OFFER-BUY")));
        program.account().fill(bank, "OFFER-BUY", "10", price);
        assertTrue(cards.saying(ASKED).contains(share.name() + " unter "));
        cards.press(ASKED, "Setzen");
        await("both are set", () -> alarms(share).size() == 2);
        assertFalse(alarms(share).getFirst().note().contains("Übungskonto"), alarms(share).toString());
        assertFalse(alarms(share).toString().contains(bank.value()), "the number of the depot is written nowhere");

        BigDecimal held = program.account().held(bank, share.id());
        program.account().workingOrder(bank, "OFFER-SELL", share.id(), OrderDraft.Side.SELL, held.toPlainString(), price);
        await("the order is known", () -> program.context().orders().feed().state().orders().stream().anyMatch(order -> order.id().equals("OFFER-SELL")));
        assertEquals(2, alarms(share).size());
        program.account().fill(bank, "OFFER-SELL", held.toPlainString(), price);
        await("sold, so nothing is left to watch", () -> alarms(share).isEmpty());
    }
}
