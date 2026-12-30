package demo.ui.fx.ui;

import java.util.ArrayList;
import java.util.List;

/**
 * How the columns of a table share its width. Free of JavaFX, so that the rules can be tested by themselves:
 * <ol>
 *   <li>what is important is never cut: where the room does not suffice, less important columns leave whole;</li>
 *   <li>the columns that stay always fill the table exactly, so nothing has to be scrolled sideways;</li>
 *   <li>room to spare goes to texts that are still cut, then to all columns alike.</li>
 * </ol>
 */
final class ColumnFit {
    /** A text column that takes what is left is readable from here on; before that, less important columns leave. */
    static final double FILL_COMFORT = 220;
    /** Other texts, e.g. the name of a source, are shortened before they push another column out. */
    static final double TEXT_COMFORT = 170;
    /** No column gets narrower than this as long as another one can still give. */
    static final double FLOOR = 34;

    private ColumnFit() {
    }

    /**
     * @param header  the width of the title, uncut
     * @param content the width of the widest entry, uncut; 0 while there are no entries
     * @param chosen  the width the user gave the column, or 0
     * @param rank    0 stays always; of the others, the highest number leaves first
     * @param number  a figure, which is never shortened
     * @param fills   takes the room that is left
     * @param comfort for a text: the width up to which it keeps its place against less important columns; 0 for the default
     */
    record Column(double header, double content, double chosen, int rank, boolean number, boolean fills, double comfort) {
        /** The width at which nothing in the column is cut. */
        public double natural() {
            return Math.max(FLOOR, Math.max(header, content));
        }

        /** The width the column claims before others have to leave. */
        public double need() {
            if (chosen > 0) return chosen;
            if (number) return natural();
            double limit = comfort > 0 ? comfort : fills ? FILL_COMFORT : TEXT_COMFORT;
            return Math.min(natural(), Math.max(header, limit));
        }
    }

    /**
     * Which of the columns have room, in the same order: {@code true} stays, {@code false} leaves for now. Columns of the
     * same rank belong together, e.g. the ones of the bid and the ask side, and leave together.
     */
    static boolean[] staying(List<Column> columns, double room) {
        boolean[] stays = new boolean[columns.size()];
        double needed = 0;
        for (int k = 0; k < stays.length; k++) {
            stays[k] = true;
            needed += columns.get(k).need();
        }
        while (needed > room + 0.5) {
            int leaves = 0;
            for (int k = 0; k < stays.length; k++) if (stays[k]) leaves = Math.max(leaves, columns.get(k).rank());
            if (leaves == 0) break;
            for (int k = 0; k < stays.length; k++) {
                if (!stays[k] || columns.get(k).rank() != leaves) continue;
                stays[k] = false;
                needed -= columns.get(k).need();
            }
        }
        return stays;
    }

    /** Whole pixels for each of these columns; together they are exactly as wide as the room. */
    static double[] widths(List<Column> columns, double room) {
        double[] widths = new double[columns.size()];
        if (widths.length == 0) return widths;
        double total = 0;
        for (int k = 0; k < widths.length; k++) total += widths[k] = columns.get(k).need();
        double spare = room - total;
        if (spare > 0) {
            // What takes the rest comes first, then every other text that is still shortened.
            spare = grow(columns, widths, spare, true);
            spare = grow(columns, widths, spare, false);
            spread(columns, widths, spare);
        } else if (spare < 0) {
            shrink(columns, widths, -spare);
        }
        return whole(widths, Math.floor(room));
    }

    private static double grow(List<Column> columns, double[] widths, double spare, boolean filling) {
        double wanted = 0;
        for (int k = 0; k < widths.length; k++) if (grows(columns.get(k), filling)) wanted += Math.max(0, columns.get(k).natural() - widths[k]);
        if (wanted <= 0 || spare <= 0) return spare;
        double part = Math.min(1, spare / wanted);
        for (int k = 0; k < widths.length; k++) {
            if (grows(columns.get(k), filling)) widths[k] += Math.max(0, columns.get(k).natural() - widths[k]) * part;
        }
        return Math.max(0, spare - wanted);
    }

    private static boolean grows(Column column, boolean filling) {
        return column.chosen() <= 0 && column.fills() == filling;
    }

    /** Nothing is cut any more: the rest goes to all columns alike, but not to one the user has set himself. */
    private static void spread(List<Column> columns, double[] widths, double spare) {
        if (spare <= 0) return;
        double open = 0;
        for (int k = 0; k < widths.length; k++) if (columns.get(k).chosen() <= 0) open += widths[k];
        if (open <= 0) {
            // Every width was chosen by the user; the column made for it takes the rest, else the last one.
            int last = widths.length - 1;
            for (int k = 0; k < widths.length; k++) if (columns.get(k).fills()) last = k;
            widths[last] += spare;
            return;
        }
        for (int k = 0; k < widths.length; k++) if (columns.get(k).chosen() <= 0) widths[k] += spare * widths[k] / open;
    }

    /**
     * Even the columns that stay always do not fit. The text that takes the rest gives first, then titles that are wider
     * than their entries, then other texts, and figures only at the very end.
     */
    private static void shrink(List<Column> columns, double[] widths, double missing) {
        List<double[]> steps = new ArrayList<>();
        double[] first = new double[widths.length], second = new double[widths.length], third = new double[widths.length];
        for (int k = 0; k < widths.length; k++) {
            Column column = columns.get(k);
            double entry = column.content() > 0 ? Math.max(FLOOR, column.content()) : Math.max(FLOOR, column.header());
            first[k] = column.fills() ? Math.min(widths[k], Math.max(FLOOR * 2, Math.min(entry, 72))) : widths[k];
            second[k] = Math.min(first[k], column.number() ? entry : Math.min(entry, 72));
            third[k] = Math.min(second[k], column.number() ? second[k] : FLOOR);
        }
        steps.add(first);
        steps.add(second);
        steps.add(third);
        for (double[] least : steps) {
            double give = 0;
            for (int k = 0; k < widths.length; k++) give += Math.max(0, widths[k] - least[k]);
            if (give <= 0) continue;
            double part = Math.min(1, missing / give);
            for (int k = 0; k < widths.length; k++) widths[k] -= Math.max(0, widths[k] - least[k]) * part;
            missing -= give;
            if (missing <= 0) return;
        }
        double total = 0;
        for (double width : widths) total += width;
        if (total <= 0) return;
        double factor = Math.max(0.05, (total - missing) / total);
        for (int k = 0; k < widths.length; k++) widths[k] *= factor;
    }

    /** Rounds so that the sum is met to the pixel: a sideways scroll bar would appear for a single one too many. */
    private static double[] whole(double[] widths, double room) {
        double sum = 0;
        for (double width : widths) sum += width;
        double factor = sum > 0 ? room / sum : 1;
        double exact = 0;
        double given = 0;
        for (int k = 0; k < widths.length; k++) {
            exact += widths[k] * factor;
            double edge = k == widths.length - 1 ? room : Math.round(exact);
            widths[k] = Math.max(0, edge - given);
            given = edge;
        }
        return widths;
    }
}
