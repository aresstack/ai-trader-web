package demo.ui.fx.research.today;

import com.aresstack.aitrader.application.today.TodayLine;
import demo.ui.fx.ui.Sparkline;
import javafx.scene.control.Label;

/** One market: its name and change, its price, and the course of the day beside or, where there is room, below it. */
final class MarketTile extends Lead {
    /** From this height on the course gets the whole width. */
    private static final double TALL = 66;
    private static final double SIDE = 8;

    private final Label name = label("name");
    private final Label change = label("change");
    private final Label price = label("price");
    private final Label note = label("note");
    private final Sparkline course = new Sparkline();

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

    @Override protected void layoutChildren() {
        double left = SIDE;
        double right = getWidth() - SIDE;
        double first = Math.max(height(name), height(change));
        double second = Math.max(height(price), height(note));
        boolean tall = getHeight() >= TALL;
        double top = tall ? 5 : snapPositionY((getHeight() - first - second - 1) / 2);
        place(change, right - width(change), top + first - height(change));
        name.resizeRelocate(left, snapPositionY(top + first - height(name)), Math.max(0, right - width(change) - 6 - left), height(name));
        double below = top + first + 1;
        place(price, left, below + second - height(price));
        double behind = left + width(price) + 6;
        // "vorbörslich" or "gestern" belongs to the price: without it an old one would pass for a new one.
        place(note, behind, below + second - height(note) - 1);
        if (note.isVisible()) behind += width(note) + 6;
        if (tall) {
            double from = below + second + 3;
            course.resizeRelocate(left - 2, snapPositionY(from), right - left + 4, Math.max(0, snapSizeY(getHeight() - from - 4)));
        } else {
            double from = Math.max(behind, left + (right - left) * 0.45);
            double room = right - from;
            course.setVisible(line().course() != null && room >= 24);
            course.resizeRelocate(snapPositionX(from), snapPositionY(below), Math.max(0, room), second + 1);
        }
    }

    private void place(Label label, double x, double y) {
        label.resizeRelocate(snapPositionX(x), snapPositionY(y), width(label), height(label));
    }
}
