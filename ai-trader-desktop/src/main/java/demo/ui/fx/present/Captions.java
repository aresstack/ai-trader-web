package demo.ui.fx.present;

import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.Spinner;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.TitledPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * What a form calls a control: the words the user reads beside or above it, e.g. "Kursziel" before a field or
 * "Lernzeitraum bis" for the second of two dates in one row. So an advisor names a field as the user sees it, and
 * no window has to give its controls names a second time.
 *
 * <p>Read from where the labels stand: in a row the nearest label before the control, in a form grid the label of
 * its row, in a column the label right above it.</p>
 */
final class Captions {
    /** Longer labels explain; they do not name. */
    private static final int LONGEST = 48;
    /** Deeper than this a control has nothing to do with the label any more. */
    private static final int MOST_LEVELS = 4;
    /** Words that join a control to the caption before them instead of naming it. */
    private static final Set<String> JOINING = Set.of("in", "bis", "von", "zu", "ab", "und", "oder", "–", "-", "höchstens",
            "mindestens", "×", "x", "/", "auf", "je", "mit", "um", "am", "nach");

    /** What a figure is measured in is not part of a name: "Basispreis bis" and not "Basispreis bis EUR". */
    private static final Set<String> MEASURES = Set.of("%", "€", "EUR", "USD", "$", "CHF", "GBP");

    /** A caption and the label nodes it was read from, so that their words are not listed a second time. */
    record Caption(String text, List<Node> labels) {
    }

    private Captions() {
    }

    /** The caption of a control as it stands on screen, or null when none names it. */
    static Caption of(Node control) {
        Node child = control;
        String joined = "";
        List<Node> used = new ArrayList<>();
        for (int level = 0; level < MOST_LEVELS; level++) {
            Parent parent = child.getParent();
            if (parent == null || parent instanceof ScrollPane || parent instanceof SplitPane || parent instanceof TabPane
                    || parent instanceof TitledPane) return null;
            Found found = parent instanceof GridPane grid ? inGrid(grid, child)
                    : parent instanceof HBox || parent instanceof FlowPane flow && flow.getOrientation() == Orientation.HORIZONTAL
                    ? inRow(parent, child)
                    : parent instanceof VBox ? above(parent, child) : new Found(null, false);
            if (found.label() != null) {
                String text = clean(found.label().getText());
                used.add(found.label());
                boolean joins = joins(text);
                String unit = joins ? unitAfter(parent, child, used) : "";
                // "Basispreis [ ] – [ ]": the dash of a range is read as the word it stands for.
                String word = text.equals("–") || text.equals("-") ? "bis" : text;
                joined = (word + " " + joined + (unit.isEmpty() ? "" : " " + unit)).strip().replaceAll("\\s+", " ");
                if (!joins) return new Caption(joined, used);
                // "bis" alone names nothing: the caption of the field before it in the row goes before it, or that of the whole row.
                Label shared = before(parent, found.label());
                if (shared != null) return new Caption(clean(shared.getText()) + " " + joined, used);
                child = parent;
                continue;
            }
            // Another control stands before this one without a label between: the row's caption is that one's.
            if (found.blocked() && joined.isEmpty()) return null;
            child = parent;
        }
        return joined.isEmpty() ? null : new Caption(joined, used);
    }

    /** @param blocked another control stands between the wanted one and any label */
    private record Found(Label label, boolean blocked) {
    }

    private static boolean joins(String text) {
        return JOINING.contains(text.toLowerCase(Locale.ROOT));
    }

    /** The nearest label before another one in the same row that names something by itself; null when there is none. */
    private static Label before(Parent row, Label label) {
        Label nearest = null;
        if (row instanceof GridPane grid) {
            int at = -1;
            for (Node other : grid.getChildren()) {
                int column = index(GridPane.getColumnIndex(other));
                if (!(other instanceof Label candidate) || index(GridPane.getRowIndex(other)) != index(GridPane.getRowIndex(label))
                        || column >= index(GridPane.getColumnIndex(label)) || column <= at || !namesByItself(candidate)) continue;
                nearest = candidate;
                at = column;
            }
        } else if (row instanceof HBox || row instanceof FlowPane) {
            for (Node other : row.getChildrenUnmodifiable()) {
                if (other == label) break;
                if (other instanceof Label candidate && namesByItself(candidate)) nearest = candidate;
            }
        }
        return nearest;
    }

    private static boolean namesByItself(Label label) {
        return label.isVisible() && names(label) && !joins(clean(label.getText()));
    }

    private static Found inRow(Parent row, Node child) {
        List<Node> siblings = row.getChildrenUnmodifiable();
        for (int i = siblings.indexOf(child) - 1; i >= 0; i--) {
            Node before = siblings.get(i);
            if (!before.isVisible()) continue;
            if (before instanceof Label label && names(label)) return new Found(label, false);
            if (before instanceof Label) continue;
            if (holdsControl(before)) return new Found(null, true);
        }
        return new Found(null, false);
    }

    private static Found inGrid(GridPane grid, Node child) {
        int row = index(GridPane.getRowIndex(child));
        int column = index(GridPane.getColumnIndex(child));
        Label nearest = null;
        int nearestAt = -1;
        int controlAt = -1;
        Label header = null;
        int headerAt = -1;
        for (Node other : grid.getChildren()) {
            if (other == child || !other.isVisible()) continue;
            int otherRow = index(GridPane.getRowIndex(other));
            int otherColumn = index(GridPane.getColumnIndex(other));
            if (otherRow == row && otherColumn < column) {
                if (other instanceof Label label && names(label)) {
                    if (otherColumn > nearestAt) {
                        nearest = label;
                        nearestAt = otherColumn;
                    }
                } else if (holdsControl(other)) controlAt = Math.max(controlAt, otherColumn);
            } else if (otherColumn == column && otherRow < row && other instanceof Label label && names(label) && otherRow > headerAt) {
                header = label;
                headerAt = otherRow;
            }
        }
        if (nearest != null && nearestAt > controlAt) return new Found(nearest, false);
        // No label before it in its row: a table-like form has the names in the row above.
        if (header != null && headerAt == row - 1) return new Found(header, false);
        return nearest != null ? new Found(null, true) : new Found(null, controlAt >= 0);
    }

    private static Found above(Parent column, Node child) {
        List<Node> siblings = column.getChildrenUnmodifiable();
        for (int i = siblings.indexOf(child) - 1; i >= 0; i--) {
            Node before = siblings.get(i);
            if (!before.isVisible()) continue;
            if (before instanceof Label label && names(label)) return new Found(label, false);
            return new Found(null, holdsControl(before));
        }
        return new Found(null, false);
    }

    /** The label right behind a control when it belongs to it, e.g. "Tagen", and not to the control after it. */
    private static String unitAfter(Parent row, Node child, List<Node> used) {
        if (!(row instanceof HBox) && !(row instanceof FlowPane)) return "";
        List<Node> siblings = row.getChildrenUnmodifiable();
        int at = siblings.indexOf(child);
        if (at + 1 >= siblings.size() || !(siblings.get(at + 1) instanceof Label label) || !label.isVisible()) return "";
        if (at + 2 < siblings.size() && holdsControl(siblings.get(at + 2))) return "";
        String text = clean(label.getText());
        if (text.isEmpty() || text.length() > LONGEST || MEASURES.contains(text)) return "";
        used.add(label);
        return text;
    }

    /** Whether a label can be the name of something: short words, not a figure, a sentence or an icon. */
    private static boolean names(Label label) {
        String text = clean(label.getText());
        if (text.isEmpty() || text.length() > LONGEST || Character.isDigit(text.charAt(0))) return false;
        if (joins(text)) return true;
        return text.codePoints().filter(Character::isLetter).count() >= 2 && !text.endsWith(".");
    }

    private static boolean holdsControl(Node node) {
        if (!node.isVisible()) return false;
        if (node instanceof TextInputControl || node instanceof ComboBoxBase || node instanceof ChoiceBox || node instanceof Spinner
                || node instanceof Slider || node instanceof ButtonBase || node instanceof demo.ui.fx.ui.ToggleSwitch) return true;
        if (node instanceof Labeled) return false;
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                if (holdsControl(child)) return true;
            }
        }
        return false;
    }

    /** Without a colon or an explanation in brackets at the end, and without a unit that belongs to the field before: "%, Kursziel". */
    private static String clean(String text) {
        if (text == null) return "";
        String words = text.replace('\n', ' ').strip().replaceFirst("\\s*\\([^)]{12,}\\)$", "");
        words = words.replaceFirst("^(%|€|EUR|USD|Stück|Tage|Tagen)\\s*,\\s*", "");
        return words.replaceFirst("\\s*[:：]$", "").strip();
    }

    private static int index(Integer index) {
        return index == null ? 0 : index;
    }
}
