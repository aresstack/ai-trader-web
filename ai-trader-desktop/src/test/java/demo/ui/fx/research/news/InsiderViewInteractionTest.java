package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.insider.InsiderTrades;
import com.aresstack.aitrader.application.insider.InsiderTradesPort;
import com.aresstack.aitrader.application.news.NewsSourceState;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.insider.InsiderRecord;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;
import com.aresstack.aitrader.domain.insider.InsiderTransactionType;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The insider window with synthetic reports: T12 as shown to the user, an instrument without a
 * US symbol, a copied table, and an outage of the source (T14). Persons and numbers are invented.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class InsiderViewInteractionTest {
    private volatile boolean down;

    private static InsiderTransaction line(String filing, String person, InsiderTransactionType type, String code, LocalDate day) {
        return new InsiderTransaction(filing, 1, "DEMO", person, "", "Director", type, code, new BigDecimal("100"),
                new BigDecimal("10.00"), null, "USD", new BigDecimal("1100"), day, Instant.now().minusSeconds(3_600),
                "https://reports.example.test/" + filing, false, null, false);
    }

    @Test void showsReportsCountsPersonsAndSurvivesAnOutage() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        LocalDate today = LocalDate.now();
        InsiderTradesPort port = new InsiderTradesPort() {
            @Override public String provider() { return "test"; }
            @Override public String label() { return "Testquelle"; }
            @Override public List<InsiderTransaction> load(String symbol, Set<String> known) {
                if (down) throw new IllegalStateException("Testquelle ausgefallen");
                return List.of(line("F1", "Test Person A", InsiderTransactionType.PURCHASE, "P", today.minusDays(3)),
                        line("F2", "Test Person A", InsiderTransactionType.PURCHASE, "P", today.minusDays(2)),
                        line("F3", "Test Person B", InsiderTransactionType.OPTION_EXERCISE, "M", today.minusDays(2)),
                        line("F4", "Test Person C", InsiderTransactionType.PLANNED_SALE, "Form 144", today.minusDays(1)));
            }
        };
        Instrument demo = new Instrument("DEMO1", "Demo Corp", "TST", "USD");
        Instrument other = new Instrument("OTHER1", "Ohne Symbol AG", "TST", "EUR");
        InsiderTrades trades = new InsiderTrades(port, null,
                instrument -> instrument.id().equals("DEMO1") ? new SymbolMatch("DEMO", true, "Test") : SymbolMatch.none("Kein US-Symbol zugeordnet"),
                Clock.systemUTC(), Duration.ZERO);
        InsiderView[] view = new InsiderView[1];
        Stage[] stage = new Stage[1];
        try {
            onFx(() -> {
                view[0] = new InsiderView(trades, false);
                stage[0] = new Stage();
                stage[0].setScene(new Scene(view[0], 1000, 500));
                stage[0].show();
                view[0].show(demo);
                return null;
            });
            await(() -> view[0].result() != null);
            onFx(() -> {
                assertEquals(4, table(view[0]).getItems().size(), "every report line is listed");
                String summary = ((Label) view[0].lookup("#insider-summary")).getText();
                assertTrue(summary.startsWith("1 Käufer: Test Person A"), summary);
                assertTrue(summary.contains("0 ausgeführte Verkäufe"), summary);
                assertTrue(summary.contains("1 geplante Verkäufe (nicht ausgeführt)"), summary);
                assertTrue(summary.contains("1 Optionsausübungen"), summary);
                assertFalse(summary.toLowerCase().contains("bullish") || summary.toLowerCase().contains("positiv"), "no rating");
                assertTrue(InsiderView.kind(table(view[0]).getItems().stream()
                        .filter(record -> record.current().type() == InsiderTransactionType.PLANNED_SALE).findFirst().orElseThrow())
                        .startsWith("Geplanter Verkauf"));

                // A copied table adds a report the source did not deliver; reports already held are not doubled.
                view[0].paste(null, "Owner\tRelationship\tDate\tTransaction\tCost\t#Shares\tValue ($)\t#Shares Total\tSEC Form 4\n"
                        + "Test Person D\tOfficer\tDec 01\tSale\t10.00\t10\t100\t5\tDec 02 04:00 PM\n");
                assertEquals(5, table(view[0]).getItems().size());
                view[0].paste(null, "keine Tabelle");
                assertTrue(status(view[0]).contains("keine Insider-Tabelle"), status(view[0]));
                return null;
            });

            // T14: the source fails; the last valid list stays and the status names the problem.
            down = true;
            onFx(() -> { view[0].refresh(); return null; });
            await(() -> view[0].result() != null && view[0].result().state().status() == NewsSourceState.Status.STALE);
            onFx(() -> {
                assertEquals(5, table(view[0]).getItems().size());
                assertTrue(status(view[0]).contains("letzter gültiger Stand"), status(view[0]));
                assertTrue(status(view[0]).contains("Testquelle ausgefallen"), status(view[0]));
                view[0].show(other);
                return null;
            });
            await(() -> view[0].result() != null && !view[0].result().symbol().known());
            onFx(() -> {
                assertTrue(table(view[0]).getItems().isEmpty());
                assertTrue(((Label) table(view[0]).getPlaceholder()).getText().contains("kein US-Tickersymbol"));
                view[0].close();
                stage[0].close();
                return null;
            });
        } finally {
            Platform.exit();
        }
    }

    @SuppressWarnings("unchecked")
    private static TableView<InsiderRecord> table(InsiderView view) {
        return (TableView<InsiderRecord>) view.lookup("#insider-table");
    }

    private static String status(InsiderView view) {
        return ((Label) view.lookup("#insider-status")).getText();
    }

    private static void await(Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 8000;
        while (System.currentTimeMillis() < deadline) {
            if (onFx(condition)) return;
            Thread.sleep(50);
        }
        fail("Bedingung nicht erreicht");
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(8, TimeUnit.SECONDS);
    }
}
