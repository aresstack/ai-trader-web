package demo.ui.fx.assistant;

import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

/**
 * The details of an answer for reading: the plain Markdown the advisors are asked for, shown as headings,
 * paragraphs, lists and tables. Marks for bold, italics and code are taken off, since the text is one weight;
 * anything else stays as written.
 */
public final class AdvisorDetails {
    private AdvisorDetails() {
    }

    public static Node of(String markdown) {
        VBox box = new VBox(6);
        box.getStyleClass().add("advisor-details");
        List<String> lines = markdown == null ? List.of() : markdown.strip().lines().toList();
        StringBuilder paragraph = new StringBuilder();
        // What stands directly above a table names it on the whiteboard: a heading, or a short line.
        String above = "";
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).strip();
            boolean table = line.startsWith("|") && i + 1 < lines.size() && rule(lines.get(i + 1));
            if (line.isEmpty() || line.startsWith("#") || bullet(line) || table) flush(paragraph, box);
            if (line.isEmpty() || line.matches("-{3,}")) continue;
            if (line.startsWith("#")) {
                Label heading = text(line.replaceFirst("^#+\\s*", ""));
                heading.getStyleClass().add("advisor-details-heading");
                box.getChildren().add(heading);
                above = heading.getText();
            } else if (bullet(line)) {
                Label item = text("•  " + line.replaceFirst("^([-*+]|\\d+[.)])\\s+", ""));
                item.getStyleClass().add("advisor-details-item");
                box.getChildren().add(item);
            } else if (table) {
                List<String[]> rows = new ArrayList<>();
                rows.add(cells(line));
                i++; // the rule under the head
                while (i + 1 < lines.size() && lines.get(i + 1).strip().startsWith("|")) rows.add(cells(lines.get(++i)));
                box.getChildren().add(table(rows, above));
                above = "";
            } else {
                if (paragraph.length() > 0) paragraph.append(' ');
                paragraph.append(line);
                above = paragraph.length() <= 80 ? plain(paragraph.toString()) : "";
            }
        }
        flush(paragraph, box);
        return box;
    }

    private static void flush(StringBuilder paragraph, VBox box) {
        if (paragraph.length() == 0) return;
        box.getChildren().add(text(paragraph.toString()));
        paragraph.setLength(0);
    }

    private static boolean bullet(String line) {
        return line.matches("^([-*+]|\\d+[.)])\\s+.*");
    }

    private static boolean rule(String line) {
        return line.strip().matches("\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)*\\|?");
    }

    private static String[] cells(String line) {
        String row = line.strip();
        if (row.startsWith("|")) row = row.substring(1);
        if (row.endsWith("|")) row = row.substring(0, row.length() - 1);
        String[] cells = row.split("\\|", -1);
        for (int i = 0; i < cells.length; i++) cells[i] = cells[i].strip();
        return cells;
    }

    private static Node table(List<String[]> rows, String title) {
        GridPane grid = new GridPane();
        grid.getStyleClass().add("advisor-details-table");
        grid.setHgap(12);
        grid.setVgap(3);
        int columns = rows.stream().mapToInt(row -> row.length).max().orElse(0);
        for (int column = 0; column < columns; column++) {
            ColumnConstraints constraints = new ColumnConstraints();
            constraints.setHgrow(Priority.SOMETIMES);
            grid.getColumnConstraints().add(constraints);
        }
        for (int row = 0; row < rows.size(); row++) {
            for (int column = 0; column < rows.get(row).length; column++) {
                Label cell = text(rows.get(row)[column]);
                if (row == 0) cell.getStyleClass().add("advisor-details-head");
                grid.add(cell, column, row);
            }
        }
        grid.setPadding(new Insets(2, 0, 2, 0));
        // No column gets narrower than its longest word, so no word breaks in its middle; a table that then
        // does not fit is pushed sideways.
        for (int column = 0; column < columns; column++) {
            double widest = 0;
            for (String[] row : rows) {
                if (column >= row.length) continue;
                for (String word : plain(row[column]).split("\\s+")) widest = Math.max(widest, wordWidth(word));
            }
            grid.getColumnConstraints().get(column).setMinWidth(Math.ceil(widest));
        }
        // The table as a picture: the whiteboard opens and an advisor's model draws it, asked only on this click.
        demo.ui.fx.ui.IconButton sketch = new demo.ui.fx.ui.IconButton(demo.ui.fx.toolwindow.Icons.WHITEBOARD, "Auf dem Whiteboard anzeigen");
        sketch.getStyleClass().add("advisor-details-sketch");
        List<List<String>> words = rows.stream().map(row -> java.util.Arrays.stream(row).map(AdvisorDetails::plain).toList()).toList();
        sketch.setOnAction(event -> demo.ui.fx.whiteboard.WhiteboardDesk.sketch(title, words));
        javafx.scene.layout.StackPane framed = new javafx.scene.layout.StackPane(new Sideways(grid), sketch);
        javafx.scene.layout.StackPane.setAlignment(sketch, javafx.geometry.Pos.TOP_RIGHT);
        framed.setMinWidth(0);
        return framed;
    }

    /** The width of a word in the font of the table's head, which is the widest the table uses. */
    private static double wordWidth(String word) {
        javafx.scene.text.Text measure = new javafx.scene.text.Text(word);
        javafx.scene.text.Font font = javafx.scene.text.Font.getDefault();
        measure.setFont(javafx.scene.text.Font.font(font.getFamily(), javafx.scene.text.FontWeight.BOLD, font.getSize() + 1));
        return measure.getLayoutBounds().getWidth() + 2;
    }

    /** Shows its content at full width, and lets it be pushed sideways when it needs more than there is. */
    private static final class Sideways extends javafx.scene.layout.Region {
        private static final double BAR = 12;
        private final javafx.scene.layout.Region content;
        private final javafx.scene.control.ScrollPane scroll;

        Sideways(javafx.scene.layout.Region content) {
            this.content = content;
            scroll = new javafx.scene.control.ScrollPane(content);
            scroll.setFitToWidth(true);
            scroll.setVbarPolicy(javafx.scene.control.ScrollPane.ScrollBarPolicy.NEVER);
            scroll.getStyleClass().add("advisor-details-sideways");
            getChildren().add(scroll);
            setMinWidth(0);
        }

        @Override public javafx.geometry.Orientation getContentBias() {
            return javafx.geometry.Orientation.HORIZONTAL;
        }

        @Override protected double computePrefHeight(double width) {
            double needed = content.minWidth(-1);
            if (width < 0) width = needed;
            return content.prefHeight(Math.max(width, needed)) + (needed > width ? BAR : 0) + 2;
        }

        @Override protected double computeMinHeight(double width) {
            return computePrefHeight(width);
        }

        @Override protected void layoutChildren() {
            scroll.resizeRelocate(0, 0, getWidth(), getHeight());
        }
    }

    private static Label text(String marked) {
        Label label = new Label(plain(marked));
        label.setWrapText(true);
        return label;
    }

    private static String plain(String marked) {
        return marked.replaceAll("\\*\\*(.+?)\\*\\*", "$1").replaceAll("__(.+?)__", "$1")
                .replaceAll("(?<![*\\w])\\*(?!\\s)(.+?)(?<!\\s)\\*(?![*\\w])", "$1").replaceAll("`(.+?)`", "$1");
    }
}
