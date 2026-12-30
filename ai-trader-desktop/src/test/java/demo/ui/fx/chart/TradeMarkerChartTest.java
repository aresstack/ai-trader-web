package demo.ui.fx.chart;

import com.aresstack.aitrader.application.chart.ChartTradeMarkers;
import com.aresstack.aitrader.application.chart.TradeActivity;
import com.aresstack.aitrader.application.chart.TradeLayers;
import com.aresstack.aitrader.application.chart.TradeMarker;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.ExecutionBookingStatus;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderDraft.Side;
import com.aresstack.aitrader.domain.OrderDraft.Type;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Scene;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Own orders, entry and several executions over synthetic candles, in both themes and under zoom and pan. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class TradeMarkerChartTest {
    private static final Instant START = Instant.parse("2026-12-14T08:00:00Z");
    private static final Listing LISTING = new Listing(new ListingId("SYN.XETR"), "SYN", "XETR", "Xetra", "EUR", BigDecimal.ONE);

    @Test void drawsMarkersInBothThemesAndKeepsThemOnTheirCandles() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        List<Candle> candles = candles();
        double low = candles.stream().mapToDouble(candle -> candle.low().doubleValue()).min().orElseThrow();
        double high = candles.stream().mapToDouble(candle -> candle.high().doubleValue()).max().orElseThrow();
        List<TradeMarker> markers = new ChartTradeMarkers().markers(LISTING, activity(low, high), TradeLayers.ALL,
                candles, AggregationPeriod.FIVE_MINUTES);
        assertEquals(7, markers.size(), markers.toString());
        TradeMarker farAway = new ChartTradeMarkers().markers(LISTING, new TradeActivity(List.of(
                order("4", Type.LIMIT, Side.SELL, decimal(high * 1.5).toPlainString(), null)), null, null),
                TradeLayers.ALL, candles, AggregationPeriod.FIVE_MINUTES).get(0);
        File directory = new File("build/chart-preview");
        assertTrue(directory.isDirectory() || directory.mkdirs());
        try {
            for (boolean dark : new boolean[] {false, true}) {
                onFx(() -> {
                    CandleChart chart = new CandleChart();
                    chart.setDark(dark);
                    chart.setPeriod(AggregationPeriod.FIVE_MINUTES);
                    chart.setCandles(candles);
                    List<TradeMarker> shown = new ArrayList<>(markers);
                    shown.add(farAway);
                    chart.setTradeMarkers(shown);
                    Stage stage = new Stage();
                    stage.setScene(new Scene(chart, 900, 520));
                    stage.show();
                    chart.layout();
                    try {
                        WritableImage image = chart.snapshot(null, null);
                        write(image, new File(directory, "trades-" + (dark ? "dark" : "light") + ".png"));
                        for (TradeMarker marker : markers) {
                            double[] point = chart.tradeMarkerPoint(marker);
                            assertNotNull(point, marker + " not visible");
                            if (!marker.kind().isLine()) {
                                Color pixel = image.getPixelReader().getColor((int) point[0], (int) point[1]);
                                Color expected = marker.side() == Side.BUY ? Color.web(dark ? "#35b88a" : "#1f9d61")
                                        : Color.web(dark ? "#e06464" : "#d7433d");
                                assertTrue(close(pixel, expected), marker + " drawn as " + pixel);
                            }
                        }
                        // In the picture of a problem report the words and numbers of the user's own lines are covered.
                        for (TradeMarker marker : markers) {
                            if (!marker.kind().isLine()) continue;
                            double y = chart.tradeMarkerPoint(marker)[1];
                            assertTrue(chart.ownTags().stream().anyMatch(tag -> tag.contains(chart.getWidth() - 40, y)), marker + " on the axis");
                            assertTrue(chart.ownTags().stream().anyMatch(tag -> tag.getMaxX() < chart.getWidth() - 60 && Math.abs(tag.getCenterY() - y) < 40), marker + " beside its line");
                        }
                        assertNull(chart.tradeMarkerPoint(farAway), "outside the price scale only an edge hint remains");
                        double[] edge = chart.edgeTagPoint(farAway);
                        assertNotNull(edge, "edge hint drawn");
                        Event.fireEvent(chart.getChildrenUnmodifiable().get(0), move(edge[0], edge[1]));
                        assertSame(farAway, chart.hoveredTradeMarker(), "the edge hint shows the line's details");
                        assertMarkersOnCandles(chart, markers);
                        // Buy and sell at one price in one candle: two circles, each hovering to its own side.
                        List<TradeMarker> pair = markers.stream().filter(marker -> marker.candleIndex() == 70).toList();
                        assertEquals(2, pair.size());
                        for (TradeMarker marker : pair) {
                            double[] at = chart.tradeMarkerPoint(marker);
                            Event.fireEvent(chart.getChildrenUnmodifiable().get(0), move(at[0], at[1]));
                            assertSame(marker, chart.hoveredTradeMarker());
                        }
                        assertNotEquals(chart.tradeMarkerPoint(pair.get(0))[0], chart.tradeMarkerPoint(pair.get(1))[0]);
                        for (KeyCode key : new KeyCode[] {KeyCode.PLUS, KeyCode.PLUS, KeyCode.LEFT, KeyCode.MINUS,
                                KeyCode.RIGHT, KeyCode.HOME}) {
                            chart.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", key, false, false, false, false));
                            assertMarkersOnCandles(chart, markers);
                        }
                        TradeMarker fill = markers.stream().filter(marker -> !marker.kind().isLine()).findFirst().orElseThrow();
                        double[] point = chart.tradeMarkerPoint(fill);
                        Event.fireEvent(chart.getChildrenUnmodifiable().get(0), move(point[0], point[1]));
                        assertSame(fill, chart.hoveredTradeMarker());
                        WritableImage hovered = chart.snapshot(null, null);
                        assertTrue(chart.ownTags().stream().anyMatch(box -> box.getHeight() > 40), "the box with the details");
                        write(hovered, new File(directory, "trades-" + (dark ? "dark" : "light") + "-details.png"));
                        Event.fireEvent(chart.getChildrenUnmodifiable().get(0), move(5, 5));
                        assertNull(chart.hoveredTradeMarker());
                        chart.setTradeMarkers(List.of());
                        assertTrue(chart.tradeMarkers().isEmpty());
                        assertEquals(List.of(), chart.ownTags());
                    } finally {
                        stage.close();
                    }
                    return null;
                });
            }
        } finally {
            Platform.exit();
        }
    }

    private static void assertMarkersOnCandles(CandleChart chart, List<TradeMarker> markers) {
        for (TradeMarker marker : markers) {
            double[] point = chart.tradeMarkerPoint(marker);
            if (point == null) continue;
            assertEquals(marker.price().doubleValue(), chart.priceAt(point[1]), 1e-6, marker.toString());
            if (!marker.kind().isLine()) assertEquals(marker.candleIndex(), chart.candleIndexAt(point[0]), marker.toString());
        }
    }

    private static MouseEvent move(double x, double y) {
        return new MouseEvent(MouseEvent.MOUSE_MOVED, x, y, x, y, MouseButton.NONE, 0, false, false, false, false,
                false, false, false, false, false, false, null);
    }

    /** Prices placed inside the candles' range so that every marker is visible at first. */
    private static TradeActivity activity(double low, double high) {
        String limit = at(low, high, 0.3);
        String stop = at(low, high, 0.1);
        return new TradeActivity(
                List.of(order("1", Type.LIMIT, Side.BUY, limit, null), order("2", Type.LIMIT, Side.BUY, limit, null),
                        order("3", Type.STOP, Side.SELL, null, stop)),
                List.of(fill(Side.BUY, at(low, high, 0.45), "10", 20), fill(Side.BUY, at(low, high, 0.45), "5", 20),
                        fill(Side.SELL, at(low, high, 0.8), "8", 55), fill(Side.BUY, at(low, high, 0.6), "3", 70),
                        fill(Side.SELL, at(low, high, 0.6), "2", 70)),
                List.of(new TradeActivity.Position("SYN", new BigDecimal("18"), new BigDecimal(at(low, high, 0.5)), "EUR")));
    }

    private static String at(double low, double high, double share) {
        return decimal(low + (high - low) * share).toPlainString();
    }

    private static TradeActivity.Order order(String id, Type type, Side side, String limit, String stop) {
        return new TradeActivity.Order(id, "SYN", "XETR", "EUR", side, type, BigDecimal.TEN,
                limit == null ? null : new BigDecimal(limit), stop == null ? null : new BigDecimal(stop),
                OrderLifecycleStatus.ACTIVE);
    }

    private static TradeActivity.Execution fill(Side side, String price, String quantity, int candle) {
        return new TradeActivity.Execution("F" + candle, "SYN", "XETR", "EUR", side, new BigDecimal(quantity),
                new BigDecimal(price), START.plusSeconds(candle * 300L + 30), ExecutionBookingStatus.BOOKED);
    }

    private static List<Candle> candles() {
        List<Candle> result = new ArrayList<>();
        double price = 100;
        for (int i = 0; i < 90; i++) {
            double open = price;
            double close = open + Math.sin(i / 6.0) * 0.4;
            result.add(new Candle(START.plusSeconds(i * 300L), decimal(open), decimal(Math.max(open, close) + 0.6),
                    decimal(Math.min(open, close) - 0.6), decimal(close), decimal(1_000 + i * 10)));
            price = close;
        }
        return result;
    }

    private static BigDecimal decimal(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }

    private static boolean close(Color actual, Color expected) {
        return Math.abs(actual.getRed() - expected.getRed()) < 0.08 && Math.abs(actual.getGreen() - expected.getGreen()) < 0.08
                && Math.abs(actual.getBlue() - expected.getBlue()) < 0.08;
    }

    private static void write(WritableImage image, File file) throws Exception {
        int width = (int) image.getWidth();
        int height = (int) image.getHeight();
        BufferedImage buffered = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        PixelReader reader = image.getPixelReader();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) buffered.setRGB(x, y, reader.getArgb(x, y));
        }
        ImageIO.write(buffered, "png", file);
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
