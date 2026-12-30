package demo.ui.fx.research.events;

import java.util.List;

/**
 * How many dates each part of a day may show so that a week fits its window: at least a few everywhere, then one
 * more in every cell at a time for as long as there is room. Without JavaFX, so it can be tested with numbers.
 */
final class BoardFit {
    private BoardFit() {
    }

    /**
     * @param rows    for every part of the day and every day the heights of its dates, the important ones first
     * @param gap     space below a date
     * @param more    height of the line "+ 5 weitere"
     * @param fixed   height of everything that is no date
     * @param room    height of the window
     * @param minimum so many dates are shown even when the window has to be scrolled
     * @return the largest number of dates per cell
     */
    static int limit(List<List<double[]>> rows, double gap, double more, double fixed, double room, int minimum) {
        int most = 0;
        for (List<double[]> row : rows) for (double[] cell : row) most = Math.max(most, cell.length);
        int limit = Math.max(1, minimum);
        while (limit < most && fixed + height(rows, gap, more, limit + 1) <= room) limit++;
        return limit;
    }

    static double height(List<List<double[]>> rows, double gap, double more, int limit) {
        double height = 0;
        for (List<double[]> row : rows) height += rowHeight(row, gap, more, limit);
        return height;
    }

    /** The height of a part of the day: its fullest day decides. */
    static double rowHeight(List<double[]> row, double gap, double more, int limit) {
        double height = 0;
        for (double[] cell : row) height = Math.max(height, cellHeight(cell, gap, more, limit));
        return height;
    }

    /** How many dates a cell shows at least: a low window gets one per part of the day rather than none of the evening. */
    static int minimum(double room) {
        return room < 420 ? 1 : room < 560 ? 2 : 3;
    }

    static double cellHeight(double[] cell, double gap, double more, int limit) {
        int shown = shown(cell.length, limit);
        double height = 0;
        for (int index = 0; index < shown; index++) height += cell[index] + gap;
        return shown < cell.length ? height + more : height;
    }

    /** "+ 1 weiterer" would take as much room as the date itself, so a single one left over is shown. */
    static int shown(int count, int limit) {
        return count <= limit + 1 ? count : limit;
    }
}
