package demo.ui.fx.trading;

import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertView;
import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import com.aresstack.aitrader.domain.practice.PracticeOrder;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.notify.NoticeCenter;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.ui.ValueChip;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static demo.ui.fx.DemoDesk.press;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What becomes of a plan, in the whole program: alarms, lines in the charts, a purchase for practice and one for the bank. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PlanDeedsTest {
    private static final AccountId BANK = new AccountId("DEMO-DEPOT-1");

    @TempDir Path home;

    @Test void thePricesAreWatchedAndMoveWithTheLinesInTheChart() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            Instrument share = desk.instrument("DEMO-A");
            Listing venue = DemoMarket.listing(share, share.exchangeIds().getFirst());
            AlertDesk alarms = desk.services().find(AlertDesk.class).orElseThrow();
            PriceLines charts = desk.services().find(PriceLines.class).orElseThrow();
            plan(desk, share);

            // Alarms belong to a kept plan, and that one needs its sentence.
            press("plan-alarms");
            await("it says what is missing", () -> text("plan-status").equals("Es fehlt noch ein Satz, warum die Aktie steigen soll."));
            assertFalse(watching());
            assertEquals(Map.of(), waiting(alarms));
            write("plan-idea", "Erholt sich nach dem Rückgang");
            write("plan-entry", "100");
            press("plan-alarms");
            await("all three are watched", () -> waiting(alarms).size() == 3 && watching());
            TradePlan kept = desk.context().trading().plans().plans().getFirst();
            assertEquals(Map.of("entry", "100", "stop", value(kept, true), "target", value(kept, false)), waiting(alarms));

            // One line for each price, whether an alarm hangs on it or not.
            assertEquals(List.of("Plan: Einstieg mit Alarm", "Plan: Stopp mit Alarm", "Plan: Ziel mit Alarm"), lines(charts, share, venue));

            // Dragged in the chart: the plan, the pieces, the alarm and the window follow.
            PriceLines.Shown stop = charts.lines(share, venue).stream().filter(line -> line.line().label().startsWith("Plan: Stopp")).findFirst().orElseThrow();
            assertTrue(stop.line().movable());
            stop.source().moved(stop.line(), share, venue, new BigDecimal("96.50"));
            await("the window shows the new stop", () -> text("plan-stop").equals("96,50"));
            await("the alarm waits there", () -> "96.5".equals(waiting(alarms).get("stop")));
            TradePlan moved = desk.context().trading().plans().plan(kept.id()).orElseThrow();
            assertEquals(kept.versions().size() + 1, moved.versions().size());
            assertTrue(moved.current().reason().startsWith("Stopp "), moved.current().reason());
            assertEquals(TradingText.quantity(moved.current().levels().orElseThrow().quantity()), text("plan-pieces"));
            assertEquals("−100 €", text("plan-summary-risk"), "the new number of pieces keeps to what may be lost, by the same calculation as the window's");

            // A stop above the entry is nonsense: the plan stays, and a word says why.
            stop.source().moved(stop.line(), share, venue, new BigDecimal("120"));
            await("a word about it", () -> onFx(() -> desk.stage().getScene().getRoot().lookupAll(".label").stream()
                    .anyMatch(label -> "Der Stopp muss unter dem Einstieg liegen.".equals(((Labeled) label).getText()))));
            assertEquals("96,50", text("plan-stop"));

            // The price reaches the stop: the card leads back to the plan.
            Stagehand.get().close(desk.workspace().state().panels().stream().filter(panel -> panel.kind() == PanelKind.TRADE_PLAN).findFirst().orElseThrow().panelId());
            await("the plan is closed", () -> onFx(() -> control("trade-plan", Node.class).isEmpty()));
            desk.quote(venue, "96.30", "96.32");
            var bell = desk.services().find(NoticeCenter.class).orElseThrow().history();
            await("the stop is told", () -> bell.entries().stream().anyMatch(entry -> entry.notice().text().contains("Der Stopp aus deinem Handelsplan ist erreicht")));
            bell.entries().stream().map(entry -> entry.notice()).filter(notice -> notice.text().contains("Der Stopp aus deinem Handelsplan")).findFirst().orElseThrow().open().run();
            await("the plan is open again", () -> onFx(() -> control("trade-plan", Node.class).isPresent()) && text("plan-idea").equals("Erholt sich nach dem Rückgang"));

            // Once more on the button: what still waits is gone.
            settled();
            press("plan-alarms");
            await("nothing is watched", () -> waiting(alarms).isEmpty() && !watching());
        }
    }

    @Test void thePurchaseIsFilledInAndOnlyTheUserSendsIt() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            PracticeDesk practice = desk.services().find(PracticeDesk.class).orElseThrow();
            AccountId account = practice.broker().ownAccounts().getFirst();
            List<PracticeOrder> practised = practice.broker().practiceOrders(account);
            var ordered = List.copyOf(desk.account().orders(BANK));
            plan(desk, desk.instrument("DEMO-A"));
            write("plan-idea", "Erst kaufen, wenn das Hoch genommen ist");

            // The price has to rise to the entry first: a purchase that waits below it.
            write("plan-entry", "103");
            press("plan-practise");
            // The plan may still be working the pieces out when the button is pressed; both windows end with the same number.
            await("the ticket is for the practice account", () -> onFx(() -> control("order-practice", Label.class).isPresent()) && plain(text("plan-pieces")).equals(text("order-quantity")));
            assertTrue(PracticeAccounts.isPractice(selected(desk)));
            assertEquals(OrderDraft.Type.STOP, choice("order-type"));
            assertEquals(OrderDraft.Validity.GOOD_TILL_DATE, choice("order-validity"));
            assertEquals(LocalDate.of(2026, 3, 9), onFx(() -> control("order-valid-until", DatePicker.class).orElseThrow().getValue()), "a week later nobody remembers it");
            assertEquals(OrderDraft.Type.OCO, choice("order-follow-up-type"), "sold again at the target or at the stop, whichever comes first");
            BigDecimal from = number("order-stop"), out = number("order-follow-up-stop"), goal = number("order-follow-up-limit");
            assertTrue(out.compareTo(from) < 0 && from.compareTo(goal) < 0, out + " " + from + " " + goal);
            assertEquals("Demo Industrie AG – Handelsplan", onFx(() -> view().titleProperty().getValue()), "the warrant in focus is the one of this plan, so the plan stays");
            assertEquals("Erst kaufen, wenn das Hoch genommen ist", text("plan-idea"));
            assertEquals(1, desk.context().trading().plans().plans().size(), "what is ordered is kept");
            assertEquals(practised, practice.broker().practiceOrders(account), "nothing was sent");

            // Below the price: a limit at what the warrant is worth there.
            write("plan-entry", "101");
            press("plan-practise");
            await("the ticket has the other numbers", () -> OrderDraft.Type.LIMIT == choice("order-type") && plain(text("plan-pieces")).equals(text("order-quantity")));
            String more = text("plan-pieces");
            assertTrue(number("order-limit").compareTo(from) < 0);

            // The same for the bank's own depot. Its ticket is filled in, too, and nothing more.
            press("plan-order");
            await("the bank's depot is chosen", () -> onFx(() -> control("order-practice", Label.class).isEmpty()) && BANK.equals(selected(desk)));
            await("with the same purchase", () -> plain(more).equals(text("order-quantity")) && OrderDraft.Type.LIMIT == choice("order-type"));
            Thread.sleep(500);
            assertEquals(ordered, desk.account().orders(BANK), "nothing was sent");
            assertEquals(practised, practice.broker().practiceOrders(account));

            // A closed plan buys nothing any more, and the buttons say so.
            onFx(() -> {
                control("plan-state-chip", ValueChip.class).orElseThrow().items().stream()
                        .filter(item -> ("plan-state-" + ThesisState.REFUTED.name().toLowerCase(Locale.ROOT)).equals(item.getId())).findFirst().orElseThrow().fire();
                return null;
            });
            await("greyed out", () -> onFx(() -> control("plan-practise", Node.class).orElseThrow().isDisabled() && control("plan-order", Node.class).orElseThrow().isDisabled()
                    && control("plan-alarms", Node.class).orElseThrow().isDisabled()));
        }
    }

    // ---- the window ----

    private static TradePlanView view() {
        return control("trade-plan", TradePlanView.class).orElseThrow();
    }

    /** The user opens the plan with a right click on the share. */
    private static void plan(DemoDesk desk, Instrument share) throws Exception {
        onFx(() -> {
            MenuItem item = desk.services().find(InstrumentActions.class).orElseThrow()
                    .items(new InstrumentActions.Target(share, null, null, PanelKind.WATCHLIST, desk.stage().getScene().getRoot())).stream()
                    .filter(offered -> "Handelsplan".equals(offered.getText())).findFirst().orElseThrow();
            item.fire();
            return null;
        });
        await("the plan is open", () -> onFx(() -> control("trade-plan", Node.class).isPresent()));
        settled();
    }

    private static void settled() throws Exception {
        await("prices and products are there", () -> onFx(() -> !view().lookup("#plan-busy").isVisible() && !view().lookup("#plan-search-busy").isVisible())
                && !text("plan-pieces").isBlank());
    }

    private static void write(String field, String text) throws Exception {
        onFx(() -> {
            TextField input = control(field, TextField.class).orElseThrow();
            input.requestFocus();
            input.setText(text);
            input.fireEvent(new javafx.event.ActionEvent());
            return null;
        });
        Thread.sleep(200);
        settled();
    }

    private static String text(String id) throws Exception {
        return onFx(() -> control(id, Node.class).map(node -> node instanceof TextField field ? field.getText() : node instanceof Labeled label ? label.getText() : "").orElse(""));
    }

    private static BigDecimal number(String id) throws Exception {
        return TradingText.parse(text(id)).orElseThrow();
    }

    private static Object choice(String id) throws Exception {
        return onFx(() -> control(id, ComboBox.class).map(ComboBox::getValue).orElse(null));
    }

    /** The order window writes pieces without grouping. */
    private static String plain(String pieces) {
        return pieces.replace(".", "");
    }

    private static AccountId selected(DemoDesk desk) throws Exception {
        return onFx(() -> desk.context().accountOverview().selectedProperty().get());
    }

    private static boolean watching() throws Exception {
        return onFx(() -> control("plan-alarms", ToggleButton.class).orElseThrow().isSelected());
    }

    private static List<String> lines(PriceLines charts, Instrument share, Listing venue) {
        return charts.lines(share, venue).stream().map(shown -> shown.line().label()).filter(label -> label.contains("Plan") || label.contains("Alarm")).toList();
    }

    /** What the alarms of plans wait for, by the last word of their key. */
    private static Map<String, String> waiting(AlertDesk alarms) {
        Map<String, String> waiting = new TreeMap<>();
        for (AlertView view : alarms.views()) {
            String key = view.alert().key();
            if (key.startsWith("plan:") && (view.state() == AlertView.State.ARMED || view.state() == AlertView.State.WAITING)) {
                waiting.put(key.substring(key.lastIndexOf(':') + 1), ((PriceCondition) view.alert().condition()).price().stripTrailingZeros().toPlainString());
            }
        }
        return waiting;
    }

    private static String value(TradePlan plan, boolean stop) {
        var levels = plan.current().levels().orElseThrow();
        return (stop ? levels.stop() : levels.target()).stripTrailingZeros().toPlainString();
    }
}
