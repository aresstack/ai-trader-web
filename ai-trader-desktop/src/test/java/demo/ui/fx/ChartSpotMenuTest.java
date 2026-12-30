package demo.ui.fx;

import com.aresstack.aitrader.adapter.demo.app.DemoBroker;
import com.aresstack.aitrader.analysis.drawing.HorizontalLineTool;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.TradingMode;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.chart.JsonDrawingStore;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.input.MouseButton;
import javafx.scene.robot.Robot;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * With a real mouse: a right click into the chart offers what fits the price there, a line of another
 * part of the program is dragged and goes back to its owner with the new price.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ChartSpotMenuTest {
    /** Keeps one alarm in memory, as a feature with price lines does. */
    private static final class Alarm implements PriceLines.Source {
        private final PriceLines lines;
        private BigDecimal price;
        private String told = "";

        private Alarm(PriceLines lines) {
            this.lines = lines;
        }

        @Override public List<PriceLines.Line> lines(Instrument instrument, Listing listing) {
            return price == null || !instrument.name().contains("Demo Bank") ? List.of()
                    : List.of(new PriceLines.Line("1", PriceLines.Kind.ALARM, price, "Alarm bei " + price.toPlainString().replace('.', ','), true));
        }

        @Override public void moved(PriceLines.Line line, Instrument instrument, Listing listing, BigDecimal to) {
            told = instrument.name() + " " + listing.exchangeId() + " " + line.price() + " -> " + to;
            price = to;
            lines.changed();
        }
    }

    @Test void rightClickOffersThePriceAndLinesGoBackToTheirOwner(@TempDir Path folder) throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        Clock clock = Clock.fixed(Instant.parse("2026-03-04T15:20:00Z"), ZoneId.of("Europe/Berlin"));
        DemoBroker broker = DemoBroker.create(TradingEnvironment.forTest(TradingMode.DEMO, clock));
        broker.connect();
        MarketOverview overview = new MarketOverview(broker.instrumentSearchPort(), broker.listingPort(), broker.historicalDataPort(),
                broker.marketDataPort(), List::of);
        PriceLines lines = new PriceLines();
        Alarm alarm = new Alarm(lines);
        lines.register(alarm);
        List<BigDecimal> offered = new ArrayList<>();
        Instrument share = overview.findInstruments("Demo Bank").instruments().getFirst();
        Instrument other = overview.findInstruments("Demo Industrie").instruments().getFirst();
        HistoricalChartView view = onFx(() -> {
            ConnectionController connection = new ConnectionController(broker);
            connection.connect();
            HistoricalChartView created = new HistoricalChartView(overview, connection, new JsonDrawingStore(folder.resolve("drawings.json")));
            created.setPriceLines(lines, () -> null);
            created.setSpotActions(price -> {
                offered.add(price);
                MenuItem set = new MenuItem("Alarm setzen");
                set.setOnAction(event -> {
                    alarm.price = price;
                    lines.changed();
                });
                return List.of(set, new MenuItem("Berater fragen"));
            });
            Stage stage = new Stage();
            stage.setScene(new Scene(created, 1100, 640));
            stage.setX(40);
            stage.setY(40);
            stage.show();
            return created;
        });
        onFx(() -> { view.showSelection(share, overview.listings(share).getFirst()); return null; });
        CandleChart chart = view.chart();
        await(() -> chart.projection() != null, "the chart");
        Robot robot = onFx(Robot::new);

        rightClick(robot, chart, 400, 200);
        await(() -> menu() != null, "the menu");
        List<MenuItem> items = onFx(() -> menu().getItems());
        assertEquals("Alarm setzen", items.get(0).getText());
        assertEquals("Berater fragen", items.get(1).getText());
        assertEquals("Zeichnen", items.getLast().getText(), "what the chart itself can do comes after what the program offers");
        assertEquals(onFx(() -> chart.projection().price(200)), offered.getLast().doubleValue(), 0.05);

        // The entry takes the price under the mouse; its line is there at once.
        onFx(() -> { items.get(0).fire(); menu().hide(); return null; });
        await(() -> chart.priceLineTag("1") != null, "the line of the alarm");
        Bounds tag = onFx(() -> chart.localToScreen(chart.priceLineTag("1")));
        drag(robot, tag.getCenterX(), tag.getCenterY(), tag.getCenterX() - 60, tag.getCenterY() + 90);
        await(() -> !alarm.told.isEmpty(), "the owner hears of the new price");
        assertTrue(alarm.told.startsWith("Demo Bank"), alarm.told);
        assertTrue(alarm.price.compareTo(offered.getLast()) < 0, "further down is a lower price: " + alarm.told);
        assertEquals(alarm.price, onFx(() -> chart.priceLines().getFirst().line().price()));

        // A drawing keeps its own menu, with the common entries below it and none of them twice.
        onFx(() -> {
            Menu draw = (Menu) view.spotMenu(chart.spot()).getItems().getLast();
            draw.getItems().stream().filter(item -> ("drawing-here-" + HorizontalLineTool.ID).equals(item.getId())).findFirst().orElseThrow().fire();
            return null;
        });
        assertEquals(1, onFx(() -> chart.drawings().drawings().size()).intValue());
        List<HistoricalChartView.DrawingSpot> asked = new ArrayList<>();
        onFx(() -> {
            view.setDrawingActions(spot -> {
                asked.add(spot);
                return List.of(new MenuItem("Alarm bei Berührung …"));
            });
            return null;
        });
        // The line lies on a whole cent, which can be some pixels away from where the mouse was.
        double line = onFx(() -> chart.projection().y(chart.drawings().drawings().getFirst().anchors().getFirst().price()));
        rightClick(robot, chart, 400, line);
        await(() -> menu() != null, "the menu of the drawing");
        List<String> texts = onFx(() -> menu().getItems().stream().map(MenuItem::getText).toList());
        assertTrue(texts.stream().anyMatch(text -> text != null && text.startsWith("Zeichnung löschen")), "" + texts);
        assertEquals(1, texts.stream().filter("Alarm setzen"::equals).count(), "" + texts);
        assertEquals("Alarm bei Berührung …", texts.getFirst(), "what the program offers for this very drawing comes first");
        assertEquals(chart.drawings().drawings().getFirst().id(), asked.getFirst().drawing().id());
        assertEquals(chart.drawings().drawings().getFirst().anchors().getFirst().price(), asked.getFirst().price().doubleValue(), 0.05);
        onFx(() -> { menu().hide(); return null; });

        // Below the price area there is no price to offer.
        rightClick(robot, chart, 400, (int) (onFx(chart::getHeight) - 50));
        await(() -> menu() != null, "the menu over the volume");
        assertNull(offered.getLast());
        onFx(() -> { menu().hide(); return null; });

        // Another instrument has no line; closing the window stops listening.
        onFx(() -> { view.showSelection(other, overview.listings(other).getFirst()); return null; });
        await(() -> chart.priceLines().isEmpty(), "another instrument");
        onFx(() -> { view.close(); return null; });
        Platform.exit();
    }

    private static ContextMenu menu() {
        for (Window window : Window.getWindows()) if (window instanceof ContextMenu menu && menu.isShowing()) return menu;
        return null;
    }

    private static void rightClick(Robot robot, CandleChart chart, double x, double y) throws Exception {
        onFx(() -> { robot.mouseMove(chart.localToScreen(x, y)); return null; });
        Thread.sleep(80);
        onFx(() -> { robot.mousePress(MouseButton.SECONDARY); return null; });
        Thread.sleep(50);
        onFx(() -> { robot.mouseRelease(MouseButton.SECONDARY); return null; });
    }

    private static void drag(Robot robot, double fromX, double fromY, double toX, double toY) throws Exception {
        onFx(() -> { robot.mouseMove(fromX, fromY); return null; });
        Thread.sleep(80);
        onFx(() -> { robot.mousePress(MouseButton.PRIMARY); return null; });
        for (int step = 1; step <= 10; step++) {
            int at = step;
            onFx(() -> { robot.mouseMove(fromX + (toX - fromX) * at / 10, fromY + (toY - fromY) * at / 10); return null; });
            Thread.sleep(25);
        }
        onFx(() -> { robot.mouseRelease(MouseButton.PRIMARY); return null; });
    }

    private static void await(Callable<Boolean> check, String what) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < end) {
            if (onFx(check)) return;
            Thread.sleep(40);
        }
        throw new AssertionError("not reached: " + what);
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
