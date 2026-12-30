package com.aresstack.aitrader.analysis.alerts;

import com.aresstack.aitrader.analysis.drawing.ChartPoint;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingScope;
import com.aresstack.aitrader.analysis.drawing.DrawingStore;
import com.aresstack.aitrader.analysis.drawing.HorizontalLineTool;
import com.aresstack.aitrader.analysis.drawing.RectangleTool;
import com.aresstack.aitrader.analysis.drawing.TradingTimeAxis;
import com.aresstack.aitrader.analysis.drawing.TrendChannelTool;
import com.aresstack.aitrader.analysis.drawing.TrendLineTool;
import com.aresstack.aitrader.analysis.drawing.advanced.FibonacciRetracementTool;
import com.aresstack.aitrader.analysis.drawing.analytics.Level;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.alerts.AlertText;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** The lines the user has drawn into the charts, as far as a price can come to them. */
public final class DrawnLines {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.");
    private static final String BASE = "base", PARALLEL = "parallel", TOP = "top", BOTTOM = "bottom";

    /**
     * One line of a drawing. A trend line goes on beyond its end: whoever waits for a touch means where it leads.
     *
     * @param part which of its lines; empty for a drawing that is a single one
     */
    public record Line(DrawingScope chart, Drawing drawing, String part) {
        /** Finds it again, see {@link DrawnLines#find}. */
        public String reference() {
            return chart.key() + "#" + drawing.id() + (part.isEmpty() ? "" : "#" + part);
        }

        /** Whether it stays at one price for ever. */
        boolean level() {
            return switch (drawing.tool()) {
                case TrendLineTool.ID, TrendChannelTool.ID -> false;
                default -> true;
            };
        }

        /** Where it begins; candles have to reach back to there. */
        Instant from() {
            return drawing.anchors().stream().map(ChartPoint::time).min(Comparator.naturalOrder()).orElseThrow();
        }

        /** Changes whenever the user moves it. */
        String shape() {
            StringBuilder shape = new StringBuilder();
            for (ChartPoint anchor : drawing.anchors()) shape.append(anchor.time().getEpochSecond()).append('/').append(anchor.price()).append(' ');
            return Integer.toString(shape.toString().hashCode(), 36);
        }

        /** With "die" in front: "Trendlinie", "obere Kanallinie", "Fibonacci-Linie 38,2 %". */
        public String name() {
            return switch (drawing.tool()) {
                case TrendLineTool.ID -> "Trendlinie";
                case TrendChannelTool.ID -> part.equals(PARALLEL) == raised() ? "obere Kanallinie" : "untere Kanallinie";
                case RectangleTool.ID -> part.equals(TOP) ? "Oberkante des Rechtecks" : "Unterkante des Rechtecks";
                case FibonacciRetracementTool.ID -> "Fibonacci-Linie " + part;
                default -> "Linie";
            };
        }

        /** Whether the parallel line of a channel lies above the one it was drawn from. */
        private boolean raised() {
            // The third point lies above the middle of the base line, whatever candles lie between.
            return drawing.anchor(2).price() >= (drawing.anchor(0).price() + drawing.anchor(1).price()) / 2;
        }

        /**
         * Its price at the newest of these candles, there where the chart shows it cross that candle.
         *
         * @param candles from where the line begins until now; a level needs none
         */
        public Optional<BigDecimal> price(List<Candle> candles, com.aresstack.aitrader.domain.AggregationPeriod period) {
            if (level()) return at(height());
            if (candles.isEmpty()) return Optional.empty();
            TradingTimeAxis axis = TradingTimeAxis.of(candles, period);
            double x1 = axis.index(drawing.anchor(0).time()), x2 = axis.index(drawing.anchor(1).time());
            if (x1 == x2) return Optional.empty();
            double slope = (drawing.anchor(1).price() - drawing.anchor(0).price()) / (x2 - x1), newest = candles.size() - 1;
            double price = drawing.anchor(0).price() + slope * (newest - x1);
            if (part.equals(PARALLEL)) {
                ChartPoint third = drawing.anchor(2);
                price += third.price() - (drawing.anchor(0).price() + slope * (axis.index(third.time()) - x1));
            }
            return at(price);
        }

        /** About where it lies, without any candles: for telling the lines of one drawing apart. */
        private double near() {
            return level() ? height() : part.equals(PARALLEL) ? drawing.anchor(2).price() : (drawing.anchor(0).price() + drawing.anchor(1).price()) / 2;
        }

        private double height() {
            double one = drawing.anchor(0).price(), other = drawing.anchor(drawing.anchors().size() - 1).price();
            return switch (drawing.tool()) {
                case RectangleTool.ID -> part.equals(TOP) ? Math.max(one, other) : Math.min(one, other);
                case FibonacciRetracementTool.ID -> FibonacciRetracementTool.levels(drawing).stream().filter(level -> level.ratio().label().equals(part))
                        .mapToDouble(Level::position).findFirst().orElse(Double.NaN);
                default -> one;
            };
        }

        private static Optional<BigDecimal> at(double price) {
            return Double.isNaN(price) || price <= 0 ? Optional.empty() : Optional.of(AlertText.rounded(BigDecimal.valueOf(price)));
        }
    }

    private final DrawingStore store;
    private final ZoneId zone;

    public DrawnLines(DrawingStore store, ZoneId zone) {
        this.store = Objects.requireNonNull(store, "store");
        this.zone = Objects.requireNonNull(zone, "zone");
    }

    /** Whether a price can touch this drawing at all; a note or a circle cannot be. */
    public static boolean touchable(Drawing drawing) {
        return !parts(drawing).isEmpty();
    }

    private static List<String> parts(Drawing drawing) {
        int anchors = drawing.anchors().size();
        return switch (drawing.tool()) {
            case HorizontalLineTool.ID -> List.of("");
            case TrendLineTool.ID -> anchors == 2 ? List.of("") : List.of();
            case TrendChannelTool.ID -> anchors == 3 ? List.of(BASE, PARALLEL) : List.of();
            case RectangleTool.ID -> anchors == 2 ? List.of(TOP, BOTTOM) : List.of();
            case FibonacciRetracementTool.ID -> anchors == 2 ? FibonacciRetracementTool.levels(drawing).stream().map(level -> level.ratio().label()).toList() : List.of();
            default -> List.of();
        };
    }

    /** The lines of one drawing. */
    public static List<Line> of(DrawingScope chart, Drawing drawing) {
        return parts(drawing).stream().map(part -> new Line(chart, drawing, part)).toList();
    }

    /** The line somebody means who points at a drawing at this price. */
    public static Line nearest(List<Line> lines, BigDecimal price) {
        return lines.stream().min(Comparator.comparingDouble(line -> Math.abs(line.near() - price.doubleValue()))).orElseThrow();
    }

    /** Every line in the chart of this security, the newest first. */
    public List<Line> of(Listing listing) {
        if (listing == null) return List.of();
        DrawingScope chart = DrawingScope.of(listing);
        List<Line> lines = new ArrayList<>();
        for (Drawing drawing : store.load(chart).reversed()) lines.addAll(of(chart, drawing));
        return lines;
    }

    /** Empty when the user has deleted it. */
    Optional<Line> find(String reference) {
        String[] parts = reference.split("#", 3);
        int at = parts[0].lastIndexOf('@');
        if (parts.length < 2 || at <= 0) return Optional.empty();
        DrawingScope chart = new DrawingScope(parts[0].substring(0, at), parts[0].substring(at + 1));
        String part = parts.length < 3 ? "" : parts[2];
        return store.load(chart).stream().filter(drawing -> drawing.id().equals(parts[1])).findFirst()
                .filter(drawing -> parts(drawing).contains(part)).map(drawing -> new Line(chart, drawing, part));
    }

    /** As a list offers it, so that two trend lines can be told apart: "Trendlinie vom 12.02.", "Linie bei 98,00". */
    String label(Line line) {
        return line.drawing().tool().equals(HorizontalLineTool.ID) ? "Linie bei " + AlertText.price(BigDecimal.valueOf(line.height()))
                : capital(line.name()) + (line.level() ? "" : " vom " + DAY.format(line.from().atZone(zone)));
    }

    static String capital(String text) {
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
