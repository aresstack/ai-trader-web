package demo.ui.fx.research.company;

import java.util.Arrays;
import java.util.List;

/**
 * Where the columns of a list stand. A column is as wide as its widest cell, so nothing in it is cut; the one with the
 * names, usually the first, takes what is left and is the only one that may be cut. In a narrow window the least
 * important columns leave, one after the other. All lines of a list and its head share one plan.
 */
final class ColumnPlan {
    /** Room between two columns, and what is left of it before a name is cut or a column leaves. */
    static final double GAP = 12, LEAST_GAP = 8;

    /**
     * @param rank  0 for a column that always stays; the highest leaves first
     * @param least width below which the column is of no use
     * @param most  width it gets when there is room to spare
     * @param right whether its cells stand at the right, as numbers do
     */
    record Column(int rank, double least, double most, boolean right) {
        /** A column without anything to say about this security; its cells are not shown. */
        static final Column NONE = new Column(Integer.MAX_VALUE, 0, 0, false);

        /** A column with words. */
        static Column words(int rank, double least, double most) {
            return new Column(rank, least, most, false);
        }

        /** A column with numbers. */
        static Column numbers(int rank, double least, double most) {
            return new Column(rank, least, most, true);
        }
    }

    /** The column with the names. */
    private final int names;
    private List<Column> columns;
    private double[] wanted, x, width;
    private boolean[] shown;
    private double gap = GAP;

    ColumnPlan(Column... columns) {
        this(0, columns);
    }

    /** @param names the column that takes the room that is left */
    ColumnPlan(int names, Column... columns) {
        this.names = names;
        columns(List.of(columns));
    }

    /** Other columns; nothing is known of their widths until {@link #measure}. */
    void columns(List<Column> next) {
        if (next.equals(columns)) return;
        columns = List.copyOf(next);
        wanted = new double[next.size()];
        x = new double[next.size()];
        width = new double[next.size()];
        shown = new boolean[next.size()];
    }

    /** Takes the widths from the cells of these lines, the head among them. */
    void measure(Iterable<Line> lines) {
        Arrays.fill(wanted, 0);
        for (Line line : lines) {
            for (int i = 0; i < wanted.length && i < line.cells().size(); i++) wanted[i] = Math.max(wanted[i], Math.ceil(line.cells().get(i).prefWidth(-1)));
        }
    }

    /** Shares the room out. */
    void fit(double room) {
        int count = columns.size(), here = 0;
        double[] need = new double[count];
        double whole = 0;
        for (int i = 0; i < count; i++) {
            shown[i] = columns.get(i) != Column.NONE;
            need[i] = i == names ? Math.min(Math.max(wanted[i], 1), columns.get(i).least()) : Math.max(wanted[i], columns.get(i).least());
            if (!shown[i]) continue;
            here++;
            whole += i == names ? wanted[i] : need[i];
        }
        gap = here < 2 ? GAP : Math.max(LEAST_GAP, Math.min(GAP, Math.floor((room - whole) / (here - 1))));
        while (total(need) > room) {
            int last = -1;
            for (int i = 0; i < count; i++) if (shown[i] && columns.get(i).rank() > 0 && (last < 0 || columns.get(i).rank() >= columns.get(last).rank())) last = i;
            if (last < 0) break;
            shown[last] = false;
        }
        double rest = Math.max(0, room - total(need));
        // The names first, so that they are read whole; then every column alike.
        double more = Math.min(rest, Math.max(0, wanted[names] - need[names]));
        need[names] += more;
        rest -= more;
        for (int round = 0; round < 3 && rest > 0.5; round++) {
            int open = 0;
            for (int i = 0; i < count; i++) if (shown[i] && need[i] < columns.get(i).most()) open++;
            if (open == 0) break;
            double share = rest / open;
            for (int i = 0; i < count; i++) {
                if (!shown[i] || need[i] >= columns.get(i).most()) continue;
                double add = Math.min(share, columns.get(i).most() - need[i]);
                need[i] += add;
                rest -= add;
            }
        }
        double at = 0;
        for (int i = 0; i < count; i++) {
            x[i] = at;
            width[i] = shown[i] ? Math.max(0, Math.min(need[i], room - at)) : 0;
            if (shown[i]) at += width[i] + gap;
        }
    }

    private double total(double[] need) {
        double total = -gap;
        for (int i = 0; i < need.length; i++) if (shown[i]) total += need[i] + gap;
        return total;
    }

    int size() {
        return columns.size();
    }

    /** Changes whenever a column stands elsewhere. */
    int layout() {
        return 31 * Arrays.hashCode(x) + Arrays.hashCode(width);
    }

    boolean shown(int column) {
        return column < shown.length && shown[column];
    }

    double x(int column) {
        return x[column];
    }

    double width(int column) {
        return width[column];
    }

    boolean right(int column) {
        return columns.get(column).right();
    }
}
