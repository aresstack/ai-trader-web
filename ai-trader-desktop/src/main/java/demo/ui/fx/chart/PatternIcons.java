package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.pattern.PatternKind;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.shape.SVGPath;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The drawn symbol of a pattern, one SVG file per {@link PatternKind}: {@code patterns/<id>.svg}
 * next to this class. A pattern without a file has no icon; the chart then draws its own simple
 * shape.
 *
 * <p>The files are kept simple on purpose, so no SVG library is needed: view box 0 0 24 24, only
 * {@code path} elements, and the attributes {@code fill}, {@code stroke}, {@code stroke-width},
 * {@code stroke-linecap} and {@code stroke-linejoin} on a path or on the root element. A paint is
 * {@code none}, {@code currentColor} (the direction colour of the match) or a fixed
 * {@code #rrggbb}. Groups, transforms, styles and other shapes are not read.
 */
public final class PatternIcons {
    private static final double BOX = 24;
    private static final Pattern ROOT = Pattern.compile("<svg\\b([^>]*)>", Pattern.CASE_INSENSITIVE);
    private static final Pattern PATH = Pattern.compile("<path\\b([^>]*?)/?>", Pattern.CASE_INSENSITIVE);
    private static final Map<PatternKind, Optional<Icon>> CACHE = new ConcurrentHashMap<>();

    private PatternIcons() {
    }

    /** One path of an icon; a null paint follows the direction colour, {@code Color.TRANSPARENT} is none. */
    record Part(String data, Color fill, Color stroke, double width, boolean round) {
    }

    /** A parsed icon. */
    public record Icon(List<Part> parts) {
        /** Draw into the square at x, y; {@code current} stands in for currentColor. */
        public void draw(GraphicsContext graphics, double x, double y, double size, Color current) {
            graphics.save();
            graphics.translate(x, y);
            graphics.scale(size / BOX, size / BOX);
            graphics.setLineDashes((double[]) null);
            for (Part part : parts) {
                graphics.beginPath();
                graphics.appendSVGPath(part.data());
                Color fill = part.fill() == null ? current : part.fill();
                if (fill.getOpacity() > 0) {
                    graphics.setFill(fill);
                    graphics.fill();
                }
                Color stroke = part.stroke() == null ? current : part.stroke();
                if (stroke.getOpacity() > 0 && part.width() > 0) {
                    graphics.setStroke(stroke);
                    graphics.setLineWidth(part.width());
                    graphics.setLineCap(part.round() ? StrokeLineCap.ROUND : StrokeLineCap.BUTT);
                    graphics.setLineJoin(part.round() ? StrokeLineJoin.ROUND : StrokeLineJoin.MITER);
                    graphics.stroke();
                }
            }
            graphics.restore();
        }

        /** The icon as a node of the given size, for lists. */
        public Node node(double size, Color current) {
            Group group = new Group();
            for (Part part : parts) {
                SVGPath path = new SVGPath();
                path.setContent(part.data());
                path.setFill(part.fill() == null ? current : part.fill());
                path.setStroke(part.stroke() == null ? current : part.stroke());
                path.setStrokeWidth(part.width());
                if (part.round()) {
                    path.setStrokeLineCap(StrokeLineCap.ROUND);
                    path.setStrokeLineJoin(StrokeLineJoin.ROUND);
                }
                group.getChildren().add(path);
            }
            // A fixed square whatever the paths cover, so rows line up.
            javafx.scene.shape.Rectangle box = new javafx.scene.shape.Rectangle(BOX, BOX, Color.TRANSPARENT);
            group.getChildren().add(0, box);
            group.setScaleX(size / BOX);
            group.setScaleY(size / BOX);
            return new Group(group);
        }
    }

    /** The icon of a pattern, if a file for it is there and readable. */
    public static Optional<Icon> of(PatternKind kind) {
        return CACHE.computeIfAbsent(kind, PatternIcons::load);
    }

    private static Optional<Icon> load(PatternKind kind) {
        try (InputStream in = PatternIcons.class.getResourceAsStream("patterns/" + kind.id() + ".svg")) {
            if (in == null) return Optional.empty();
            return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException failure) {
            System.getLogger("demo.ui.fx.chart.patterns").log(System.Logger.Level.WARNING, "Pattern icon unreadable: " + kind.id(), failure);
            return Optional.empty();
        }
    }

    /** Read the paths of an SVG text; empty when it has none. */
    static Optional<Icon> parse(String svg) {
        Matcher root = ROOT.matcher(svg);
        String defaults = root.find() ? root.group(1) : "";
        List<Part> parts = new ArrayList<>();
        Matcher path = PATH.matcher(svg);
        while (path.find()) {
            String attributes = path.group(1);
            String data = attribute(attributes, "d");
            if (data == null || data.isBlank()) continue;
            // SVG fills black and strokes nothing unless told otherwise; black here means the direction colour.
            Color fill = paint(first(attribute(attributes, "fill"), attribute(defaults, "fill")), null);
            Color stroke = paint(first(attribute(attributes, "stroke"), attribute(defaults, "stroke")), Color.TRANSPARENT);
            String width = first(attribute(attributes, "stroke-width"), attribute(defaults, "stroke-width"));
            String cap = first(attribute(attributes, "stroke-linecap"), attribute(defaults, "stroke-linecap"));
            String join = first(attribute(attributes, "stroke-linejoin"), attribute(defaults, "stroke-linejoin"));
            double lineWidth;
            try {
                lineWidth = width == null ? 1 : Double.parseDouble(width.replace("px", "").trim());
            } catch (NumberFormatException invalid) {
                lineWidth = 1;
            }
            parts.add(new Part(data, fill, stroke, lineWidth, "round".equalsIgnoreCase(cap) || "round".equalsIgnoreCase(join)));
        }
        return parts.isEmpty() ? Optional.empty() : Optional.of(new Icon(List.copyOf(parts)));
    }

    private static String first(String a, String b) {
        return a != null ? a : b;
    }

    private static String attribute(String attributes, String name) {
        Matcher matcher = Pattern.compile("(?<![\\w-])" + name + "\\s*=\\s*(\"([^\"]*)\"|'([^']*)')").matcher(attributes);
        if (!matcher.find()) return null;
        return matcher.group(2) != null ? matcher.group(2) : matcher.group(3);
    }

    private static Color paint(String value, Color missing) {
        if (value == null) return missing;
        String text = value.trim();
        if (text.equalsIgnoreCase("none") || text.equalsIgnoreCase("transparent")) return Color.TRANSPARENT;
        if (text.equalsIgnoreCase("currentColor")) return null;
        try {
            return Color.web(text);
        } catch (RuntimeException unknown) {
            return null;
        }
    }
}
