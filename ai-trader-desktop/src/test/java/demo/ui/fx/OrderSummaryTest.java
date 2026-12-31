package demo.ui.fx;

import javafx.application.Platform;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.List;

import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** The question before an order goes out: every value stands behind its name. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class OrderSummaryTest {
    @BeforeAll static void toolkit() {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException running) {
            // Another test of this program run started it.
        }
    }

    @Test void aLineWithANameBecomesARowOfTheTable() throws Exception {
        OrderSummary summary = onFx(() -> new OrderSummary("""
                Verbindliche Order
                Demo Call 100 · Demo-Börse
                Kauf · Menge: 500 · Limit
                Limit: 2,5
                Kurswert ca.: 1.250,00 EUR (ohne Kosten und Steuern)
                Folgeorder (wird erst nach Ausführung aktiv):
                  Verkauf · Menge: 500 · Stop
                  Stopp: 2,1
                Gebühr laut Preisliste: 3,90 €"""));
        assertEquals(List.of("Verbindliche Order", "Demo Call 100 · Demo-Börse", "Kauf · Menge: 500 · Limit",
                "Limit = 2,5 | Kurswert ca. = 1.250,00 EUR (ohne Kosten und Steuern)", "Folgeorder (wird erst nach Ausführung aktiv):",
                "Verkauf · Menge: 500 · Stop", "Stopp = 2,1 | Gebühr laut Preisliste = 3,90 €"), read(summary));
    }

    @Test void aPracticeOrderStaysAsItReads() throws Exception {
        OrderSummary summary = onFx(() -> new OrderSummary("""
                Kauf · 500 Stück · Demo Call 100
                Limit 2,50 € · Demo-Börse · tagesgültig
                1.250,00 € + 3,90 € Gebühr = 1.253,90 €
                Danach verkaufen: Stopp 2,10 € oder Ziel 3,40 €"""));
        assertEquals(List.of("Kauf · 500 Stück · Demo Call 100", "Limit 2,50 € · Demo-Börse · tagesgültig", "1.250,00 € + 3,90 € Gebühr = 1.253,90 €",
                "Danach verkaufen = Stopp 2,10 € oder Ziel 3,40 €"), read(summary));
    }

    private static List<String> read(OrderSummary summary) throws Exception {
        return onFx(() -> summary.getChildren().stream().map(node -> node instanceof GridPane table ? rows(table) : ((Label) node).getText()).toList());
    }

    private static String rows(GridPane table) {
        List<String> texts = table.getChildren().stream().map(cell -> ((Label) cell).getText()).toList();
        StringBuilder rows = new StringBuilder();
        for (int k = 0; k < texts.size(); k += 2) rows.append(k == 0 ? "" : " | ").append(texts.get(k)).append(" = ").append(texts.get(k + 1));
        return rows.toString();
    }
}
