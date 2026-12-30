package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.analysis.pattern.PatternRegistry;
import com.aresstack.aitrader.analysis.pattern.PatternSeries;
import com.aresstack.aitrader.analysis.pattern.PatternSettings;
import com.aresstack.aitrader.analysis.pattern.PatternStrictness;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import demo.ui.fx.UiPreview;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.CheckBox;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Recognised patterns in the chart: marks at candles, formations through their points, both themes, and the selection popup. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PatternRenderTest {
    /** A head and shoulders, a fall, a double bottom and a rally that pauses in a flag; with a little noise. */
    static List<Candle> candles() {
        double[] legs = {6, 90, 16, 106, 6, 101, 10, 114, 10, 101.5, 6, 106.5, 18, 86, 8, 92, 8, 85.6, 6, 91, 8, 107, 5, 104, 5, 105.5, 5, 102.5, 12, 116};
        Random random = new Random(7);
        List<Candle> candles = new ArrayList<>();
        ZonedDateTime start = ZonedDateTime.of(2026, 12, 14, 9, 0, 0, 0, ZoneId.systemDefault());
        double price = 95;
        for (int k = 0; k + 1 < legs.length; k += 2) {
            int bars = (int) legs[k];
            double from = price;
            for (int b = 1; b <= bars; b++) {
                double close = from + (legs[k + 1] - from) * b / bars;
                double high = Math.max(price, close) + 0.1 + random.nextDouble() * 0.15;
                double low = Math.min(price, close) - 0.1 - random.nextDouble() * 0.15;
                candles.add(new Candle(start.plusMinutes(5L * candles.size()).toInstant(), decimal(price), decimal(high),
                        decimal(low), decimal(close), decimal(1_000 + random.nextInt(20_000))));
                price = decimal(close).doubleValue();
            }
        }
        return candles;
    }

    private static BigDecimal decimal(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }

    @Test void marksPatternsInBothThemesAndNamesThemUnderTheMouse() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
        List<Candle> candles = candles();
        List<PatternMatch> matches = PatternRegistry.standard().detect(PatternSeries.of(candles), EnumSet.allOf(PatternKind.class));
        Set<PatternKind> kinds = EnumSet.noneOf(PatternKind.class);
        matches.forEach(match -> kinds.add(match.kind()));
        assertTrue(kinds.containsAll(List.of(PatternKind.HEAD_AND_SHOULDERS, PatternKind.DOUBLE_BOTTOM, PatternKind.BULLISH_FLAG)), kinds.toString());
        assertTrue(matches.stream().anyMatch(match -> match.kind().category() == PatternCategory.CANDLE), "no candlestick pattern in the example");
        for (boolean dark : new boolean[] {false, true}) {
            WritableImage plain = onFx(() -> render(candles, List.of(), dark, null));
            // The pictures show what a new chart shows: every pattern.
            List<PatternMatch> shown = matches;
            WritableImage image = onFx(() -> render(candles, shown, dark, dark ? "patterns-dark.png" : "patterns-metal.png"));
            assertTrue(coloured(image) > coloured(plain) + 300, "patterns add colour: " + coloured(plain) + " -> " + coloured(image));
        }
        onFx(() -> {
            CandleChart chart = new CandleChart();
            chart.setCandles(candles);
            chart.setPatterns(matches);
            PatternMatch head = matches.stream().filter(match -> match.kind() == PatternKind.HEAD_AND_SHOULDERS).findFirst().orElseThrow();
            assertTrue(chart.patternsAt(head.points().get(2).index()).stream().anyMatch(line -> line.matches("Kopf-Schulter · bestätigt · \\d+ % Übereinstimmung")),
                    chart.patternsAt(head.points().get(2).index()).toString());
            PatternMatch mark = matches.stream().filter(match -> match.kind().category() == PatternCategory.CANDLE).findFirst().orElseThrow();
            assertTrue(chart.patternsAt(mark.endIndex()).contains(mark.kind().label()));
            // Only what the filter lets through is drawn and named; candlestick marks stay.
            PatternMatch open = new PatternMatch(PatternKind.DOUBLE_TOP, head.direction(), head.startIndex(), head.endIndex(), head.knownIndex(),
                    PatternMatch.Status.FORMING, -1, head.points().subList(0, 3), head.lines().subList(0, 2), "");
            List<PatternMatch> both = new ArrayList<>(matches);
            both.add(open);
            chart.setPatterns(both);
            int at = head.points().get(2).index();
            assertTrue(chart.patternsAt(at).stream().anyMatch(line -> line.startsWith("Doppeltop · offen")));
            chart.setPatternFilter(PatternLayer.Filter.CONFIRMED);
            assertTrue(chart.patternsAt(at).stream().noneMatch(line -> line.contains("offen")), chart.patternsAt(at).toString());
            assertTrue(chart.patternsAt(at).stream().anyMatch(line -> line.startsWith("Kopf-Schulter · bestätigt")));
            assertTrue(chart.patternsAt(mark.endIndex()).contains(mark.kind().label()));
            chart.setPatternFilter(PatternLayer.Filter.OPEN);
            assertTrue(chart.patternsAt(at).stream().noneMatch(line -> line.contains("bestätigt")), chart.patternsAt(at).toString());
            assertTrue(chart.patternsAt(at).stream().anyMatch(line -> line.startsWith("Doppeltop · offen")));
            chart.setPatternFilter(PatternLayer.Filter.ALL);
            chart.setPatterns(matches);
            // Every formation has a symbol of its own inside the unit box.
            for (PatternKind kind : PatternKind.of(PatternCategory.CHART)) {
                double[][] glyph = PatternLayer.glyph(new PatternMatch(kind, kind.direction(), 0, 1, 1, PatternMatch.Status.FORMING, -1, List.of(), List.of(), ""));
                assertTrue(glyph.length > 0, kind + " has no symbol");
                for (double[] stroke : glyph) {
                    for (double value : stroke) assertTrue(value >= 0 && value <= 1, kind.toString());
                }
            }
            assertTrue(chart.patternsAt(0).isEmpty());
            // Candles that continue the series keep the patterns; another series starts without them.
            List<Candle> longer = new ArrayList<>(candles);
            Candle last = candles.getLast();
            longer.add(new Candle(last.time().plusSeconds(300), last.close(), last.close(), last.close(), last.close(), BigDecimal.ONE));
            chart.setCandles(longer);
            assertEquals(matches.size(), chart.patterns().size());
            chart.setCandles(candles.subList(40, candles.size()));
            assertTrue(chart.patterns().isEmpty());
            return null;
        });
    }

    /** A trading day in one-minute candles: a random walk with a slow swing, as dense as the real thing. */
    static List<Candle> day() {
        Random random = new Random(11);
        List<Candle> candles = new ArrayList<>();
        ZonedDateTime start = ZonedDateTime.of(2026, 12, 14, 9, 0, 0, 0, ZoneId.systemDefault());
        double price = 26_400;
        for (int k = 0; k < 510; k++) {
            double drift = 4 * Math.sin(k / 37.0) + 1.5 * Math.sin(k / 9.0);
            double close = price + drift + random.nextGaussian() * 6;
            double high = Math.max(price, close) + random.nextDouble() * 5;
            double low = Math.min(price, close) - random.nextDouble() * 5;
            candles.add(new Candle(start.plusMinutes(k).toInstant(), decimal(price), decimal(high), decimal(low), decimal(close),
                    decimal(1_000 + random.nextInt(20_000))));
            price = decimal(close).doubleValue();
        }
        return candles;
    }

    @Test void aWholeDayInMinutesStaysReadableAndZoomingInBringsTheRoundMarkers() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
        List<Candle> candles = day();
        // As busy as the user can make it.
        List<PatternMatch> matches = PatternRegistry.standard().detect(PatternSeries.of(candles), EnumSet.allOf(PatternKind.class),
                PatternSettings.of(PatternStrictness.LOOSE));
        long marks = matches.stream().filter(match -> match.kind().category() == PatternCategory.CANDLE).count();
        assertTrue(marks > 100, "the day is as busy as a real one: " + marks);
        onFx(() -> {
            CandleChart chart = new CandleChart();
            chart.setPeriod(AggregationPeriod.ONE_MINUTE);
            chart.setDark(true);
            chart.setCandles(candles);
            chart.setPatterns(matches);
            Stage stage = new Stage();
            stage.setScene(new Scene(chart, 1650, 900));
            stage.show();
            chart.layout();
            javafx.scene.Node canvas = chart.getChildrenUnmodifiable().get(0);
            // As dense as it gets on a screen: about a hundred candles with everything recognised.
            // By default no line of a formation is drawn until the mouse points at it.
            assertEquals(0, chart.patternLines());
            UiPreview.write(chart, "patterns-rest-none-dark.png");
            chart.setPatternLines(15);
            chart.layout();
            UiPreview.write(chart, "patterns-rest-faint-dark.png");
            chart.setPatternLines(0);
            chart.layout();
            // At rest nothing is pointed at.
            assertEquals(0, chart.patternLayer().revealedCount());
            double[] symbol = null;
            PatternKind kind = null;
            for (PatternKind candidate : PatternKind.of(PatternCategory.CHART)) {
                symbol = chart.patternLayer().symbolAt(candidate);
                if (symbol != null) {
                    kind = candidate;
                    break;
                }
            }
            assertNotNull(symbol, "a formation with a symbol in the window");
            // The mouse on a symbol: only its formation shows its lines, and the box says what it is.
            move(canvas, symbol[0], symbol[1]);
            chart.layout();
            assertEquals(1, chart.patternLayer().revealedCount());
            assertTrue(chart.patternLayer().describeSymbol(candles.size() - 1).get(0).startsWith(kind.label()));
            atTheMouse(chart, canvas, symbol[0], symbol[1], 14);
            UiPreview.write(chart, "patterns-reveal-symbol-dark.png");
            // A click keeps it, also when the mouse leaves; the next click lets it go.
            click(canvas, symbol[0], symbol[1]);
            assertEquals(1, chart.patternLayer().pinnedCount());
            javafx.event.Event.fireEvent(canvas, mouse(javafx.scene.input.MouseEvent.MOUSE_EXITED, -1, -1, 0));
            assertEquals(1, chart.patternLayer().revealedCount());
            click(canvas, symbol[0], symbol[1]);
            assertEquals(0, chart.patternLayer().pinnedCount());
            javafx.event.Event.fireEvent(canvas, mouse(javafx.scene.input.MouseEvent.MOUSE_EXITED, -1, -1, 0));
            assertEquals(0, chart.patternLayer().revealedCount());
            // A right-click on a symbol asks for the menu of its pattern; beside every symbol nothing is asked.
            List<List<PatternMatch>> asked = new java.util.ArrayList<>();
            chart.setOnPatternMenu((found, x, y) -> asked.add(found));
            rightClick(canvas, symbol[0], symbol[1]);
            assertEquals(1, asked.size());
            assertEquals(List.of(kind), asked.get(0).stream().map(PatternMatch::kind).toList());
            double[] round = chart.patternLayer().roundMarkers().get(0);
            rightClick(canvas, round[0], round[1]);
            assertEquals(2, asked.size(), "a round candlestick marker has a menu as well");
            assertEquals(chart.patternLayer().describeMarker(round[0], round[1]).size(), asked.get(1).size());
            // The mouse on a round candlestick marker: the box names only what that marker stands for, also
            // where markers lie close together; a step beside it the whole list is back.
            List<double[]> markers = chart.patternLayer().roundMarkers();
            assertTrue(markers.size() > 10, "round markers in the window: " + markers.size());
            double[] crowded = null;
            for (double[] one : markers) {
                List<String> named = chart.patternLayer().describeMarker(one[0], one[1]);
                assertFalse(named.isEmpty(), "every round marker names its pattern");
                assertTrue(named.size() <= 3, named.toString());
                for (double[] other : markers) {
                    if (other != one && Math.hypot(other[0] - one[0], other[1] - one[1]) < 30) crowded = one;
                }
            }
            assertNotNull(crowded, "two markers close together in the example");
            List<String> own = chart.patternLayer().describeMarker(crowded[0], crowded[1]);
            for (double[] other : markers) {
                if (other == crowded || Math.hypot(other[0] - crowded[0], other[1] - crowded[1]) >= 30) continue;
                List<String> neighbour = chart.patternLayer().describeMarker(other[0], other[1]);
                // Each of the two answers for itself, right up to where they meet.
                assertEquals(neighbour, chart.patternLayer().describeMarker(other[0] + (other[0] - crowded[0]) * 0.1, other[1] + (other[1] - crowded[1]) * 0.1));
            }
            assertEquals(own, chart.patternLayer().describeMarker(crowded[0], crowded[1]));
            // On every symbol the box stands right at the mouse, whole inside the picture and beside the symbol,
            // also at the edges; a step away from all symbols the list is back in the top corner.
            for (double[] one : markers) {
                move(canvas, one[0], one[1]);
                chart.layout();
                atTheMouse(chart, canvas, one[0], one[1], 8);
            }
            for (PatternKind candidate : PatternKind.values()) {
                double[] at = chart.patternLayer().symbolAt(candidate);
                if (at == null) continue;
                move(canvas, at[0], at[1]);
                chart.layout();
                atTheMouse(chart, canvas, at[0], at[1], 14);
            }
            move(canvas, crowded[0], crowded[1]);
            chart.layout();
            UiPreview.write(chart, "patterns-marker-tip-dark.png");
            boolean beside = false;
            for (double y = 80; y < canvas.getLayoutBounds().getHeight() - 80 && !beside; y += 7) {
                move(canvas, crowded[0], y);
                chart.layout();
                if (!chart.patternLayer().describeMarker(crowded[0], y).isEmpty()
                        || !chart.patternLayer().describeSymbol(candles.size() - 1).isEmpty()) continue;
                double[] list = chart.patternLayer().tipBox();
                if (list == null) continue;
                beside = true;
                assertTrue(list[1] < 60, "the list of the time stays in the top corner: " + list[1]);
            }
            assertTrue(beside, "a spot beside all symbols with the list of the time");
            javafx.event.Event.fireEvent(canvas, mouse(javafx.scene.input.MouseEvent.MOUSE_EXITED, -1, -1, 0));
            // The mouse anywhere in the span of formations: those show their lines, the box stands in the far corner.
            move(canvas, symbol[0], 600);
            chart.layout();
            assertTrue(chart.patternLayer().revealedCount() >= 1);
            UiPreview.write(chart, "patterns-reveal-time-dark.png");
            javafx.event.Event.fireEvent(canvas, mouse(javafx.scene.input.MouseEvent.MOUSE_EXITED, -1, -1, 0));
            for (int k = 0; k < 8; k++) chart.zoomTime(false, 900);
            chart.layout();
            UiPreview.write(chart, "patterns-day-dark.png");
            for (int k = 0; k < 11; k++) chart.zoomTime(true, 900);
            chart.layout();
            UiPreview.write(chart, "patterns-day-zoomed-dark.png");
            stage.close();
            return null;
        });
    }

    private static javafx.scene.input.MouseEvent mouse(javafx.event.EventType<javafx.scene.input.MouseEvent> type, double x, double y, int clicks) {
        return new javafx.scene.input.MouseEvent(type, x, y, x, y, clicks > 0 ? javafx.scene.input.MouseButton.PRIMARY : javafx.scene.input.MouseButton.NONE,
                clicks, false, false, false, false, false, false, false, false, false, true, null);
    }

    private static void move(javafx.scene.Node canvas, double x, double y) {
        javafx.event.Event.fireEvent(canvas, mouse(javafx.scene.input.MouseEvent.MOUSE_MOVED, x, y, 0));
    }

    private static void rightClick(javafx.scene.Node canvas, double x, double y) {
        javafx.event.Event.fireEvent(canvas, new javafx.scene.input.ContextMenuEvent(
                javafx.scene.input.ContextMenuEvent.CONTEXT_MENU_REQUESTED, x, y, x, y, false, null));
    }

    private static void click(javafx.scene.Node canvas, double x, double y) {
        javafx.event.Event.fireEvent(canvas, mouse(javafx.scene.input.MouseEvent.MOUSE_CLICKED, x, y, 1));
    }

    @Test void thePopupTicksSinglePatternsAndWholeGroups() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
        onFx(() -> {
            CandleChart chart = new CandleChart();
            Stage stage = new Stage();
            Scene scene = new Scene(chart, 700, 560);
            demo.ui.fx.Theme.DARK.apply(scene);
            stage.setScene(scene);
            stage.show();
            PatternPopup popup = new PatternPopup();
            List<Set<PatternKind>> reported = new ArrayList<>();
            popup.setOnChange(reported::add);
            popup.show(chart, EnumSet.copyOf(PatternKind.defaults()));
            javafx.scene.Parent content = (javafx.scene.Parent) popup.getContent().get(0);
            content.applyCss();
            content.layout();
            UiPreview.write(content, "pattern-popup-dark.png");
            // The filter by state is one list, and what the picture means waits behind the info sign.
            List<PatternLayer.Filter> filters = new ArrayList<>();
            popup.setOnFilter(filters::add);
            assertEquals(PatternLayer.Filter.ALL, popup.filter());
            assertNotNull(content.lookup("#pattern-filter"));
            assertNotNull(content.lookup("#pattern-info"));
            popup.chooseFilter(PatternLayer.Filter.CONFIRMED);
            assertEquals(List.of(PatternLayer.Filter.CONFIRMED), filters);
            popup.chooseFilter(PatternLayer.Filter.ALL);
            // The slider for the lines at rest reports its value in percent.
            List<Integer> shownLines = new ArrayList<>();
            popup.setOnLines(shownLines::add);
            assertNotNull(content.lookup("#pattern-lines"));
            popup.showLines(0);
            assertTrue(shownLines.isEmpty(), "showing the chart's value is no choice");
            popup.chooseLines(40);
            assertEquals(List.of(40), shownLines);
            CheckBox candlesGroup = (CheckBox) content.lookup("#pattern-group-candle");
            assertTrue(candlesGroup.isSelected() && !candlesGroup.isIndeterminate(), "the default is the whole catalogue");
            assertTrue(((CheckBox) content.lookup("#pattern-group-chart")).isSelected());
            // One box.
            ((CheckBox) content.lookup("#pattern-doji")).fire();
            assertFalse(reported.getLast().contains(PatternKind.DOJI));
            assertTrue(((CheckBox) content.lookup("#pattern-group-candle")).isIndeterminate());
            // The whole group off, then on.
            popup.selectAll(PatternCategory.CANDLE, false);
            assertTrue(reported.getLast().stream().noneMatch(kind -> kind.category() == PatternCategory.CANDLE));
            assertEquals(18, reported.getLast().size());
            popup.selectAll(PatternCategory.CANDLE, true);
            assertEquals(62, reported.getLast().size());
            assertTrue(((CheckBox) content.lookup("#pattern-group-candle")).isSelected());
            popup.hide();
            stage.close();
            return null;
        });
    }

    private static WritableImage render(List<Candle> candles, List<PatternMatch> matches, boolean dark, String file) {
        CandleChart chart = new CandleChart();
        chart.setPeriod(AggregationPeriod.FIVE_MINUTES);
        chart.setDark(dark);
        chart.setCandles(candles);
        chart.setPatterns(matches);
        Stage stage = new Stage();
        stage.setScene(new Scene(chart, 1100, 620));
        stage.show();
        chart.layout();
        if (file != null) UiPreview.write(chart, file);
        if (file != null && dark) {
            // The mouse over the candles of the bottom: the box names what is there, its lines stand out.
            javafx.scene.Node canvas = chart.getChildrenUnmodifiable().get(0);
            javafx.event.Event.fireEvent(canvas, new javafx.scene.input.MouseEvent(javafx.scene.input.MouseEvent.MOUSE_MOVED, 470, 330, 470, 330,
                    javafx.scene.input.MouseButton.NONE, 0, false, false, false, false, false, false, false, false, false, false, null));
            chart.layout();
            UiPreview.write(chart, "patterns-hover-dark.png");
            // And the same series as a line: the candlestick marks sit at the close.
            chart.setStyle(com.aresstack.aitrader.domain.ChartStyle.LINE);
            UiPreview.write(chart, "patterns-line-dark.png");
            chart.setStyle(com.aresstack.aitrader.domain.ChartStyle.CANDLESTICK);
            javafx.event.Event.fireEvent(canvas, new javafx.scene.input.MouseEvent(javafx.scene.input.MouseEvent.MOUSE_EXITED, -1, -1, -1, -1,
                    javafx.scene.input.MouseButton.NONE, 0, false, false, false, false, false, false, false, false, false, false, null));
        }
        WritableImage image = chart.snapshot(null, null);
        stage.close();
        return image;
    }

    private static int coloured(WritableImage image) {
        PixelReader reader = image.getPixelReader();
        int count = 0;
        for (int y = 0; y < (int) image.getHeight(); y++) {
            for (int x = 10; x < (int) image.getWidth() - 80; x++) {
                Color colour = reader.getColor(x, y);
                if (colour.getSaturation() > 0.3 && colour.getBrightness() > 0.3) count++;
            }
        }
        return count;
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(20, TimeUnit.SECONDS);
    }

    /** The box of the symbol under the mouse: near the mouse, whole inside the picture, not on the symbol. */
    private static void atTheMouse(CandleChart chart, javafx.scene.Node canvas, double x, double y, double reach) {
        double[] box = chart.patternLayer().tipBox();
        assertNotNull(box, "a box at " + x + "/" + y);
        assertTrue(box[0] >= 0 && box[1] >= 0 && box[0] + box[2] <= canvas.getLayoutBounds().getWidth() && box[1] + box[3] <= canvas.getLayoutBounds().getHeight(),
                "inside the picture: " + java.util.Arrays.toString(box));
        double dx = Math.max(0, Math.max(box[0] - x, x - box[0] - box[2]));
        double dy = Math.max(0, Math.max(box[1] - y, y - box[1] - box[3]));
        assertTrue(Math.hypot(dx, dy) <= 40, "at the mouse: " + java.util.Arrays.toString(box) + " mouse " + x + "/" + y);
        boolean apart = box[0] >= x + reach / 2 || box[0] + box[2] <= x - reach / 2 || box[1] >= y + reach / 2 || box[1] + box[3] <= y - reach / 2;
        assertTrue(apart, "beside the symbol: " + java.util.Arrays.toString(box) + " mouse " + x + "/" + y);
    }
}
