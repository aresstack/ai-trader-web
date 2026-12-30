package demo.ui.fx.chart;

import javafx.geometry.VPos;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;

import java.util.ArrayList;
import java.util.List;

/**
 * A few lines of text in a small box beside the mouse, painted like the chart itself so that it follows without delay.
 * The lines are broken once, when the box is built.
 */
final class HoverCard {
    private static final double WIDEST = 320, PADDING = 8, GAP = 7;
    private static final Font HEADING = Font.font("System", FontWeight.BOLD, 12);
    private static final Font PLAIN = CandleChart.LABEL;
    /** So many lines of one text; the rest ends in dots. */
    private static final int MOST = 5;

    private enum Role { SMALL, HEADING, PLAIN, UP, DOWN }

    private record Line(String text, Role role, double top) {
    }

    private final List<Line> lines = new ArrayList<>();
    private double width;
    private double height = PADDING;
    private boolean gap;
    /** Where it was painted last: left, top, right, bottom. */
    private double[] box;

    void small(String text) {
        add(text, Role.SMALL);
    }

    void heading(String text) {
        add(text, Role.HEADING);
    }

    void plain(String text) {
        add(text, Role.PLAIN);
    }

    /** A sentence about a price move, in the colour of its direction. */
    void move(String text, double percent) {
        add(text, percent > 0 ? Role.UP : percent < 0 ? Role.DOWN : Role.PLAIN);
    }

    /** Room before the next line, if one follows. */
    void gap() {
        gap = true;
    }

    private void add(String text, Role role) {
        if (text == null || text.isBlank()) return;
        if (gap && !lines.isEmpty()) height += GAP;
        gap = false;
        Font font = role == Role.HEADING ? HEADING : PLAIN;
        double step = role == Role.HEADING ? 16 : 15;
        for (String line : broken(text.strip(), font)) {
            lines.add(new Line(line, role, height));
            width = Math.max(width, width(line, font));
            height += step;
        }
    }

    /** What it says, line by line as it is painted. */
    List<String> text() {
        return lines.stream().map(Line::text).toList();
    }

    /** Broken at its blanks; a word that is wider than the box is cut. */
    private static List<String> broken(String text, Font font) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        String[] words = text.split("\\s+");
        for (int i = 0; i < words.length; i++) {
            String longer = line.isEmpty() ? words[i] : line + " " + words[i];
            if (line.isEmpty() || width(longer, font) <= WIDEST) {
                line.setLength(0);
                line.append(longer);
                continue;
            }
            if (lines.size() == MOST - 1) {
                line.append(' ').append(words[i]);
                break;
            }
            lines.add(line.toString());
            line.setLength(0);
            line.append(words[i]);
        }
        String last = line.toString();
        if (width(last, font) > WIDEST) {
            int length = last.length();
            while (length > 1 && width(last.substring(0, length).strip() + "…", font) > WIDEST) length--;
            last = last.substring(0, length).strip() + "…";
        }
        lines.add(last);
        return lines;
    }

    private static double width(String text, Font font) {
        Text measure = new Text(text);
        measure.setFont(font);
        return measure.getLayoutBounds().getWidth();
    }

    double[] box() {
        return box;
    }

    /** With its lower edge at {@code bottom} where there is room, centred at {@code x}, always inside the plot. */
    void draw(GraphicsContext graphics, ChartPlot plot, double x, double bottom) {
        if (lines.isEmpty()) return;
        double whole = width + 2 * PADDING;
        double tall = height + PADDING - 2;
        double left = Math.max(plot.left(), Math.min(plot.right() - whole, x - whole / 2));
        double top = Math.max(2, bottom - tall);
        box = new double[] {left, top, left + whole, top + tall};
        ChartColours colours = plot.colours();
        graphics.setFill(colours.box());
        graphics.fillRoundRect(left, top, whole, tall, 6, 6);
        graphics.setStroke(colours.axis());
        graphics.setLineWidth(1);
        graphics.strokeRoundRect(left + 0.5, top + 0.5, whole - 1, tall - 1, 6, 6);
        graphics.setTextBaseline(VPos.TOP);
        for (Line line : lines) {
            graphics.setFont(line.role() == Role.HEADING ? HEADING : PLAIN);
            graphics.setFill(ink(line.role(), colours));
            graphics.fillText(line.text(), left + PADDING, top + line.top() - 1);
        }
        graphics.setTextBaseline(VPos.BASELINE);
    }

    private static Color ink(Role role, ChartColours colours) {
        return switch (role) {
            case SMALL -> colours.text().interpolate(colours.box(), 0.3);
            case HEADING, PLAIN -> colours.text();
            case UP -> colours.up();
            case DOWN -> colours.down();
        };
    }
}
