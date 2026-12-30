package demo.ui.fx.trading;

import com.aresstack.aitrader.adapter.local.cost.JsonFeeTariffSource;
import com.aresstack.aitrader.application.trading.cost.CostModule;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TablePosition;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static demo.ui.fx.trading.FxHarness.onFx;
import static demo.ui.fx.trading.TradePlanFeeCaseTest.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The single rules of the price list: they start as the bank's, are changed in the table and count from then on. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class TariffViewTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-30T12:00:00Z"), ZoneId.of("Europe/Berlin"));

    @TempDir Path home;

    @Test void whatIsNotChangedStaysAsTheBankPublishedIt() throws Exception {
        JsonFeeTariffSource source = new JsonFeeTariffSource(home.resolve("trading"));
        List<FeeRule> list = source.published().rules();
        try (FxHarness fx = FxHarness.create(home, TradingDesk.unavailable(), Map.of())) {
            TariffView view = onFx(() -> new TariffView(source, CLOCK));
            fx.show(view, Theme.METAL, 1230, 520);
            onFx(() -> {
                view.applyCss();
                view.layout();
                UiPreview.write(view, "tariff-metal.png");
                FeeTariff edited = view.edited();
                assertEquals(list.size(), edited.rules().size());
                for (int index = 0; index < list.size(); index++) {
                    FeeRule before = list.get(index), after = edited.rules().get(index);
                    assertEquals(before.venue(), after.venue());
                    assertEquals(before.issuer(), after.issuer());
                    assertEquals(before.productGroup(), after.productGroup());
                    assertEquals(before.side(), after.side());
                    assertEquals(before.operator(), after.operator());
                    assertEquals(before.validFrom(), after.validFrom());
                    same(before.minVolume(), after.minVolume());
                    same(before.feeSchedule().fixed(), after.feeSchedule().fixed());
                    same(before.feeSchedule().percent(), after.feeSchedule().percent());
                    same(before.feeSchedule().minimum(), after.feeSchedule().minimum());
                    same(before.feeSchedule().maximum(), after.feeSchedule().maximum());
                    same(before.thirdPartyCosts(), after.thirdPartyCosts());
                }
                return null;
            });
        }
        assertFalse(Files.exists(source.file()), "looking changes nothing");
    }

    private static void same(BigDecimal before, BigDecimal after) {
        assertEquals(before == null, after == null);
        if (before != null) assertEquals(0, before.compareTo(after), before + " " + after);
    }

    @Test void aChangedRuleCountsFromThenOn() throws Exception {
        JsonFeeTariffSource source = new JsonFeeTariffSource(home.resolve("trading"));
        CostPlanning costs = CostModule.create(TradingEnvironment.forTest(TradingMode.LIVE, CLOCK), source);
        assertEquals("9.90", fee(costs, "LiveTrading", "", "SHARE"));
        try (FxHarness fx = FxHarness.create(home, TradingDesk.unavailable(), Map.of())) {
            TariffView view = onFx(() -> new TariffView(source, CLOCK));
            fx.show(view, Theme.DARK, 1230, 520);
            onFx(() -> {
                TableView<TariffView.Row> table = table(view);
                assertTrue(view.lookup("#tariff-remove").isDisabled(), "nothing is chosen yet");
                int direct = row(table, "", "LiveTrading");
                // A new rule begins as a copy of the chosen one.
                table.getSelectionModel().clearAndSelect(direct);
                ((Button) view.lookup("#tariff-add")).fire();
                TariffView.Row added = table.getItems().getLast();
                assertEquals(table.getItems().get(direct).venue, added.venue);
                assertEquals(table.getItems().size() - 1, table.getSelectionModel().getSelectedIndex());
                added.group = "Aktie, ETFs";
                added.side = "Kauf";
                added.size = "2000";
                added.fixed = "1,00";
                added.percent = "";
                added.minimum = "";
                added.maximum = "viel";
                assertFalse(view.save());
                assertEquals("Zeile " + table.getItems().size() + ", Höchstens: „viel“ ist kein Betrag.", text(view, "#tariff-problem"));
                added.maximum = "";
                added.group = "Aktien, Fonds";
                assertFalse(view.save());
                assertTrue(text(view, "#tariff-problem").contains("Art: „Fonds“ gibt es hier nicht. Möglich sind Aktien, ETFs,"), text(view, "#tariff-problem"));
                added.group = "Aktie, ETFs";
                assertTrue(view.save());
                return null;
            });
        }
        FeeRule stored = source.own().orElseThrow().rules().getLast();
        assertEquals("SHARE|ETF", stored.productGroup());
        assertEquals("Eigene Regeln vom 30.12.2026", source.own().orElseThrow().source());
        assertEquals("1.00", fee(costs, "LiveTrading", "", "SHARE"), "the more exact rule counts, without a restart");
        assertEquals("9.90", fee(costs, "LiveTrading", "andere Bank", "WARRANT"));
        assertEquals("0.00", fee(costs, "LiveTrading", "BNP Paribas", "WARRANT"), "the partners' rule is still there");
    }

    @Test void whatIsTypedStaysWithoutEnterAndEscDropsIt() throws Exception {
        JsonFeeTariffSource source = new JsonFeeTariffSource(home.resolve("trading"));
        try (FxHarness fx = FxHarness.create(home, TradingDesk.unavailable(), Map.of())) {
            TariffView view = onFx(() -> new TariffView(source, CLOCK));
            fx.show(view, Theme.METAL, 1230, 520);
            onFx(() -> {
                TableView<TariffView.Row> table = table(view);
                TextField field = edit(view, table, 1, "Mindestens €");
                field.setText("7,50");
                KeyEvent esc = new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE, false, false, false, false);
                Event.fireEvent(field, esc);
                assertEquals("", table.getItems().get(1).minimum);
                assertEquals(null, table.getEditingCell(), "Esc leaves the field");

                edit(view, table, 1, "Mindestens €").setText("7,50");
                edit(view, table, 1, "Höchstens €").setText("30");
                assertEquals("7,50", table.getItems().get(1).minimum, "kept when the next field is opened");
                assertEquals(new BigDecimal("30"), view.edited().rules().get(1).feeSchedule().maximum(), "and when the rules are stored");
                return null;
            });
        }
    }

    /** Opens a field of the table as a double click does. */
    private static TextField edit(TariffView view, TableView<TariffView.Row> table, int row, String column) {
        TableColumn<TariffView.Row, ?> wanted = table.getColumns().stream().filter(each -> each.getText().equals(column)).findFirst().orElseThrow();
        table.edit(row, wanted);
        view.applyCss();
        view.layout();
        assertEquals(new TablePosition<>(table, row, wanted), table.getEditingCell());
        return (TextField) table.lookupAll(".text-field").stream().filter(Node::isVisible).findFirst().orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private static TableView<TariffView.Row> table(TariffView view) {
        return (TableView<TariffView.Row>) view.lookup("#tariff-rules");
    }

    private static int row(TableView<TariffView.Row> table, String issuer, String venue) {
        for (int index = 0; index < table.getItems().size(); index++) {
            TariffView.Row row = table.getItems().get(index);
            if (row.issuer.equals(issuer) && row.venue.contains(venue)) return index;
        }
        throw new AssertionError(venue);
    }

    /** What buying for 2,000 euro costs. */
    private static String fee(CostPlanning costs, String venue, String issuer, String group) {
        return costs.fee(new FeeRequest("", "", venue, issuer, group, OrderDraft.Side.BUY, OrderDraft.Type.LIMIT, new BigDecimal("100"), Money.eur("2000"),
                CLOCK.instant(), 1)).total().orElseThrow().amount().setScale(2).toPlainString();
    }
}
