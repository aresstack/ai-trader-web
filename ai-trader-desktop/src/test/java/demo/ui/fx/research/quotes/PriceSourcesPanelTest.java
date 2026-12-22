package demo.ui.fx.research.quotes;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.marketdata.DemoPriceSources;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.trading.marketdata.MarketDataAggregation;
import com.aresstack.aitrader.application.trading.marketdata.MarketDataModule;
import com.aresstack.aitrader.application.trading.marketdata.PriceSourceTable;
import com.aresstack.aitrader.application.trading.marketdata.UnderlyingRequest;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.marketdata.ConsolidatedPrice;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The real panel on the synthetic demo sources: grades, per-use marks and the wording of non-tradable prices. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PriceSourcesPanelTest {
    @Test void showsEverySourceWithGradeAndNeverCallsADerivedPriceTradable() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        TradingEnvironment environment = TradingEnvironment.forTest(TradingMode.DEMO, TradingFixtures.clock());
        TradingData none = TradingData.unavailable(TradingMode.DEMO, "ohne Demo-Handelsplätze");
        MarketDataAggregation aggregation = MarketDataModule.create(environment, none,
                List.of(new DemoPriceSources(none, environment.clock())), Map.of());
        ConsolidatedPrice picture = aggregation.consolidate(UnderlyingRequest.of(TradingFixtures.UNDERLYING_ID, TradingFixtures.UNDERLYING));
        PriceSourcesPanel[] panel = new PriceSourcesPanel[1];
        Stage[] stage = new Stage[1];
        try {
            onFx(() -> {
                panel[0] = new PriceSourcesPanel(TradingDesk.unavailable(), aggregation, Runnable::run);
                stage[0] = new Stage();
                stage[0].setScene(new Scene((javafx.scene.Parent) panel[0].node(), 1380, 360));
                Theme.DARK.apply(stage[0].getScene());
                stage[0].show();
                return null;
            });
            assertTrue(text(panel[0], "#price-sources-selection").startsWith("Instrument wählen"));

            onFx(() -> {
                panel[0].selectionChanged(new Selection(new Instrument("DEMO-A", "Demo Industrie AG", "", "EUR"), null));
                panel[0].show(picture);
                return null;
            });
            @SuppressWarnings("unchecked")
            List<PriceSourceTable.Row> rows = onFx(() -> List.copyOf(((TableView<PriceSourceTable.Row>) panel[0].node()
                    .lookup("#price-sources-table")).getItems()));
            assertEquals(3, rows.size());
            assertEquals("B", rows.get(0).grade());
            assertTrue(rows.stream().allMatch(row -> row.tradable().equals("nein")));
            String head = text(panel[0], "#price-sources-selection");
            assertTrue(head.contains("Orderentscheidung: keine geeignete Quelle"), head);
            assertTrue(head.contains("Kurswarnung: 100,04 EUR"), head);
            assertTrue(text(panel[0], "#price-sources-status").contains("Bestätigung durch einen Handelsplatzkurs steht aus"));
            assertEquals("Kursquellen – Demo Industrie AG", onFx(() -> panel[0].title().getValue()));
            onFx(() -> {
                panel[0].node().applyCss();
                UiPreview.write(panel[0].node(), "kursquellen-dark.png");
                Theme.METAL.apply(stage[0].getScene());
                panel[0].node().applyCss();
                UiPreview.write(panel[0].node(), "kursquellen-metal.png");
                return null;
            });
        } finally {
            onFx(() -> {
                if (panel[0] != null) panel[0].close();
                if (stage[0] != null) stage[0].close();
                return null;
            });
        }
    }

    private static String text(PriceSourcesPanel panel, String id) throws Exception {
        return onFx(() -> ((Label) panel.node().lookup(id)).getText());
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
