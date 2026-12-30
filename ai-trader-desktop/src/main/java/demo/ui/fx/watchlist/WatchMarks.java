package demo.ui.fx.watchlist;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;

import java.util.List;

/**
 * Lies over the rows while something is dragged and shows where it would go: a line between two rows, a frame around the group it
 * would join, and a few words where nothing can be put or neither tells enough. The mouse does not notice it.
 */
final class WatchMarks extends Pane {
    private static final double SIDE = 4, LINE = 3, FRAME = 1, WIDEST = 320;

    private final Region frame = new Region(), line = new Region();
    private final Label words = new Label();

    WatchMarks() {
        setMouseTransparent(true);
        setManaged(false);
        getStyleClass().add("watch-marks");
        frame.getStyleClass().add("into-group");
        line.getStyleClass().add("place-line");
        words.getStyleClass().add("place-words");
        words.setWrapText(true);
        words.setAlignment(Pos.CENTER);
        for (Region mark : List.of(frame, line, words)) mark.setManaged(false);
        getChildren().addAll(frame, line, words);
        clear();
    }

    void clear() {
        for (Region mark : List.of(frame, line, words)) mark.setVisible(false);
    }

    /**
     * @param flow  the rows on screen, which may have moved since the last time
     * @param mouse how far down it is; what is said there would be covered by what it carries
     */
    void show(WatchLanding landing, WatchFlow flow, double mouse) {
        double top = flow.top(this), bottom = flow.bottom(this), width = getWidth() - 2 * SIDE;
        List<WatchFlow.Spot> rows = flow.rows(this);
        frame(landing.into(), rows, top, bottom, width);
        // A group that is out of sight cannot get a frame, so its name is said.
        String said = landing.into() == null || frame.isVisible() || !landing.words().isEmpty() ? landing.words() : landing.into().isEmpty() ? WatchRow.UNGROUPED : landing.into();
        WatchFlow.Spot beside = rows.stream().filter(spot -> spot.row().same(landing.beside())).findFirst().orElse(null);
        line.setVisible(landing.possible() && beside != null);
        if (line.isVisible()) {
            double y = Math.clamp(landing.below() ? beside.bottom() : beside.top(), top, Math.max(top, bottom));
            line.resizeRelocate(SIDE, Math.round(y - LINE / 2), width, LINE);
        }
        words.setVisible(!said.isEmpty());
        if (!words.isVisible()) return;
        words.setText(said);
        double wide = Math.min(Math.min(WIDEST, width - 2 * SIDE), Math.ceil(words.prefWidth(-1))), high = Math.ceil(words.prefHeight(wide));
        if (line.isVisible()) {
            // The title that will stand there, right at the line.
            double below = line.getLayoutY() + LINE + 2;
            words.resizeRelocate(2 * SIDE, Math.round(below + high <= bottom ? below : line.getLayoutY() - 2 - high), wide, high);
        } else {
            words.resizeRelocate(Math.round((getWidth() - wide) / 2), Math.round(mouse < bottom - high - 40 ? bottom - high - 6 : top + 6), wide, high);
        }
    }

    /** Around the title of the group and those of its rows that are on screen; around everything where there are no groups. */
    private void frame(String group, List<WatchFlow.Spot> rows, double top, double bottom, double width) {
        double from = Double.NaN, to = Double.NaN;
        if (group != null) {
            boolean grouped = rows.stream().anyMatch(spot -> spot.row().isHead() || spot.row().entry().grouped());
            if (!grouped && group.isEmpty()) {
                from = top;
                to = bottom;
            } else {
                String at = null;
                for (WatchFlow.Spot spot : rows) {
                    // A title may have been scrolled out: its rows still say where they belong, except those that are lifted to the top.
                    at = spot.row().isHead() ? spot.row().group() : at == null ? spot.row().entry().group() : at;
                    if (!group.equals(at)) continue;
                    if (Double.isNaN(from)) from = spot.top();
                    to = spot.bottom();
                }
            }
        }
        frame.setVisible(!Double.isNaN(from));
        if (!frame.isVisible()) return;
        double upper = Math.max(top, from), lower = Math.min(bottom, to);
        frame.resizeRelocate(SIDE - FRAME, Math.round(upper), width + 2 * FRAME, Math.max(0, Math.round(lower - upper)));
    }
}
