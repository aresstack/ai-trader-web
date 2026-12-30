package demo.ui.fx.research.today;

import com.aresstack.aitrader.application.today.TodayLine;
import demo.ui.fx.setup.report.Confidential;
import javafx.scene.control.Label;

/** The first line of a card about one figure, larger than the others: the value of a depot, and what today brought. */
final class HeadView extends Lead {
    private static final double ROW_GAP = 1;

    private final Label value = label("value");
    private final Label note = label("note");
    private final Label change = label("change");
    private final Label lead = label("lead");

    HeadView(Host host) {
        super(host, "today-head");
        getChildren().addAll(value, note, change, lead);
        Confidential.mark(this);
    }

    @Override void update(TodayLine line) {
        // Without a value the name stands in its place, so that the line never begins with nothing.
        text(value, line.value().isEmpty() ? line.text() : line.value());
        text(note, line.note());
        text(change, line.change());
        text(lead, line.lead());
        colour(change, line.trend());
    }

    @Override protected void layoutChildren() {
        double right = getWidth() - PageFit.SIDE;
        double upper = Math.max(height(value), height(change));
        double lower = Math.max(height(note), height(lead));
        double top = snapPositionY((getHeight() - upper - (lower > 0 ? ROW_GAP + lower : 0)) / 2);
        // Both rows share a base line, although the value is written larger.
        place(value, PageFit.SIDE, top + upper - height(value));
        place(change, right - width(change), top + upper - height(change) - (value.isVisible() ? 2 : 0));
        double below = top + upper + ROW_GAP;
        place(lead, right - width(lead), below);
        note.resizeRelocate(PageFit.SIDE, below, Math.max(0, right - width(lead) - 10 - PageFit.SIDE), height(note));
    }

    private void place(Label label, double x, double y) {
        label.resizeRelocate(snapPositionX(x), snapPositionY(y), width(label), height(label));
    }
}
