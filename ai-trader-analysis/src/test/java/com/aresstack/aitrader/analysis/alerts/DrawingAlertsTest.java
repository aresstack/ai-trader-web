package com.aresstack.aitrader.analysis.alerts;

import com.aresstack.aitrader.analysis.drawing.ChartPoint;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingScope;
import com.aresstack.aitrader.analysis.drawing.DrawingStyle;
import com.aresstack.aitrader.analysis.drawing.InMemoryDrawingStore;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.alerts.AlertField;
import com.aresstack.aitrader.domain.alerts.AlertKind;
import com.aresstack.aitrader.domain.alerts.AlertNeed;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DrawingAlertsTest {
    private static final DrawingScope CHART = DrawingScope.of(Watched.VENUE);
    private final InMemoryDrawingStore store = new InMemoryDrawingStore();
    private Instant now = day(40);
    private final Clock clock = new Clock() {
        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };
    private final AlertKind kind = new DrawingCondition.Kind(new DrawnLines(store, ZoneOffset.UTC), clock);

    private static Instant day(double index) {
        return Watched.START.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds((long) (index * 86_400));
    }

    private static Drawing drawing(String id, String tool, ChartPoint... anchors) {
        return new Drawing(id, tool, List.of(anchors), DrawingStyle.DEFAULT, Map.of());
    }

    private static double[] flat(int days, double price) {
        double[] closes = new double[days];
        Arrays.fill(closes, price);
        return closes;
    }

    @Test void aTrendLineGoesOnBeyondItsEnd() {
        // It rises by one every ten days, from 90 on the tenth day.
        store.save(CHART, List.of(drawing("a", "trend-line", new ChartPoint(day(10), 90), new ChartPoint(day(20), 91))));
        Watched watched = new Watched(kind.read(Map.of("line", "DEMO1@DEMO#a")), 100.0).before(flat(40, 100));
        assertEquals(List.of(), watched.price(100));
        assertEquals("93.00", watched.mark(), "where it crosses the candle of today, the fortieth after the first");
        assertEquals("berührt Trendlinie", watched.alert.text());
        assertEquals("noch 7,0 %", watched.way());
        assertEquals(List.of(), watched.price(93.4));
        assertEquals(List.of("hat die Trendlinie bei 93,00 € erreicht"), watched.price(93));
        assertEquals("Trendlinie berührt (93,00 €)", watched.last.headline());
        assertEquals(-1, watched.alert.condition().went(watched.alert));
    }

    @Test void whoeverMovesALineTouchesNothing() {
        Drawing line = drawing("a", "horizontal-line", new ChartPoint(day(3), 95));
        store.save(CHART, List.of(line));
        Watched watched = new Watched(kind.read(Map.of("line", "DEMO1@DEMO#a", "side", "below")), 100.0).before(flat(40, 100));
        assertEquals("unter Linie bei 95,00 €", watched.alert.text());
        assertEquals(List.of(), watched.price(100));
        store.save(CHART, List.of(line.withAnchors(List.of(new ChartPoint(day(3), 105)))));
        assertEquals(List.of(), watched.price(100), "the line now lies above the price, nothing has fallen below it");
        assertEquals("schon darunter", watched.way());
        store.save(CHART, List.of(line.withAnchors(List.of(new ChartPoint(day(3), 98)))));
        assertEquals(List.of(), watched.price(99));
        assertEquals(List.of("ist unter die Linie gefallen"), watched.price(97.9));
    }

    @Test void aDeletedLineIsWaitedFor() {
        Drawing line = drawing("a", "horizontal-line", new ChartPoint(day(3), 95));
        store.save(CHART, List.of(line));
        Watched watched = new Watched(kind.read(Map.of("line", "DEMO1@DEMO#a")), 100.0).before(flat(40, 100));
        watched.price(100);
        store.save(CHART, List.of());
        assertEquals("Linie gelöscht", watched.alert.condition().missing(watched.alert));
        assertEquals("berührt gezeichnete Linie", watched.alert.text());
        assertEquals(List.of(), watched.price(90));
        store.save(CHART, List.of(line));
        assertEquals("", watched.alert.condition().missing(watched.alert));
        assertEquals(List.of(), watched.price(95.5), "what happened while there was no line does not count");
        assertEquals(1, watched.price(95).size());
    }

    @Test void aChannelHasTwoLinesAndABoxTwoEdges() {
        Drawing channel = drawing("c", "trend-channel", new ChartPoint(day(0), 90), new ChartPoint(day(40), 94), new ChartPoint(day(20), 102));
        Drawing box = drawing("b", "rectangle", new ChartPoint(day(5), 97), new ChartPoint(day(9), 103));
        store.save(CHART, List.of(channel, box));
        List<DrawnLines.Line> lines = DrawnLines.of(CHART, channel);
        assertEquals(List.of("untere Kanallinie", "obere Kanallinie"), lines.stream().map(DrawnLines.Line::name).toList());
        Watched upper = new Watched(kind.read(Map.of("line", lines.get(1).reference())), 100.0).before(flat(40, 100));
        upper.price(100);
        assertEquals("104.00", upper.mark());
        assertEquals(lines.get(1), DrawnLines.nearest(lines, new BigDecimal("101")));
        assertEquals(List.of("Oberkante des Rechtecks", "Unterkante des Rechtecks"), DrawnLines.of(CHART, box).stream().map(DrawnLines.Line::name).toList());
        Watched edge = new Watched(kind.read(Map.of("line", DrawnLines.of(CHART, box).getFirst().reference(), "side", "above")), 100.0).before(flat(40, 100));
        edge.price(100);
        assertEquals(List.of("ist über die Oberkante des Rechtecks gestiegen"), edge.price(103.2));
    }

    @Test void theLevelsOfARetracementAreLinesToo() {
        Drawing swing = drawing("f", "fibonacci-retracement", new ChartPoint(day(5), 100), new ChartPoint(day(9), 200));
        List<DrawnLines.Line> lines = DrawnLines.of(CHART, swing);
        assertEquals(7, lines.size());
        store.save(CHART, List.of(swing));
        DrawnLines.Line golden = DrawnLines.nearest(lines, new BigDecimal("160"));
        assertEquals("Fibonacci-Linie 61,8 %", golden.name());
        Watched watched = new Watched(kind.read(Map.of("line", golden.reference())), 180.0).before(flat(40, 180));
        watched.price(180);
        assertEquals("161.80", watched.mark());
        assertEquals("berührt Fibonacci-Linie 61,8 % bei 161,80 €", watched.alert.text());
    }

    @Test void theChoiceIsWhatIsDrawnInThisChart() {
        assertEquals(Optional.of("nichts gezeichnet"), kind.unavailable(Watched.SHARE, Watched.VENUE));
        store.save(CHART, List.of(drawing("t", "text", new ChartPoint(day(1), 90)), drawing("a", "trend-line", new ChartPoint(day(10), 90), new ChartPoint(day(20), 91)),
                drawing("h", "horizontal-line", new ChartPoint(day(3), 95))));
        assertEquals(Optional.empty(), kind.unavailable(Watched.SHARE, Watched.VENUE));
        AlertField field = kind.fields(Watched.SHARE, Watched.VENUE).getFirst();
        assertEquals(List.of("Linie bei 95,00", "Trendlinie vom 11.01."), field.choices().stream().map(AlertField.Choice::label).toList(), "the newest first");
        assertFalse(DrawnLines.touchable(store.load(CHART).getFirst()));
        assertEquals("Bitte eine Linie wählen.", assertThrows(IllegalArgumentException.class, () -> kind.read(Map.of())).getMessage());
    }

    @Test void theCandlesReachBackToWhereTheLineBegins() {
        store.save(CHART, List.of(drawing("a", "trend-line", new ChartPoint(day(10), 90), new ChartPoint(day(20), 91)), drawing("h", "horizontal-line", new ChartPoint(day(3), 95))));
        now = day(80);
        assertEquals(Set.of(AlertNeed.PRICE, AlertNeed.bars(AggregationPeriod.ONE_DAY, 55)), kind.read(Map.of("line", "DEMO1@DEMO#a")).needs());
        assertEquals(Set.of(AlertNeed.PRICE), kind.read(Map.of("line", "DEMO1@DEMO#h")).needs());
        now = day(10).plus(Duration.ofDays(2));
        assertEquals(Set.of(AlertNeed.PRICE, AlertNeed.bars(AggregationPeriod.FIVE_MINUTES, 500)), kind.read(Map.of("line", "DEMO1@DEMO#a", "bars", "intraday")).needs());
        now = day(10).plus(Duration.ofDays(8));
        assertEquals(Set.of(AlertNeed.PRICE, AlertNeed.bars(AggregationPeriod.ONE_HOUR, 500)), kind.read(Map.of("line", "DEMO1@DEMO#a", "bars", "intraday")).needs());
        assertEquals("intraday", kind.read(Map.of("line", "DEMO1@DEMO#a", "bars", "intraday")).settings().get("bars"));
        assertTrue(kind.read(Map.of("line", "DEMO1@DEMO#a")).settings().keySet().containsAll(Set.of("line", "side")));
    }
}
