package demo.ui.fx.chart;

import com.aresstack.aitrader.adapter.demo.app.DemoBroker;
import com.aresstack.aitrader.adapter.demo.app.DemoIndexes;
import com.aresstack.aitrader.adapter.demo.app.DemoSecurityInfo;
import com.aresstack.aitrader.analysis.indicator.IndicatorLine;
import com.aresstack.aitrader.analysis.indicator.IndicatorResult;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.ChartStyle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.trading.TradingMode;
import demo.ui.fx.HistoricalChartView;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.informer.JsonSecurityInfoStore;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Company figures in the chart window: chosen like an indicator, drawn in the area under the price
 * on the chart's own time axis, fetched by themselves, and greyed out where a security has none.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ChartFundamentalsTest {
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");

    @Test void figuresAreChosenLikeIndicatorsAndFollowTheInstrument(@TempDir Path home) throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
        Clock clock = Clock.fixed(Instant.parse("2026-03-04T15:20:00Z"), ZONE);
        DemoBroker broker = DemoBroker.create(TradingEnvironment.forTest(TradingMode.DEMO, clock));
        broker.connect();
        MarketOverview overview = new MarketOverview(broker.instrumentSearchPort(), broker.listingPort(), broker.historicalDataPort(),
                broker.marketDataPort(), List::of);
        SecurityInformation information = new SecurityInformation(new DemoSecurityInfo(clock, id -> null),
                new JsonSecurityInfoStore(home.resolve("informer")), () -> Duration.ofDays(7));
        Instrument share = overview.findInstruments("Demo Bank").instruments().getFirst();
        IndicatorSpec revenue = IndicatorSpec.of(IndicatorType.FUND_REVENUE);
        IndicatorSpec cashFlow = IndicatorSpec.of(IndicatorType.FUND_CASH_FLOW);
        Stage[] stage = new Stage[1];
        HistoricalChartView view = onFx(() -> {
            ConnectionController connection = new ConnectionController(broker);
            connection.connect();
            HistoricalChartView chart = new HistoricalChartView(overview, connection);
            chart.setFundamentals(information);
            stage[0] = new Stage();
            Scene scene = new Scene(chart, 1100, 640);
            Theme.DARK.apply(scene);
            stage[0].setScene(scene);
            stage[0].show();
            chart.applySettings(new PanelSettings.ChartSettings(ChartRange.FIVE_YEARS, AggregationPeriod.ONE_DAY, ChartStyle.LINE,
                    false, List.of(), List.of()));
            chart.showSelection(share, overview.listings(share).getFirst());
            return chart;
        });
        try {
            await("the share's candles", () -> onFx(() -> view.chart().candles().size() > 200));
            assertTrue(onFx(() -> view.fundamentals().isEmpty()), "nothing is fetched while no figure is asked for");
            assertEquals(0, onFx(() -> view.chart().lowerHeight()), 0.5);

            // Whatever is known about the company, the ordinary indicators can be chosen from the list.
            onFx(() -> {
                ((ButtonBase) view.lookup("#chart-indicators")).fire();
                TextField search = (TextField) popup().lookup(".text-field");
                search.setText("rsi");
                search.fireEvent(new ActionEvent());
                popup().getScene().getWindow().hide();
                return null;
            });
            await("the RSI", () -> onFx(() -> result(view, IndicatorType.RSI).isPresent()));

            // Chosen like an indicator: the figures are fetched by themselves and drawn under the price.
            onFx(() -> {
                view.applySettings(view.settings().withOverlays(List.of(revenue.toOverlay(), cashFlow.toOverlay())));
                return null;
            });
            await("the revenue under the price", () -> onFx(() -> result(view, IndicatorType.FUND_REVENUE).isPresent()));
            onFx(() -> {
                IndicatorResult drawn = result(view, IndicatorType.FUND_REVENUE).orElseThrow();
                IndicatorLine reported = drawn.line("value").orElseThrow();
                IndicatorLine estimate = drawn.line("estimate").orElseThrow();
                int last = view.chart().candles().size() - 1;
                assertTrue(Double.isNaN(reported.at(last)), "the running year is only estimated");
                assertFalse(Double.isNaN(estimate.at(last)));
                int inLastYear = 0;
                while (view.chart().candles().get(inLastYear).time().atZone(ZONE).getYear() < 2025) inLastYear++;
                assertFalse(Double.isNaN(reported.at(inLastYear)), "2025 is reported");
                assertEquals(reported.at(inLastYear), reported.at(inLastYear + 100), 0.0, "one value for the whole fiscal year");
                assertTrue(Double.isNaN(estimate.at(inLastYear)));
                assertTrue(result(view, IndicatorType.FUND_CASH_FLOW).isEmpty(), "a figure the security lacks gets no empty pane");
                view.applyCss();
                view.layout();
                assertTrue(view.chart().lowerHeight() > 40, "the figure has its pane: " + view.chart().lowerHeight());
                Node box = view.lookup("#chart-indicator-fund_revenue");
                assertEquals(1, box.getOpacity(), 0.01);
                assertEquals(0.4, view.lookup("#chart-indicator-fund_cash_flow").getOpacity(), 0.01, "listed, but greyed out");
                UiPreview.write(view, "chart-fundamentals-dark.png");
                // An index has no company figures.
                view.showSelection(DemoIndexes.INSTRUMENT, overview.listings(DemoIndexes.INSTRUMENT).getFirst());
                return null;
            });
            await("the index without figures", () -> onFx(() -> view.lookup("#chart-indicator-fund_revenue") != null
                    && view.lookup("#chart-indicator-fund_revenue").getOpacity() < 0.5
                    && result(view, IndicatorType.FUND_REVENUE).isEmpty()));
            // Back on the share the figure is there again, from the stored snapshot.
            onFx(() -> {
                view.showSelection(share, overview.listings(share).getFirst());
                return null;
            });
            await("the revenue again", () -> onFx(() -> result(view, IndicatorType.FUND_REVENUE).isPresent()
                    && view.lookup("#chart-indicator-fund_revenue").getOpacity() > 0.9));
        } finally {
            onFx(() -> {
                stage[0].close();
                view.close();
                return null;
            });
            broker.close();
        }
    }

    private static Parent popup() {
        return Window.getWindows().stream().filter(window -> window.getScene().getRoot().lookup(".indicator-popup") != null).findFirst().orElseThrow().getScene().getRoot();
    }

    private static Optional<IndicatorResult> result(HistoricalChartView view, IndicatorType type) {
        return view.chart().indicators().stream().filter(result -> result.spec().type() == type).findFirst();
    }

    private static void await(String what, Callable<Boolean> condition) throws Exception {
        long end = System.currentTimeMillis() + 30_000;
        while (System.currentTimeMillis() < end) {
            if (condition.call()) return;
            Thread.sleep(50);
        }
        throw new AssertionError("Timed out waiting for " + what);
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(30, TimeUnit.SECONDS);
    }
}
