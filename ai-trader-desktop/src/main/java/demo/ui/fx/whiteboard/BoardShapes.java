package demo.ui.fx.whiteboard;

import com.aresstack.aitrader.application.whiteboard.BoardElement;
import com.aresstack.aitrader.application.whiteboard.SvgReader;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Ellipse;
import javafx.scene.shape.Line;
import javafx.scene.shape.Polygon;
import javafx.scene.shape.Polyline;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.SVGPath;
import javafx.scene.shape.Shape;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;
import javafx.scene.text.Font;
import javafx.scene.text.FontPosture;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.scene.transform.Affine;
import javafx.scene.transform.Rotate;
import javafx.scene.transform.Scale;
import javafx.scene.transform.Shear;
import javafx.scene.transform.Transform;
import javafx.scene.transform.Translate;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns a board element into the node that shows it. Only the plain SVG a board holds is understood, so there is
 * no browser and no SVG library behind the whiteboard: a rect is a rectangle, a path a path, text is text.
 *
 * <p>A colour an element does not name is the sheet's ink, which the theme sets (style classes
 * {@code board-ink-fill} and {@code board-ink-stroke}); so a drawing made for no theme in particular is readable
 * in both.</p>
 */
final class BoardShapes {
    private static final Pattern TRANSFORM = Pattern.compile("(matrix|translate|scale|rotate|skewX|skewY)\\s*\\(([^)]*)\\)");

    private BoardShapes() {
    }

    static Node node(BoardElement element) {
        Node node;
        try {
            node = switch (element.tag()) {
                case "rect" -> {
                    Rectangle rectangle = new Rectangle(n(element, "x"), n(element, "y"), n(element, "width"), n(element, "height"));
                    double rx = n(element, "rx"), ry = n(element, "ry");
                    if (rx > 0 && ry == 0) ry = rx;
                    if (ry > 0 && rx == 0) rx = ry;
                    rectangle.setArcWidth(2 * rx);
                    rectangle.setArcHeight(2 * ry);
                    yield paint(rectangle, element, true);
                }
                case "circle" -> paint(new Circle(n(element, "cx"), n(element, "cy"), n(element, "r")), element, true);
                case "ellipse" -> paint(new Ellipse(n(element, "cx"), n(element, "cy"), n(element, "rx"), n(element, "ry")), element, true);
                case "line" -> {
                    double[] points = {n(element, "x1"), n(element, "y1"), n(element, "x2"), n(element, "y2")};
                    Line line = new Line(points[0], points[1], points[2], points[3]);
                    yield arrows(paint(line, element, false), element, points);
                }
                case "polyline" -> {
                    double[] points = even(SvgReader.numbers(element.attribute("points")));
                    Polyline polyline = new Polyline(points);
                    yield arrows(paint(polyline, element, true), element, points);
                }
                case "polygon" -> paint(new Polygon(even(SvgReader.numbers(element.attribute("points")))), element, true);
                case "path" -> {
                    SVGPath path = new SVGPath();
                    path.setContent(element.attribute("d"));
                    yield arrows(paint(path, element, true), element, ends(element.attribute("d")));
                }
                case "text" -> text(element);
                default -> new Group();
            };
        } catch (RuntimeException unreadable) {
            // One element that cannot be drawn does not take the board with it.
            node = new Group();
        }
        String opacity = element.attribute("opacity");
        if (!opacity.isEmpty()) node.setOpacity(fraction(opacity));
        node.getTransforms().setAll(transforms(element.attribute("transform")));
        node.setUserData(element.id());
        return node;
    }

    /** Colours and line style; {@code fills} is false for what has no inside. */
    private static Shape paint(Shape shape, BoardElement element, boolean fills) {
        String fill = element.attribute("fill");
        if (!fills || fill.equalsIgnoreCase("none") || fill.equalsIgnoreCase("transparent")) {
            shape.setFill(null);
        } else {
            Color colour = colour(fill, element.attribute("fill-opacity"));
            if (colour == null) ink(shape, "board-ink-fill", element.attribute("fill-opacity"));
            else shape.setFill(colour);
        }
        String stroke = element.attribute("stroke");
        boolean line = !fills || shape.getFill() == null && !shape.getStyleClass().contains("board-ink-fill") && stroke.isEmpty();
        if (stroke.equalsIgnoreCase("none") || stroke.isEmpty() && !line) {
            shape.setStroke(null);
        } else {
            Color colour = colour(stroke, element.attribute("stroke-opacity"));
            if (colour == null) ink(shape, "board-ink-stroke", element.attribute("stroke-opacity"));
            else shape.setStroke(colour);
        }
        String width = element.attribute("stroke-width");
        shape.setStrokeWidth(width.isEmpty() ? 1 : Math.max(0, SvgReader.length(width, 0)));
        for (double dash : SvgReader.numbers(element.attribute("stroke-dasharray"))) {
            if (dash >= 0) shape.getStrokeDashArray().add(dash);
        }
        switch (element.attribute("stroke-linecap").toLowerCase(Locale.ROOT)) {
            case "round" -> shape.setStrokeLineCap(StrokeLineCap.ROUND);
            case "square" -> shape.setStrokeLineCap(StrokeLineCap.SQUARE);
            default -> shape.setStrokeLineCap(StrokeLineCap.BUTT);
        }
        switch (element.attribute("stroke-linejoin").toLowerCase(Locale.ROOT)) {
            case "round" -> shape.setStrokeLineJoin(StrokeLineJoin.ROUND);
            case "bevel" -> shape.setStrokeLineJoin(StrokeLineJoin.BEVEL);
            default -> shape.setStrokeLineJoin(StrokeLineJoin.MITER);
        }
        return shape;
    }

    /** The sheet's ink comes from the style sheet, so it changes with the theme; a share of it is an opacity. */
    private static void ink(Shape shape, String styleClass, String opacity) {
        shape.getStyleClass().add(styleClass);
        double share = fraction(opacity);
        if (share < 0.999) {
            // One ink class per shape side is all CSS can colour; a faded ink is the whole shape faded.
            shape.setOpacity(shape.getOpacity() * share);
        }
    }

    /** Null for the sheet's ink: no colour named, currentColor, or a name JavaFX does not know. */
    private static Color colour(String name, String opacity) {
        String text = name.strip();
        if (text.isEmpty() || text.equalsIgnoreCase("currentColor") || text.equalsIgnoreCase("inherit")) return null;
        try {
            Color colour = Color.web(text);
            return Color.color(colour.getRed(), colour.getGreen(), colour.getBlue(), colour.getOpacity() * fraction(opacity));
        } catch (RuntimeException unknown) {
            return null;
        }
    }

    private static Node text(BoardElement element) {
        double size = element.attribute("font-size").isEmpty() ? 16 : Math.max(1, SvgReader.length(element.attribute("font-size"), 0));
        String weight = element.attribute("font-weight").toLowerCase(Locale.ROOT);
        boolean bold = weight.equals("bold") || weight.equals("bolder") || weight.matches("[6-9]00");
        boolean italic = element.attribute("font-style").equalsIgnoreCase("italic");
        String family = element.attribute("font-family").toLowerCase(Locale.ROOT);
        String face = family.contains("mono") || family.contains("courier") ? "Monospaced"
                : family.contains("serif") && !family.contains("sans") ? "Serif" : Font.getDefault().getFamily();
        Font font = Font.font(face, bold ? FontWeight.BOLD : FontWeight.NORMAL, italic ? FontPosture.ITALIC : FontPosture.REGULAR, size);
        double x = n(element, "x"), y = n(element, "y");
        switch (element.attribute("dominant-baseline").toLowerCase(Locale.ROOT)) {
            case "middle", "central" -> y += size * 0.35;
            case "hanging", "text-before-edge" -> y += size * 0.8;
            default -> { }
        }
        String anchor = element.attribute("text-anchor").toLowerCase(Locale.ROOT);
        Group lines = new Group();
        int index = 0;
        for (String words : element.text().lines().toList()) {
            Text line = new Text(words);
            line.setFont(font);
            paint(line, element.with("stroke", element.attribute("stroke").isEmpty() ? "none" : element.attribute("stroke")), true);
            double width = line.getLayoutBounds().getWidth();
            line.setX(anchor.equals("middle") ? x - width / 2 : anchor.equals("end") ? x - width : x);
            line.setY(y + index++ * size * 1.2);
            lines.getChildren().add(line);
        }
        return lines;
    }

    /** Adds the arrow heads an element asks for; {@code points} are its corners, or its first and last two. */
    private static Node arrows(Shape shape, BoardElement element, double[] points) {
        boolean end = !element.attribute("marker-end").isEmpty();
        boolean start = !element.attribute("marker-start").isEmpty();
        if (!end && !start || points.length < 4) return shape;
        Group group = new Group(shape);
        int last = points.length;
        if (end) group.getChildren().add(head(shape, points[last - 4], points[last - 3], points[last - 2], points[last - 1]));
        if (start) group.getChildren().add(head(shape, points[2], points[3], points[0], points[1]));
        return group;
    }

    private static Node head(Shape line, double fromX, double fromY, double tipX, double tipY) {
        double length = Math.hypot(tipX - fromX, tipY - fromY);
        if (length < 1e-6) return new Group();
        double ux = (tipX - fromX) / length, uy = (tipY - fromY) / length;
        double size = 8 + 3.2 * line.getStrokeWidth();
        // The tip reaches a little past the line's end, so the line's blunt end hides in the head.
        double px = tipX + ux * line.getStrokeWidth(), py = tipY + uy * line.getStrokeWidth();
        double bx = px - ux * size, by = py - uy * size;
        Polygon head = new Polygon(px, py, bx - uy * size * 0.45, by + ux * size * 0.45, bx + uy * size * 0.45, by - ux * size * 0.45);
        if (line.getStyleClass().contains("board-ink-stroke")) head.getStyleClass().add("board-ink-fill");
        else head.setFill(line.getStroke());
        head.setStroke(null);
        head.setOpacity(line.getOpacity());
        return head;
    }

    /**
     * The first two and the last two points of a path, for its arrow heads. Only a path written in absolute
     * coordinates without arcs and closing says them plainly; any other gets no head.
     */
    private static double[] ends(String d) {
        if (!d.matches("[MLCQST0-9eE\\s,.+-]*")) return new double[0];
        double[] numbers = even(SvgReader.numbers(d));
        if (numbers.length < 4) return new double[0];
        int last = numbers.length;
        return new double[]{numbers[0], numbers[1], numbers[2], numbers[3], numbers[last - 4], numbers[last - 3], numbers[last - 2], numbers[last - 1]};
    }

    static List<Transform> transforms(String text) {
        List<Transform> result = new ArrayList<>();
        Matcher matcher = TRANSFORM.matcher(text);
        while (matcher.find()) {
            double[] v = SvgReader.numbers(matcher.group(2));
            switch (matcher.group(1)) {
                case "translate" -> {
                    if (v.length >= 1) result.add(new Translate(v[0], v.length > 1 ? v[1] : 0));
                }
                case "scale" -> {
                    if (v.length >= 1) result.add(new Scale(v[0], v.length > 1 ? v[1] : v[0]));
                }
                case "rotate" -> {
                    if (v.length >= 3) result.add(new Rotate(v[0], v[1], v[2]));
                    else if (v.length >= 1) result.add(new Rotate(v[0], 0, 0));
                }
                case "skewX" -> {
                    if (v.length >= 1) result.add(new Shear(Math.tan(Math.toRadians(v[0])), 0));
                }
                case "skewY" -> {
                    if (v.length >= 1) result.add(new Shear(0, Math.tan(Math.toRadians(v[0]))));
                }
                case "matrix" -> {
                    if (v.length >= 6) result.add(new Affine(v[0], v[2], v[4], v[1], v[3], v[5]));
                }
                default -> { }
            }
        }
        return result;
    }

    private static double[] even(double[] numbers) {
        return numbers.length % 2 == 0 ? numbers : java.util.Arrays.copyOf(numbers, numbers.length - 1);
    }

    private static double n(BoardElement element, String name) {
        return SvgReader.length(element.attribute(name), 0);
    }

    private static double fraction(String value) {
        if (value == null || value.isBlank()) return 1;
        try {
            return Math.max(0, Math.min(1, value.endsWith("%") ? Double.parseDouble(value.substring(0, value.length() - 1)) / 100
                    : Double.parseDouble(value)));
        } catch (NumberFormatException notANumber) {
            return 1;
        }
    }
}
