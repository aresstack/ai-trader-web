package demo.ui.fx;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.PositionValuation;
import demo.ui.fx.account.AmountText;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.ui.TableColumns;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The depot says how much of a result the dollar made, for a US share in the practice account. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class DepotCurrencyColumnTest {
    private static final String SHARE = "Demo US Corp";
    @TempDir Path home;

    @Test void theDollarHasItsOwnColumnWhileAUsShareIsHeld() throws Exception {
        Theme before = ThemeManager.get().theme();
        try (DemoDesk desk = DemoDesk.open(home)) {
            PracticeDesk practice = desk.services().find(PracticeDesk.class).orElseThrow();
            size(desk, 1920, 1080);
            onFx(() -> {
                practice.choose(practice.broker().ownAccounts().getFirst());
                return null;
            });
            desk.application().workspaces().execute(new WorkspaceCommand.ActivatePerspective("portfolio"));
            await("the depot says what the dollar made of the US share", () -> onFx(() -> control("portfolio-positions", TableView.class).isPresent()
                    && depot().getItems().size() == 4 && row(SHARE) != null && !"–".equals(part(SHARE))));
            onFx(() -> {
                // A euro cost 1.2875 dollars on the day of the purchase, now it costs 1.25: the dollar has gained three percent.
                PositionValuation share = row(SHARE).getItem();
                BigDecimal exchange = share.costBasis().multiply(new BigDecimal("0.03")).setScale(2, RoundingMode.HALF_UP);
                BigDecimal price = share.unrealisedProfit().subtract(exchange);
                assertEquals(signed(exchange), part(SHARE));
                assertTrue(column().isVisible() && TableColumns.on(depot()).isWanted(column()), "there is room for it");
                String said = row(SHARE).getTooltip().getText();
                assertTrue(said.contains("Ergebnis geteilt: Kurs " + signed(price) + " EUR, Währung " + signed(exchange) + " EUR (US-Dollar)."), said);
                assertTrue(said.contains("US-Dollar seit dem Kauf: +3,00 %"), said);
                assertTrue(AmountText.basis(share).endsWith("Geld"), "the account counts with the bid, converted: " + AmountText.basis(share));
                assertTrue(!said.contains("passt zu keinem Kurs"), said);

                assertEquals("–", part("Demo Chemie AG"), "a share in euros has no other currency");
                assertTrue(!row("Demo Chemie AG").getTooltip().getText().contains("Währung"));
                assertTrue(tooltip("practice-open").endsWith("Davon hat der Wechselkurs " + signed(exchange) + " EUR ausgemacht."), tooltip("practice-open"));
                return null;
            });
            desk.shot("depot-currency-metal.png");
            onFx(() -> {
                ThemeManager.get().preview(Theme.DARK);
                return null;
            });
            size(desk, 1366, 768);
            Thread.sleep(700);
            desk.shot("depot-currency-small-dark.png");

            // The bank's depot of the demo holds a call on an American share, which depends on the dollar as well.
            select(desk, TradingFixtures.ACCOUNT);
            await("the call depends on the dollar", () -> onFx(() -> row(SHARE) == null && !depot().getItems().isEmpty()
                    && TableColumns.on(depot()).isWanted(column())));
            // Where nothing does, there is no column for nothing.
            select(desk, TradingFixtures.OTHER_ACCOUNT);
            await("an empty depot needs no such column", () -> onFx(() -> depot().getItems().isEmpty() && !TableColumns.on(depot()).isWanted(column())));
        } finally {
            onFx(() -> {
                ThemeManager.get().preview(before);
                return null;
            });
        }
    }

    private static void select(DemoDesk desk, AccountId account) throws Exception {
        onFx(() -> {
            desk.context().accountOverview().select(account);
            return null;
        });
    }

    private static void size(DemoDesk desk, double width, double height) throws Exception {
        onFx(() -> {
            desk.stage().setWidth(width);
            desk.stage().setHeight(height);
            return null;
        });
    }

    private static String signed(BigDecimal amount) {
        String text = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(amount.abs());
        return (amount.signum() < 0 ? "−" : "+") + text;
    }

    private static String tooltip(String figure) {
        Node box = control(figure, Label.class).orElseThrow().getParent();
        return ((Tooltip) box.getProperties().get("javafx.scene.control.Tooltip")).getText();
    }

    @SuppressWarnings("unchecked")
    private static TableView<PositionValuation> depot() {
        return (TableView<PositionValuation>) control("portfolio-positions", TableView.class).orElseThrow();
    }

    private static TableColumn<PositionValuation, ?> column() {
        return depot().getColumns().stream().filter(column -> column.getText().equals("davon Währung")).findFirst().orElseThrow();
    }

    private static String part(String name) {
        return String.valueOf(column().getCellObservableValue(row(name).getItem()).getValue());
    }

    @SuppressWarnings("unchecked")
    private static TableRow<PositionValuation> row(String name) {
        return depot().lookupAll(".table-row-cell").stream().map(node -> (TableRow<PositionValuation>) node)
                .filter(row -> !row.isEmpty() && row.getItem().displayName().equals(name)).findFirst().orElse(null);
    }
}
