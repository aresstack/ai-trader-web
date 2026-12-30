package demo.ui.fx.research.today;

import com.aresstack.aitrader.application.today.TodayLine;
import demo.ui.fx.ui.Sparkline;
import javafx.scene.control.Label;

/** One market: its name and change, its price, and the course of the day beside or, where there is room, below it. */
final class MarketTile extends Lead {
    /** From this height on the course gets the whole width. */
    static final double TALL = 66;
    private static final double SIDE = 8;
    private static final double GAP = 6;

    private final Label name = label("name");
    private final Label change = label("change");
    private final Label price = label("price");
    private final Label note = label("note");
    private final Sparkline course = new Sparkline();
    private boolean below;

    MarketTile(Host host) {
        super(host, "today-market");
        getChildren().addAll(name, change, price, note, course);
    }

    @Override void update(TodayLine line) {
        text(name, line.text());
        text(change, line.change());
        colour(change, line.trend());
        text(price, line.value());
        text(note, line.note());
        if (line.course() == null) course.clear();
        else course.show(line.course().places(), line.course().values(), line.course().reference());
        course.setVisible(line.course() != null);
    }

    /** Whether a tile of this width has room for the whole name beside the change. */
    boolean fits(double width) {
        return width(name) + GAP + width(change) <= width - 2 * SIDE;
    }

    /** Whether the change would find room in the row of the price instead. */
    boolean fitsBelow(double width) {
        return width(price) + GAP + (note.isVisible() ? width(note) + GAP : 0) + width(change) <= width - 2 * SIDE;
    }

    /** @param below the change stands beside the price, so that the name has a row of its own */
    void changeBelow(boolean below) {
        if (this.below == below) return;
        this.below = below;
        requestLayout();
    }

    @Override protected void layoutChildren() {
        double left = SIDE;
        double right = getWidth() - SIDE;
        double first = Math.max(height(name), below ? 0 : height(change));
        double second = Math.max(height(price), Math.max(height(note), below ? height(change) : 0));
        boolean tall = getHeight() >= TALL;
        double top = tall ? 5 : snapPositionY((getHeight() - first - second - 1) / 2);
        double row = top + first + 1;
        place(change, right - width(change), (below ? row + second : top + first) - height(change));
        name.resizeRelocate(left, snapPositionY(top + first - height(name)), Math.max(0, right - left - (below ? 0 : width(change) + GAP)), height(name));
        place(price, left, row + second - height(price));
        double behind = left + width(price) + GAP;
        // "vorbörslich" or "gestern" belongs to the price: without it an old one would pass for a new one.
        place(note, behind, row + second - height(note) - 1);
        if (note.isVisible()) behind += width(note) + GAP;
        if (tall) {
            double from = row + second + 3;
            course.resizeRelocate(left - 2, snapPositionY(from), right - left + 4, Math.max(0, snapSizeY(getHeight() - from - 4)));
        } else {
            double from = Math.max(behind, left + (right - left) * 0.45);
            double room = right - from;
            course.setVisible(line().course() != null && room >= 24);
            course.resizeRelocate(snapPositionX(from), snapPositionY(row), Math.max(0, room), second + 1);
        }
    }

    private void place(Label label, double x, double y) {
        label.resizeRelocate(snapPositionX(x), snapPositionY(y), width(label), height(label));
    }
}
