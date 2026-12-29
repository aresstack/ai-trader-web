package com.aresstack.aitrader.application.whiteboard;

import java.util.ArrayList;
import java.util.List;

/**
 * A table as a picture for the whiteboard. Two ways lead there: a model is asked for a drawing
 * ({@link #request}), or, where no model is at hand or its answer cannot be drawn, the table is laid out here
 * as a slide ({@link #svg}). Both show the table's own words and figures and nothing else.
 */
public final class TableSketch {
    /** One hue per column, readable as a tint on a light and on a dark sheet. */
    private static final String[] HUES = {"#528bdb", "#35a67c", "#d9605f", "#d99a3c", "#8e6fd1", "#3aa6b8"};
    private static final double MARGIN = 60, GAP = 14, PAD = 18;

    private TableSketch() {
    }

    /** What a model is told when it shall turn a table into a drawing; it answers with SVG and nothing else. */
    public static String brief() {
        return "Du zeichnest Schaubilder für ein Whiteboard, wie eine gute Folie in einer Präsentation. Du antwortest "
                + "ausschließlich mit einem SVG-Dokument, ohne Erklärung davor oder danach und ohne Markdown. "
                + "Das Dokument beginnt mit <svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 " + (int) Whiteboard.WIDTH + " "
                + (int) Whiteboard.HEIGHT + "\">. Erlaubt sind nur rect, circle, ellipse, line, polyline, polygon, path, text (mit "
                + "tspan x und dy für weitere Zeilen) und g mit transform; keine Bilder, Skripte, style-Elemente, Verläufe, "
                + "defs oder Links. marker-end=\"arrow\" an einer Linie zeichnet eine Pfeilspitze. Lass fill und stroke weg oder "
                + "schreib currentColor für die Tintenfarbe der Fläche, die hell wie dunkel lesbar ist; farbige Flächen "
                + "bekommen fill-opacity um 0.2, damit die Tintenfarbe darauf lesbar bleibt. Text bricht nicht von selbst um: "
                + "kurze Zeilen, font-size mindestens 22, nichts über den Rand der Fläche. Gib jedem Element eine id.";
    }

    /** The task for one table: show it as a picture and add nothing to it. */
    public static String request(String title, List<List<String>> rows) {
        StringBuilder table = new StringBuilder();
        for (List<String> row : rows) table.append("| ").append(String.join(" | ", row)).append(" |\n");
        return "Mach aus dieser Tabelle ein Schaubild, das den Zusammenhang auf einen Blick zeigt (zum Beispiel "
                + "Gegenüberstellung, Waage, Ablauf oder Balken, je nachdem, was die Tabelle sagt). Übernimm alle Aussagen "
                + "und Zahlen unverändert und vollständig aus der Tabelle. Erfinde nichts dazu: keine weiteren Zahlen, "
                + "Wertungen oder Beispiele."
                + (title == null || title.isBlank() ? "" : "\nÜberschrift: " + title.strip())
                + "\nDie erste Zeile sind die Spaltenköpfe.\n" + table;
    }

    /**
     * The table laid out as a slide: the heads as coloured labels, every cell a box in its column's hue, the
     * first column as the row's name. The type shrinks until everything fits on the sheet.
     */
    public static String svg(String title, List<List<String>> rows) {
        int columns = rows.stream().mapToInt(List::size).max().orElse(0);
        if (columns == 0) throw new IllegalArgumentException("Die Tabelle ist leer.");
        boolean titled = title != null && !title.isBlank();
        double top = titled ? 120 : MARGIN;
        // The first column names the rows and needs less room than the statements beside it.
        double[] share = new double[columns];
        double shares = 0;
        for (int column = 0; column < columns; column++) {
            int longest = 1, word = 1;
            for (List<String> row : rows) {
                if (column >= row.size()) continue;
                longest = Math.max(longest, row.get(column).length());
                for (String piece : row.get(column).split("\\s+")) word = Math.max(word, piece.length());
            }
            // Never narrower than its longest word, which cannot be broken, with room for bold type.
            share[column] = Math.max(Math.max(8, word * 1.7), Math.min(40, longest));
            shares += share[column];
        }
        double usable = Whiteboard.WIDTH - 2 * MARGIN - GAP * (columns - 1);
        double[] width = new double[columns];
        double[] left = new double[columns];
        double x = MARGIN;
        for (int column = 0; column < columns; column++) {
            width[column] = usable * share[column] / shares;
            left[column] = x;
            x += width[column] + GAP;
        }
        for (double size = 38; ; size -= 2) {
            double line = size * 1.25;
            List<List<List<String>>> wrapped = new ArrayList<>();
            double[] heights = new double[rows.size()];
            double total = 0;
            boolean fits = true;
            for (int row = 0; row < rows.size(); row++) {
                List<List<String>> cells = new ArrayList<>();
                int most = 1;
                for (int column = 0; column < columns; column++) {
                    String cell = column < rows.get(row).size() ? rows.get(row).get(column) : "";
                    boolean strong = row == 0 || column == 0;
                    List<String> lines = wrap(cell, (int) Math.max(4, (width[column] - 2 * PAD) / (size * (strong ? 0.66 : 0.56))));
                    // A word wider than its column would run into the next one; a smaller type is tried instead.
                    for (String piece : lines) fits &= piece.length() * size * (strong ? 0.66 : 0.56) <= width[column] - PAD || size <= 12;
                    cells.add(lines);
                    most = Math.max(most, lines.size());
                }
                wrapped.add(cells);
                heights[row] = most * line + 2 * PAD * 0.7;
                total += heights[row] + GAP;
            }
            if ((!fits || top + total > Whiteboard.HEIGHT - MARGIN / 2) && size > 12) continue;
            StringBuilder svg = new StringBuilder("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 ")
                    .append((int) Whiteboard.WIDTH).append(' ').append((int) Whiteboard.HEIGHT).append("\">\n");
            if (titled) {
                svg.append("<text id=\"titel\" x=\"").append(MARGIN).append("\" y=\"78\" font-size=\"40\" font-weight=\"bold\">")
                        .append(escape(title.strip())).append("</text>\n");
            }
            double y = top;
            for (int row = 0; row < rows.size(); row++) {
                for (int column = 0; column < columns; column++) {
                    List<String> lines = wrapped.get(row).get(column);
                    if (lines.isEmpty() && row > 0) continue;
                    String hue = HUES[column % HUES.length];
                    boolean head = row == 0;
                    boolean strong = head || column == 0;
                    String id = "z" + row + "s" + column;
                    svg.append("<rect id=\"").append(id).append("\" x=\"").append(n(left[column])).append("\" y=\"").append(n(y))
                            .append("\" width=\"").append(n(width[column])).append("\" height=\"").append(n(heights[row]))
                            .append("\" rx=\"10\" fill=\"").append(hue).append("\" fill-opacity=\"").append(head ? "0.55" : column == 0 ? "0.10" : "0.20")
                            .append("\" stroke=\"").append(hue).append("\" stroke-opacity=\"").append(head ? "0.9" : "0.45").append("\"/>\n");
                    if (lines.isEmpty()) continue;
                    double textX = left[column] + PAD;
                    double firstLine = y + (heights[row] - lines.size() * line) / 2 + size * 0.95;
                    svg.append("<text id=\"").append(id).append("t\" x=\"").append(n(textX)).append("\" y=\"").append(n(firstLine))
                            .append("\" font-size=\"").append(n(size)).append('"').append(strong ? " font-weight=\"bold\"" : "").append('>');
                    for (int i = 0; i < lines.size(); i++) {
                        svg.append("<tspan x=\"").append(n(textX)).append("\" dy=\"").append(i == 0 ? "0" : "1.25em").append("\">")
                                .append(escape(lines.get(i))).append("</tspan>");
                    }
                    svg.append("</text>\n");
                }
                y += heights[row] + GAP;
            }
            return svg.append("</svg>\n").toString();
        }
    }

    /** Breaks a cell into lines of at most so many characters, at blanks; a longer word stands alone. */
    static List<String> wrap(String cell, int most) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : cell.strip().split("\\s+")) {
            if (word.isEmpty()) continue;
            if (line.length() > 0 && line.length() + 1 + word.length() > most) {
                lines.add(line.toString());
                line.setLength(0);
            }
            if (line.length() > 0) line.append(' ');
            line.append(word);
        }
        if (line.length() > 0) lines.add(line.toString());
        return lines;
    }

    private static String n(double value) {
        return BoardElement.number(value);
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
