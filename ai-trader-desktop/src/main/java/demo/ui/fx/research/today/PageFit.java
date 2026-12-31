package demo.ui.fx.research.today;

import com.aresstack.aitrader.application.today.TodayMoment;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Works out where everything on the start page goes, in numbers only.
 *
 * <p>The page fits its window whenever it can: the cards get as many columns as they can still be read in, and what is
 * left over goes to the lines, to the day lines of the markets and at last to the cards. A large window has room for
 * further lines on each card ({@link #lines}). The first cards are never narrower than those behind them. Only a window
 * that is too small for all of it scrolls; it then shows whole rows and the beginning of the next one.
 */
final class PageFit {
    static final double GAP = 8;
    /** The row with the title of a card. */
    static final double TITLE = 28;
    /** Room below the last line of a card. */
    static final double END = 7;
    /** Left and right of what stands in a card. */
    static final double SIDE = 10;
    /** Room between two rows of markets. */
    static final double TILE_GAP = 4;
    static final double SCROLL_BAR = 14;

    /** Below this width a headline needs too many rows. */
    private static final double MIN_CARD = 360;
    private static final double MIN_LINE = 36;
    private static final double MAX_LINE = 58;
    /** On a page whose cards show as many lines as they can, the lines take some of the room that is still left. */
    private static final double TALL_LINE = 66;
    /** Cards get further lines only as long as every line keeps this height: otherwise fewer of them read better. */
    private static final double FURTHER_LINE = 54;
    /** Wide enough for the longest name and its change next to each other. */
    private static final double MIN_TILE_WIDTH = 164;
    private static final double MIN_TILE = 44;
    private static final double MAX_TILE = 104;
    /** What a scrolling page shows of the row that is cut off, so that everybody sees that it goes on. */
    private static final double PEEK = 20;

    record Box(double x, double y, double width, double height) {
    }

    /**
     * @param width       of everything, without the scroll bar
     * @param height      of everything
     * @param markets     the card of the markets, or null without one
     * @param tileColumns markets next to each other
     * @param tile        height of one market
     * @param line        height of one line of a card
     * @param cards       one place for each card, in their order
     */
    record Plan(double width, double height, boolean scrolls, Box markets, int tileColumns, double tile, double line, List<Box> cards) {
    }

    /** One way to share the cards out over rows. */
    private record Rows(List<Integer> counts, List<Integer> lines) {
        double fixed() {
            return counts.size() * (TITLE + END) + (counts.size() - 1) * GAP;
        }

        int sum() {
            return lines.stream().mapToInt(Integer::intValue).sum();
        }
    }

    private PageFit() {
    }

    /**
     * @param width  of the room for the page
     * @param height of the room for the page
     * @param top    height of what stands above the markets, with the gap below it
     * @param tiles  number of markets; 0 without their card
     * @param lines  number of lines of each card, in their order
     */
    static Plan plan(double width, double height, double top, int tiles, List<Integer> lines) {
        Plan fitting = fitting(width, height, top, tiles, lines);
        return fitting != null ? fitting : scrolling(width - SCROLL_BAR, height, top, tiles, lines);
    }

    /**
     * How many lines each of so many cards may show, so that a large window is filled and none has to scroll for them.
     *
     * @return between {@link TodayMoment#FEW}, which is what a page of usual size has room for, and {@link TodayMoment#MANY}
     */
    static int lines(double width, double height, double top, int tiles, int cards) {
        if (cards == 0) return TodayMoment.FEW;
        for (int most = TodayMoment.MANY; most > TodayMoment.FEW; most--) {
            Plan plan = fitting(width, height, top, tiles, Collections.nCopies(cards, most));
            if (plan != null && plan.line() >= FURTHER_LINE) return most;
        }
        return TodayMoment.FEW;
    }

    private static Plan fitting(double width, double height, double top, int tiles, List<Integer> lines) {
        double room = height - top - markets(width, tiles, MIN_TILE);
        if (lines.isEmpty()) return room < 0 ? null : place(width, top, tiles, Math.min(MAX_TILE, MIN_TILE + room / Math.max(1, tileRows(width, tiles))),
                new Rows(List.of(), List.of()), lines, MIN_LINE, 0, false);
        Rows best = null;
        double bestCost = Double.MAX_VALUE;
        for (int count = 1; count <= lines.size(); count++) {
            Rows rows = shared(lines, count);
            double narrowest = columnWidth(width, rows.counts().stream().mapToInt(Integer::intValue).max().orElse(1));
            double widest = columnWidth(width, rows.counts().get(0));
            if (narrowest < MIN_CARD && rows.counts().get(count - 1) > 1) continue;
            double line = (room - rows.fixed()) / rows.sum();
            if (line < MIN_LINE) continue;
            double left = room - rows.fixed() - Math.min(line, MAX_LINE) * rows.sum();
            double cost = Math.max(0, 440 - narrowest) / 8 + Math.max(0, widest - 680) / 10 + Math.max(0, 46 - line) * 1.5 + 20 * left / Math.max(1, room);
            if (cost < bestCost) {
                bestCost = cost;
                best = rows;
            }
        }
        if (best == null) return null;
        double line = Math.min(MAX_LINE, Math.floor((room - best.fixed()) / best.sum()));
        double left = room - best.fixed() - line * best.sum();
        int tileRows = tileRows(width, tiles);
        double taller = tileRows == 0 ? 0 : Math.floor(Math.min(MAX_TILE - MIN_TILE, left / tileRows));
        left -= taller * tileRows;
        double further = Math.floor(Math.min(TALL_LINE - line, left / best.sum()));
        line += further;
        left -= further * best.sum();
        // A card may keep some room below its lines, but it does not turn into an empty box.
        double extra = Math.min(left / best.counts().size(), 1.2 * line);
        return place(width, top, tiles, MIN_TILE + taller, best, lines, line, extra, false);
    }

    private static Plan scrolling(double width, double height, double top, int tiles, List<Integer> lines) {
        int columns = Math.max(1, (int) ((width + GAP) / (MIN_CARD + GAP)));
        List<Integer> counts = new ArrayList<>();
        List<Integer> most = new ArrayList<>();
        for (int from = 0; from < lines.size(); from += columns) {
            List<Integer> row = lines.subList(from, Math.min(lines.size(), from + columns));
            counts.add(row.size());
            most.add(row.stream().mapToInt(Integer::intValue).max().orElse(1));
        }
        double room = height - top - markets(width, tiles, MIN_TILE) - PEEK;
        double line = 42;
        for (int whole = 1; whole <= counts.size(); whole++) {
            Rows visible = new Rows(counts.subList(0, whole), most.subList(0, whole));
            double fits = Math.floor((room - visible.fixed() - GAP) / visible.sum());
            if (fits < MIN_LINE) break;
            line = Math.min(48, fits);
        }
        return place(width, top, tiles, MIN_TILE, new Rows(counts, most), lines, line, 0, true);
    }

    /** The cards in as many rows, the earlier ones with fewer and so wider cards. */
    private static Rows shared(List<Integer> lines, int rows) {
        List<Integer> counts = new ArrayList<>();
        List<Integer> most = new ArrayList<>();
        int each = lines.size() / rows;
        int more = lines.size() % rows;
        int from = 0;
        for (int row = 0; row < rows; row++) {
            int count = row >= rows - more ? each + 1 : each;
            counts.add(count);
            most.add(lines.subList(from, from + count).stream().mapToInt(Integer::intValue).max().orElse(1));
            from += count;
        }
        return new Rows(counts, most);
    }

    private static Plan place(double width, double top, int tiles, double tile, Rows rows, List<Integer> lines, double line, double extra, boolean scrolls) {
        double y = top;
        Box markets = null;
        if (tiles > 0) {
            double height = markets(width, tiles, tile) - GAP;
            markets = new Box(0, y, width, height);
            y += height + GAP;
        }
        List<Box> boxes = new ArrayList<>();
        int most = rows.counts().stream().mapToInt(Integer::intValue).max().orElse(1);
        for (int row = 0; row < rows.counts().size(); row++) {
            int count = rows.counts().get(row);
            // A row that is not full keeps the width of the others when the page scrolls; otherwise it fills the page.
            double each = columnWidth(width, scrolls ? most : count);
            double height = Math.floor(TITLE + END + rows.lines().get(row) * line + extra);
            for (int column = 0; column < count; column++) boxes.add(new Box(column * (each + GAP), y, each, height));
            y += height + GAP;
        }
        return new Plan(width, Math.max(0, y - GAP), scrolls, markets, tileColumns(width, tiles), tile, line, List.copyOf(boxes));
    }

    private static double columnWidth(double width, int columns) {
        return Math.floor((width - (columns - 1) * GAP) / columns);
    }

    // ── Markets ────────────────────────────────────────────────

    private static int tileRows(double width, int tiles) {
        if (tiles == 0) return 0;
        int each = Math.max(1, (int) ((width - 2 * SIDE) / MIN_TILE_WIDTH));
        return (tiles + each - 1) / each;
    }

    private static int tileColumns(double width, int tiles) {
        int rows = tileRows(width, tiles);
        return rows == 0 ? 0 : (tiles + rows - 1) / rows;
    }

    /** Height of the markets with the gap below them. */
    private static double markets(double width, int tiles, double tile) {
        int rows = tileRows(width, tiles);
        return rows == 0 ? 0 : TITLE + rows * tile + (rows - 1) * TILE_GAP + END + GAP;
    }
}
