package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.drawing.HorizontalLineTool;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.ChartStyle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.UiPreview;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/** Price lines of other parts of the program: readable beside each other, moved with the mouse, told on the way and for good on release. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ChartPriceLinesTest {
    private static final PriceLines.Source OWNER = new PriceLines.Source() {
        @Override public List<PriceLines.Line> lines(Instrument instrument, Listing listing) {
            return List.of();
        }
    };
    private final List<String> moved = new ArrayList<>();

    @Test void linesAreShownMovedAndPutBack() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        try {
            onFx(() -> {
                tagsStandBesideEachOther();
                theMouseListsWhatLiesBehindAnEdge();
                aTagNamesThePriceTheAxisHasNoRoomFor();
                tagsKeepToTheRightHalf();
                whatLiesBehindAnEdgeIsCountedInAFullRow();
                symbolsLieBehindTheTags();
                narrowChartsKeepTheTagsInside();
                noValueLooksOutFromBehindATag();
                movedOnReleaseOnly();
                escapePutsItBack();
                everyStepIsToldOnTheWay();
                lineFromOutsideIsPulledIn();
                fixedLinesAndToolsKeepTheirGestures();
                rightClickNamesThePlace();
                return null;
            });
        } finally {
            Platform.exit();
        }
    }

    private void tagsStandBesideEachOther() {
        for (boolean dark : new boolean[] {false, true}) {
            CandleChart chart = chart();
            chart.setDark(dark);
            chart.setPriceLines(List.of(line("alarm", PriceLines.Kind.ALARM, "101.20", "Alarm über 101,20", true),
                    line("entry", PriceLines.Kind.ENTRY, "100.40", "", false), line("order", PriceLines.Kind.ORDER, "100.42", "Kauf 10 Stück", true),
                    line("stop", PriceLines.Kind.STOP, "98.90", "Stopp", true), line("target", PriceLines.Kind.TARGET, "101.60", "Ziel", true),
                    line("barrier", PriceLines.Kind.KNOCK_OUT, "80.00", "", false), line("idea", PriceLines.Kind.IDEA, "99.50", "Idee", false),
                    line("far1", PriceLines.Kind.ALARM, "120.00", "Alarm über 120,00", true), line("far2", PriceLines.Kind.TARGET, "125.00", "Ziel", true),
                    line("far3", PriceLines.Kind.TARGET, "126.00", "Ziel", true), line("far4", PriceLines.Kind.TARGET, "127.00", "Ziel", true),
                    line("far5", PriceLines.Kind.TARGET, "128.00", "Ziel", true)));
            chart.layout();
            UiPreview.write(chart, "price-lines-" + (dark ? "dark" : "light") + ".png");
            List<Bounds> tags = new ArrayList<>();
            for (String id : List.of("alarm", "entry", "order", "stop", "target", "barrier", "idea", "far1")) {
                Bounds tag = chart.priceLineTag(id);
                assertNotNull(tag, id);
                tags.forEach(other -> assertFalse(other.intersects(tag), id + " lies on another tag"));
                assertTrue(chart.ownTags().contains(tag), id + " can be read in the picture of a problem report");
                tags.add(tag);
            }
            assertNull(chart.priceLineTag("far2"), "the rest at an edge is only counted");
            assertNotNull(chart.priceLineCount(true));
            assertNull(chart.priceLineCount(false), "one line alone needs no number");
            assertTrue(chart.priceLineTag("barrier").getMaxY() > 300, "a line below the picture waits at its lower edge");
        }
    }

    private void theMouseListsWhatLiesBehindAnEdge() {
        for (boolean dark : new boolean[] {false, true}) {
            CandleChart chart = chart();
            chart.setDark(dark);
            moved.clear();
            chart.setOnPriceLineMoved((shown, price) -> moved.add(shown.line().id()));
            chart.setPriceLines(List.of(line("barrier1", PriceLines.Kind.KNOCK_OUT, "80.00", "DEMO01: Knock-out", false),
                    line("barrier2", PriceLines.Kind.KNOCK_OUT, "85.50", "DEMO02: Knock-out", false),
                    line("alarm", PriceLines.Kind.ALARM, "90.00", "Alarm unter 90,00", true),
                    line("even", PriceLines.Kind.BREAK_EVEN, "95.20", "DEMO03: Gewinnschwelle", false)));
            chart.layout();
            Node canvas = canvas(chart);
            Bounds count = chart.priceLineCount(false);
            assertNotNull(chart.priceLineTag("even"), "the nearest one keeps its tag");
            assertNull(chart.priceLineTag("alarm"));
            assertFalse(count.intersects(chart.priceLineTag("even")));
            mouse(canvas, MouseEvent.MOUSE_MOVED, MouseButton.NONE, count.getCenterX(), count.getCenterY());
            chart.layout();
            UiPreview.write(chart, "price-lines-listed-" + (dark ? "dark" : "light") + ".png");
            List<Bounds> rows = List.of("even", "alarm", "barrier2", "barrier1").stream().map(chart::priceLineTag).toList();
            for (int i = 1; i < rows.size(); i++) assertTrue(rows.get(i).getMinY() >= rows.get(i - 1).getMaxY(), "by price, each in a row of its own");
            for (Bounds row : rows) assertTrue(chart.ownTags().stream().anyMatch(tag -> tag.contains(row)), "the list can be read in the picture of a problem report");
            // The way to a row leads through the list, which stays open; one that may be moved is pulled into the picture.
            Bounds row = rows.get(1);
            mouse(canvas, MouseEvent.MOUSE_MOVED, MouseButton.NONE, row.getCenterX(), row.getCenterY());
            assertEquals(Cursor.V_RESIZE, canvas.getCursor());
            mouse(canvas, MouseEvent.MOUSE_PRESSED, MouseButton.PRIMARY, row.getCenterX(), row.getCenterY());
            mouse(canvas, MouseEvent.MOUSE_DRAGGED, MouseButton.PRIMARY, row.getCenterX(), 200);
            mouse(canvas, MouseEvent.MOUSE_RELEASED, MouseButton.PRIMARY, row.getCenterX(), 200);
            chart.layout();
            assertEquals(List.of("alarm"), moved);
            assertEquals(chart.priceAt(200), chart.priceLines().stream().filter(shown -> shown.line().id().equals("alarm")).findFirst().orElseThrow().line().price().doubleValue(), 0.05);
            // Away from the list it is gone.
            count = chart.priceLineCount(false);
            mouse(canvas, MouseEvent.MOUSE_MOVED, MouseButton.NONE, count.getCenterX(), count.getCenterY());
            assertNotNull(chart.priceLineTag("barrier1"));
            mouse(canvas, MouseEvent.MOUSE_MOVED, MouseButton.NONE, 200, 100);
            assertNull(chart.priceLineTag("barrier1"));
        }
    }

    private void aTagNamesThePriceTheAxisHasNoRoomFor() {
        CandleChart chart = chart();
        PriceLines.Shown above = line("above", PriceLines.Kind.TARGET, "100.45", "Ziel", true);
        double alone = tagWidth(chart, line("strike", PriceLines.Kind.STRIKE, "100.40", "Basispreis", false));
        assertTrue(tagWidth(chart, line("strike", PriceLines.Kind.STRIKE, "100.40", "Basispreis", false), above) > alone + 20, "Basispreis 100,40");
        assertEquals(alone, tagWidth(chart, line("strike", PriceLines.Kind.STRIKE, "99.40", "Basispreis", false), above), "with a place on the axis it needs none");
        PriceLines.Shown alarm = line("alarm", PriceLines.Kind.ALARM, "100.40", "Alarm über 100,40", true);
        assertEquals(tagWidth(chart, alarm), tagWidth(chart, alarm, above), "what names its price says it once");
        // The figure in front is the product's name, the one behind it a date that must not run into the price.
        double named = tagWidth(chart, line("strike", PriceLines.Kind.STRIKE, "100.40", "DEMO01: Basispreis", false), above)
                - tagWidth(chart, line("strike", PriceLines.Kind.STRIKE, "100.40", "DEMO01: Basispreis", false));
        double dated = tagWidth(chart, line("strike", PriceLines.Kind.STRIKE, "100.40", "Schwelle am 19.06.", false), above)
                - tagWidth(chart, line("strike", PriceLines.Kind.STRIKE, "100.40", "Schwelle am 19.06.", false));
        assertTrue(dated > named, dated + " " + named);
    }

    /** How wide the tag of the first of these lines is when they are all there is. */
    private static double tagWidth(CandleChart chart, PriceLines.Shown... lines) {
        chart.setPriceLines(List.of(lines));
        chart.layout();
        return chart.priceLineTag(lines[0].line().id()).getWidth();
    }

    /** The prices are what the user looks at: tags at one height do not run across them. */
    private void tagsKeepToTheRightHalf() {
        CandleChart chart = chart();
        chart.setPriceLines(IntStream.range(0, 7).mapToObj(i -> line("line" + i, PriceLines.Kind.STRIKE, "100." + (40 + i), "DEMO0" + i + ": Basispreis", false)).toList());
        chart.layout();
        UiPreview.write(chart, "price-lines-one-height.png");
        List<Bounds> tags = IntStream.range(0, 7).mapToObj(i -> chart.priceLineTag("line" + i)).filter(java.util.Objects::nonNull).toList();
        assertTrue(tags.size() > 1 && tags.size() < 7, "some of them: " + tags.size());
        for (Bounds tag : tags) {
            assertTrue(tag.getMinX() >= (chart.getWidth() - CandleChart.RIGHT) / 2 - 1, tag.toString());
            for (Bounds other : tags) assertTrue(tag == other || !tag.intersects(other), tag + " " + other);
        }
        // One alone may be as long as it is.
        chart.setPriceLines(List.of(line("long", PriceLines.Kind.IDEA, "100.40", "Idee vom ersten Handelstag nach den Quartalszahlen: Rücksetzer auf den alten Ausbruch kaufen, wenn das Volumen bleibt", false)));
        chart.layout();
        assertTrue(chart.priceLineTag("long").getMinX() < chart.getWidth() / 2);
    }

    private void whatLiesBehindAnEdgeIsCountedInAFullRow() {
        CandleChart chart = chart();
        // Its row at the edge is full of the tags of lines that are in the picture.
        double edge = chart.priceAt(chart.plotted().top() + 8);
        List<PriceLines.Shown> lines = new ArrayList<>(IntStream.range(0, 5).mapToObj(i ->
                line("in" + i, PriceLines.Kind.STRIKE, price(edge).toPlainString(), "DEMO0" + i + ": Basispreis", false)).toList());
        for (int i = 0; i < 3; i++) lines.add(line("out" + i, PriceLines.Kind.TARGET, 120 + i + ".00", "Ziel aus dem Handelsplan", true));
        chart.setPriceLines(lines);
        chart.layout();
        UiPreview.write(chart, "price-lines-full-row.png");
        assertNull(chart.priceLineTag("out0"), "no room for the nearest one");
        Bounds count = chart.priceLineCount(true);
        assertNotNull(count);
        for (int i = 0; i < 5; i++) {
            Bounds tag = chart.priceLineTag("in" + i);
            assertTrue(tag == null || !tag.intersects(count), "in" + i);
        }
        assertTrue(chart.ownTags().contains(count), "nobody touches it up in the picture of a problem report otherwise");
        mouse(canvas(chart), MouseEvent.MOUSE_MOVED, MouseButton.NONE, count.getCenterX(), count.getCenterY());
        chart.layout();
        for (int i = 0; i < 3; i++) assertNotNull(chart.priceLineTag("out" + i), "the list names the nearest one, too");
    }

    private void symbolsLieBehindTheTags() {
        for (boolean dark : new boolean[] {false, true}) {
            CandleChart chart = chart();
            chart.setDark(dark);
            List<String> prices = List.of("99.20", "98.85", "98.46");
            chart.setPriceLines(prices.stream().map(price -> line(price, PriceLines.Kind.BREAK_EVEN, price, "Gewinnschwelle", false)).toList());
            chart.layout();
            WritableImage before = chart.snapshot(null, null);
            int last = chart.candles().size() - 1;
            chart.setPatterns(IntStream.rangeClosed(last - 60, last).mapToObj(i -> new PatternMatch(PatternKind.HAMMER, PatternKind.HAMMER.direction(), i, i, i,
                    PatternMatch.Status.CONFIRMED, -1, List.of(), List.of(), "")).toList());
            chart.layout();
            UiPreview.write(chart, "price-lines-symbols-" + (dark ? "dark" : "light") + ".png");
            WritableImage after = chart.snapshot(null, null);
            assertTrue(different(before, after, new javafx.geometry.BoundingBox(0, 0, chart.getWidth(), chart.getHeight())) > 100, "there are symbols");
            for (String price : prices) assertEquals(0, different(before, after, chart.priceLineTag(price)), "nothing lies on the tag at " + price);
        }
    }

    private static int different(WritableImage one, WritableImage other, Bounds area) {
        int count = 0;
        for (int y = (int) Math.ceil(area.getMinY()); y < (int) area.getMaxY(); y++) {
            for (int x = (int) Math.ceil(area.getMinX()); x < (int) area.getMaxX(); x++) {
                if (one.getPixelReader().getArgb(x, y) != other.getPixelReader().getArgb(x, y)) count++;
            }
        }
        return count;
    }

    private void narrowChartsKeepTheTagsInside() {
        CandleChart chart = chart();
        chart.resize(250, 420);
        chart.setPriceLines(List.of(line("one", PriceLines.Kind.BREAK_EVEN, "80.00", "DEMO01: Gewinnschwelle am Laufzeitende des Scheins", false),
                line("two", PriceLines.Kind.KNOCK_OUT, "85.50", "DEMO02: Höchstbetrag am Laufzeitende des Scheins", false),
                line("in1", PriceLines.Kind.ENTRY, "100.40", "DEMO03: Einstieg vom ersten Handelstag", false),
                line("in2", PriceLines.Kind.TARGET, "100.41", "DEMO04: Ziel aus dem Handelsplan", false)));
        chart.layout();
        UiPreview.write(chart, "price-lines-narrow.png");
        Bounds count = chart.priceLineCount(false);
        Bounds nearest = chart.priceLineTag("two");
        assertTrue(count.getMinX() >= 0 && count.getMaxX() <= nearest.getMinX(), count + " " + nearest);
        for (String id : List.of("in1", "in2")) {
            Bounds tag = chart.priceLineTag(id);
            assertTrue(tag == null || tag.getMinX() >= 0, id);
        }
        assertTrue(chart.priceLineTag("in1") == null || chart.priceLineTag("in2") == null, "two that do not fit beside each other do not lie on each other");
        // The one without a tag shows it under the mouse.
        String hidden = chart.priceLineTag("in1") == null ? "in1" : "in2";
        assertNull(chart.priceLineTag(hidden));
    }

    private void noValueLooksOutFromBehindATag() {
        CandleChart chart = chart();
        // Without the price of now, whose own label would take away one of them.
        chart.setCandles(chart.candles().subList(0, 160));
        chart.layout();
        List<PriceScale.Value> plain = chart.axisValues();
        assertEquals(3, plain.size(), plain.toString());
        PriceScale.Value beside = plain.get(1);
        for (int distance : new int[] {-11, -3, 9, 14}) {
            chart.setPriceLines(List.of(line("alarm", PriceLines.Kind.ALARM, BigDecimal.valueOf(chart.priceAt(beside.y() + distance)).setScale(4, RoundingMode.HALF_UP).toPlainString(), "", true)));
            chart.layout();
            assertEquals(plain.stream().filter(value -> !value.equals(beside)).toList(), chart.axisValues(), "only the one behind the tag goes, " + distance);
        }
        chart.setPriceLines(List.of(line("alarm", PriceLines.Kind.ALARM, BigDecimal.valueOf(chart.priceAt(beside.y() + 19)).setScale(4, RoundingMode.HALF_UP).toPlainString(), "", true)));
        chart.layout();
        assertEquals(plain, chart.axisValues());
    }

    private void movedOnReleaseOnly() {
        CandleChart chart = chart();
        moved.clear();
        chart.setOnPriceLineMoved((shown, price) -> moved.add(shown.line().id() + " " + price));
        chart.setPriceLines(List.of(line("alarm", PriceLines.Kind.ALARM, "100.40", "Alarm über 100,40", true)));
        chart.layout();
        Node canvas = canvas(chart);
        double y = chart.projection().y(new com.aresstack.aitrader.analysis.drawing.ChartPoint(chart.candles().getFirst().time(), 100.40));
        mouse(canvas, MouseEvent.MOUSE_MOVED, MouseButton.NONE, 300, y + 2);
        chart.layout();
        assertEquals(Cursor.V_RESIZE, canvas.getCursor());
        int first = under(chart, 400);
        mouse(canvas, MouseEvent.MOUSE_PRESSED, MouseButton.PRIMARY, 300, y + 2);
        chart.layout();
        long pictures = chart.paintPasses()[0];
        for (int i = 1; i <= 40; i++) {
            mouse(canvas, MouseEvent.MOUSE_DRAGGED, MouseButton.PRIMARY, 300 + i, y + 2 - i);
            chart.layout();
        }
        assertEquals(pictures, chart.paintPasses()[0], "the picture stands still while the line follows the mouse");
        assertTrue(moved.isEmpty(), "nothing is told on the way");
        UiPreview.write(chart, "price-lines-held.png");
        double target = chart.priceAt(y - 40);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, MouseButton.PRIMARY, 340, y - 38);
        chart.layout();
        assertEquals(1, moved.size());
        BigDecimal price = new BigDecimal(moved.getFirst().split(" ")[1]);
        assertEquals(target, price.doubleValue(), 0.03, "the line stands where it was let go");
        assertEquals(0, price.movePointRight(2).remainder(BigDecimal.ONE).signum(), "a price with two decimals: " + price);
        assertEquals(price, chart.priceLines().getFirst().line().price());
        assertEquals(first, under(chart, 400), "the chart did not move");
    }

    private void escapePutsItBack() {
        CandleChart chart = chart();
        moved.clear();
        chart.setOnPriceLineMoved((shown, price) -> moved.add(shown.line().id()));
        chart.setPriceLines(List.of(line("stop", PriceLines.Kind.STOP, "100.40", "Stopp", true)));
        chart.layout();
        Node canvas = canvas(chart);
        Bounds tag = chart.priceLineTag("stop");
        int first = under(chart, 400);
        mouse(canvas, MouseEvent.MOUSE_PRESSED, MouseButton.PRIMARY, tag.getCenterX(), tag.getCenterY());
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, MouseButton.PRIMARY, tag.getCenterX(), tag.getCenterY() + 60);
        chart.layout();
        Event.fireEvent(chart, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE, false, false, false, false));
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, MouseButton.PRIMARY, tag.getCenterX() - 90, tag.getCenterY() + 90);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, MouseButton.PRIMARY, tag.getCenterX() - 90, tag.getCenterY() + 90);
        chart.layout();
        assertTrue(moved.isEmpty());
        assertEquals(tag, chart.priceLineTag("stop"), "back where it was");
        assertEquals(first, under(chart, 400), "and the rest of the drag moves nothing");
        // A click without a movement tells nothing either.
        mouse(canvas, MouseEvent.MOUSE_PRESSED, MouseButton.PRIMARY, tag.getCenterX(), tag.getCenterY());
        mouse(canvas, MouseEvent.MOUSE_RELEASED, MouseButton.PRIMARY, tag.getCenterX(), tag.getCenterY());
        assertTrue(moved.isEmpty());
    }

    private void everyStepIsToldOnTheWay() {
        CandleChart chart = chart();
        moved.clear();
        List<String> moving = new ArrayList<>();
        chart.setOnPriceLineMoved((shown, price) -> moved.add(shown.line().id() + " " + price));
        chart.setOnPriceLineMoving((shown, price) -> moving.add(shown.line().id() + " " + price));
        chart.setPriceLines(List.of(line("stop", PriceLines.Kind.STOP, "100.40", "Stopp", true)));
        chart.layout();
        Node canvas = canvas(chart);
        Bounds tag = chart.priceLineTag("stop");
        mouse(canvas, MouseEvent.MOUSE_PRESSED, MouseButton.PRIMARY, tag.getCenterX(), tag.getCenterY());
        assertTrue(moving.isEmpty(), "a click alone moves nothing");
        for (int i = 1; i <= 3; i++) mouse(canvas, MouseEvent.MOUSE_DRAGGED, MouseButton.PRIMARY, tag.getCenterX(), tag.getCenterY() + 20 * i);
        chart.layout();
        assertEquals(3, moving.size());
        assertEquals(3, moving.stream().distinct().count(), "each time where it stands then: " + moving);
        assertEquals(new BigDecimal("100.40"), chart.priceLines().getFirst().line().price(), "nothing has changed yet");
        mouse(canvas, MouseEvent.MOUSE_RELEASED, MouseButton.PRIMARY, tag.getCenterX(), tag.getCenterY() + 60);
        chart.layout();
        assertEquals(List.of(moving.getLast()), moved, "what was told last is what counts");
        // Taken back with Escape, the old price is told once more, and then no other.
        moving.clear();
        String before = "stop " + chart.priceLines().getFirst().line().price();
        Bounds now = chart.priceLineTag("stop");
        mouse(canvas, MouseEvent.MOUSE_PRESSED, MouseButton.PRIMARY, now.getCenterX(), now.getCenterY());
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, MouseButton.PRIMARY, now.getCenterX(), now.getCenterY() - 50);
        Event.fireEvent(chart, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE, false, false, false, false));
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, MouseButton.PRIMARY, now.getCenterX(), now.getCenterY() - 90);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, MouseButton.PRIMARY, now.getCenterX(), now.getCenterY() - 90);
        assertEquals(2, moving.size());
        assertEquals(before, moving.getLast());
        assertEquals(1, moved.size());
    }

    private void lineFromOutsideIsPulledIn() {
        CandleChart chart = chart();
        moved.clear();
        chart.setOnPriceLineMoved((shown, price) -> moved.add(price.toPlainString()));
        chart.setPriceLines(List.of(line("alarm", PriceLines.Kind.ALARM, "150.00", "Alarm über 150,00", true)));
        chart.layout();
        Bounds tag = chart.priceLineTag("alarm");
        Node canvas = canvas(chart);
        mouse(canvas, MouseEvent.MOUSE_PRESSED, MouseButton.PRIMARY, tag.getCenterX(), tag.getCenterY());
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, MouseButton.PRIMARY, tag.getCenterX(), 200);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, MouseButton.PRIMARY, tag.getCenterX(), 200);
        chart.layout();
        assertEquals(chart.priceAt(200), Double.parseDouble(moved.getFirst()), 0.05);
    }

    private void fixedLinesAndToolsKeepTheirGestures() {
        CandleChart chart = chart();
        moved.clear();
        chart.setOnPriceLineMoved((shown, price) -> moved.add("moved"));
        chart.setPriceLines(List.of(line("entry", PriceLines.Kind.ENTRY, "100.40", "Einstieg", false), line("alarm", PriceLines.Kind.ALARM, "101.00", "", true)));
        chart.layout();
        Node canvas = canvas(chart);
        Bounds fixed = chart.priceLineTag("entry");
        int first = under(chart, 400);
        mouse(canvas, MouseEvent.MOUSE_PRESSED, MouseButton.PRIMARY, 400, fixed.getCenterY());
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, MouseButton.PRIMARY, 520, fixed.getCenterY());
        mouse(canvas, MouseEvent.MOUSE_RELEASED, MouseButton.PRIMARY, 520, fixed.getCenterY());
        chart.layout();
        assertNotEquals(first, under(chart, 400), "a line that cannot be moved does not keep the chart from moving");
        DrawingLayer layer = chart.drawings();
        layer.setActiveTool(layer.tools().find(HorizontalLineTool.ID).orElseThrow());
        double y = chart.priceLineTag("alarm").getCenterY();
        mouse(canvas, MouseEvent.MOUSE_PRESSED, MouseButton.PRIMARY, 300, y);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, MouseButton.PRIMARY, 300, y);
        assertEquals(1, layer.drawings().size(), "a chosen tool draws, also on a line");
        assertTrue(moved.isEmpty());
    }

    private void rightClickNamesThePlace() {
        CandleChart chart = chart();
        List<CandleChart.Spot> spots = new ArrayList<>();
        chart.setOnSpotMenu(spots::add);
        chart.setPriceLines(List.of(line("alarm", PriceLines.Kind.ALARM, "101.00", "", true)));
        chart.layout();
        Node canvas = canvas(chart);
        for (double y : new double[] {220, chart.priceLineTag("alarm").getCenterY(), chart.getHeight() - 60}) {
            mouse(canvas, MouseEvent.MOUSE_PRESSED, MouseButton.SECONDARY, 400, y);
            mouse(canvas, MouseEvent.MOUSE_RELEASED, MouseButton.SECONDARY, 400, y);
        }
        assertEquals(3, spots.size());
        assertEquals(chart.priceAt(220), spots.get(0).price().doubleValue(), 0.05);
        assertEquals(under(chart, 400), spots.get(0).candle());
        assertNull(spots.get(0).line());
        assertEquals("alarm", spots.get(1).line().id());
        assertEquals(new BigDecimal("101.00"), spots.get(1).price());
        assertNull(spots.get(2).price(), "the volume has no price");
    }

    private static PriceLines.Shown line(String id, PriceLines.Kind kind, String price, String label, boolean movable) {
        return new PriceLines.Shown(OWNER, new PriceLines.Line(id, kind, new BigDecimal(price), label, movable));
    }

    private static CandleChart chart() {
        CandleChart chart = new CandleChart();
        chart.setStyle(ChartStyle.CANDLESTICK);
        chart.setPeriod(AggregationPeriod.FIVE_MINUTES);
        chart.setCandles(candles(200));
        Stage stage = new Stage();
        stage.setScene(new Scene(chart, 900, 460));
        chart.resize(900, 460);
        chart.layout();
        return chart;
    }

    private static List<Candle> candles(int count) {
        ZonedDateTime start = ZonedDateTime.of(2026, 12, 15, 9, 0, 0, 0, ZoneId.of("Europe/Berlin"));
        List<Candle> candles = new ArrayList<>();
        double before = 100;
        for (int i = 0; i < count; i++) {
            double open = before;
            double close = 100 + 1.4 * Math.sin(i / 19.0) + 0.25 * Math.sin(i * 1.7);
            before = close;
            candles.add(new Candle(start.plusMinutes(5L * i).toInstant(), price(open), price(Math.max(open, close) + 0.12),
                    price(Math.min(open, close) - 0.12), price(close), BigDecimal.valueOf(1000 + 300 * Math.sin(i))));
        }
        return candles;
    }

    private static BigDecimal price(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }

    private static int under(CandleChart chart, double x) {
        return chart.candleIndexAt(x);
    }

    private static Node canvas(CandleChart chart) {
        return chart.getChildrenUnmodifiable().getFirst();
    }

    private static void mouse(Node node, EventType<MouseEvent> type, MouseButton button, double x, double y) {
        boolean down = type != MouseEvent.MOUSE_RELEASED && type != MouseEvent.MOUSE_MOVED;
        Event.fireEvent(node, new MouseEvent(type, x, y, x, y, button, 1, false, false, false, false,
                down && button == MouseButton.PRIMARY, false, down && button == MouseButton.SECONDARY, false, false, true, null));
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
