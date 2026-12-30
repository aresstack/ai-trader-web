package demo.ui.fx.watchlist;

import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.WatchlistPlace;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.dnd.InstrumentLoad;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.input.DragEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * A watchlist as the place where something is dropped. Its own rows get another place or another group, rows of another list
 * move here or are copied with Ctrl, and what comes from a search, a chart or a list that fills itself joins it. A line or a
 * frame shows before where it goes; a plus only appears when something is added.
 */
final class WatchDrop {
    /** So long the mouse rests on a folded group until it opens. */
    private static final Duration OPENS = Duration.millis(700);
    private static final Duration STEP = Duration.millis(30);
    /** So close to the first or the last row the list begins to scroll, the faster the closer. */
    private static final double EDGE = 24, FASTEST = 14;
    /** Windows offers moving by itself and copying with Ctrl; elsewhere copying is what is offered without any key. */
    private static final boolean CTRL_COPIES = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");

    /** The window around it. */
    interface Owner extends WatchArrivals.Owner {
        /** Why nothing can be put on this list, e.g. because it fills itself; null when something can. */
        String closed();

        WatchView view();
    }

    private final WatchArrivals arrivals;
    private final WatchPaste foreign;
    private final Owner owner;
    private final WatchMarks marks = new WatchMarks();
    private final PauseTransition opening = new PauseTransition(OPENS);
    private final Timeline scrolling = new Timeline(new KeyFrame(STEP, event -> scroll()));
    /** The folded group under the mouse, and the one that was opened for this drag. */
    private String resting, opened;
    private InstrumentLoad load;
    private Point2D mouse = Point2D.ZERO;

    /** @param foreign takes a file or a text that is dragged here from another program */
    WatchDrop(StackPane body, WatchArrivals arrivals, WatchPaste foreign, Owner owner) {
        this.arrivals = arrivals;
        this.foreign = foreign;
        this.owner = owner;
        opening.setOnFinished(event -> open());
        scrolling.setCycleCount(Animation.INDEFINITE);
        body.widthProperty().addListener((observable, before, width) -> marks.resize(body.getWidth(), body.getHeight()));
        body.heightProperty().addListener((observable, before, height) -> marks.resize(body.getWidth(), body.getHeight()));
        body.addEventHandler(DragEvent.DRAG_OVER, this::over);
        body.addEventHandler(DragEvent.DRAG_DROPPED, this::dropped);
        body.addEventHandler(DragEvent.DRAG_EXITED, event -> left());
    }

    /** Belongs on top of the rows. */
    Node marks() {
        return marks;
    }

    // ── While something is dragged over the list ───────────────

    private void over(DragEvent event) {
        load = InstrumentDrag.load(event).orElse(null);
        if (load == null) {
            brought(event).ifPresent(pasted -> {
                event.acceptTransferModes(TransferMode.COPY);
                marks.show(WatchLanding.nowhere(pasted.file() == null ? "Werte einfügen" : "Werte aus „" + pasted.file().getFileName() + "“ einfügen"), flow(), 0);
                event.consume();
            });
            return;
        }
        // Whoever stands behind the list, e.g. a window that shows one value, is not meant.
        event.consume();
        if (owner.view() == null) return;
        mouse = marks.sceneToLocal(event.getSceneX(), event.getSceneY());
        WatchLanding landing = landing();
        if (landing.possible()) event.acceptTransferModes(moves(event) ? TransferMode.MOVE : TransferMode.COPY);
        show(landing);
        rest();
        if (speed() == 0) scrolling.stop();
        else if (scrolling.getStatus() != Animation.Status.RUNNING) scrolling.play();
    }

    /** A file or a text from another program. The buttons and tabs of this one carry texts as well, which mean nothing here. */
    private Optional<Pasted> brought(DragEvent event) {
        return event.getGestureSource() != null || owner.view() == null ? Optional.empty() : Pasted.of(event.getDragboard());
    }

    /** Rows of this list move, those of another list as well unless they are to stay there. */
    private boolean moves(DragEvent event) {
        if (stays()) return true;
        return load.leaves() && !(CTRL_COPIES && event.getTransferMode() == TransferMode.COPY);
    }

    private boolean stays() {
        return owner.list() != null && owner.list().id().equals(load.from());
    }

    private void show(WatchLanding landing) {
        // Back where it came from: that is allowed, but there is nothing to show.
        if (landing.possible() && unchanged(landing.place())) marks.clear();
        else marks.show(landing, flow(), mouse.getY());
    }

    /**
     * Whether the rows would stand as they do now. The list itself may well change, e.g. when between two neighbours on screen
     * there is a value that stands at the top today or that the search has not found; to the user they stay where they are.
     */
    private boolean unchanged(WatchlistPlace place) {
        if (!stays()) return false;
        List<WatchlistEntry> carried = standing();
        Watchlist list = owner.list(), placed = list.place(carried, place);
        if (placed == list) return true;
        Set<ListingId> settled = owner.shown().settled();
        return carried.stream().allMatch(entry -> settled.contains(entry.listing().id())) && of(list, settled).equals(of(placed, settled));
    }

    private static List<WatchlistEntry> of(Watchlist list, Set<ListingId> rows) {
        return list.entries().stream().filter(entry -> rows.contains(entry.listing().id())).toList();
    }

    private WatchFlow flow() {
        return new WatchFlow(owner.view().node());
    }

    private WatchLanding landing() {
        String closed = owner.closed();
        if (owner.list() == null || closed != null && !stays()) return WatchLanding.nowhere(closed == null ? "" : closed);
        List<WatchFlow.Spot> rows = flow().rows(marks);
        // The empty row at the end stands for the end of the list, also where it covers the rows that are out of sight.
        if (!rows.isEmpty() && mouse.getY() >= flow().bottom(marks)) return WatchLanding.at(owner.shown(), null, false, groups()).above(rows.getLast().row());
        WatchFlow.Spot at = rows.stream().filter(spot -> spot.holds(mouse.getY())).findFirst().orElse(null);
        // The titles of the columns stand for the first row.
        if (at == null && !rows.isEmpty() && mouse.getY() < rows.getFirst().top()) at = rows.getFirst();
        return WatchLanding.at(owner.shown(), at == null ? null : at.row(), at != null && mouse.getY() >= (at.top() + at.bottom()) / 2, groups());
    }

    /** The entries of this list that are carried, in the order they have in the hand; also those that were picked up elsewhere and only stand here as well. */
    private List<WatchlistEntry> standing() {
        if (!stays()) return load.values().stream().flatMap(value -> arrivals.there(value).stream()).toList();
        return load.values().stream().flatMap(value -> owner.list().entries().stream().filter(entry -> entry.listing().id().equals(value.listing().id()))).toList();
    }

    /** The groups they are in; empty as long as one of them does not stand here yet or leaves another list. */
    private Set<String> groups() {
        boolean here = stays() || !load.leaves() && load.values().stream().noneMatch(value -> arrivals.there(value).isEmpty());
        Set<String> groups = new HashSet<>();
        if (here) for (WatchlistEntry entry : standing()) groups.add(entry.group());
        return groups;
    }

    private void left() {
        marks.clear();
        scrolling.stop();
        opening.stop();
        resting = null;
        if (opened != null) owner.fold(opened, true);
        opened = null;
        load = null;
    }

    // ── Folded groups and rows out of sight ────────────────────

    /** The mouse rests on a folded group: it opens, so that a place inside can be chosen. */
    private void rest() {
        String group = flow().rows(marks).stream().filter(spot -> spot.holds(mouse.getY())).map(WatchFlow.Spot::row)
                .filter(row -> row.isHead() && !WatchSection.isUrgent(row) && owner.settings().collapsedGroups().contains(row.group()))
                .map(WatchRow::group).findFirst().orElse(null);
        if (group != null && group.equals(resting)) return;
        resting = group;
        if (group == null) opening.stop();
        else opening.playFromStart();
    }

    private void open() {
        if (resting == null || load == null) return;
        if (opened != null) owner.fold(opened, true);
        opened = resting;
        owner.fold(opened, false);
        Platform.runLater(this::again);
    }

    private double speed() {
        WatchFlow flow = flow();
        double above = mouse.getY() - flow.top(marks), below = flow.bottom(marks) - mouse.getY();
        if (above < EDGE && above > -EDGE) return -FASTEST * Math.min(1, 1 - above / EDGE);
        // Below the last row there may be the empty one: whoever is there wants to go to the end, not further down.
        if (below < EDGE && below >= 0) return FASTEST * Math.min(1, 1 - below / EDGE);
        return 0;
    }

    private void scroll() {
        if (load == null || !flow().scroll(speed())) scrolling.stop();
        else again();
    }

    /** The rows have moved under a mouse that stands still. */
    private void again() {
        if (load != null) show(landing());
    }

    // ── Let go ─────────────────────────────────────────────────

    private void dropped(DragEvent event) {
        load = InstrumentDrag.load(event).orElse(null);
        if (load == null) {
            brought(event).ifPresent(pasted -> {
                event.setDropCompleted(true);
                event.consume();
                left();
                // The other program waits until the drop is over; the preview comes after that.
                Platform.runLater(() -> foreign.take(pasted));
            });
            return;
        }
        event.consume();
        if (owner.view() == null) return;
        mouse = marks.sceneToLocal(event.getSceneX(), event.getSceneY());
        WatchLanding landing = landing();
        if (landing.possible()) {
            // The group it went into stays open.
            if (opened != null && opened.equals(landing.place().group())) opened = null;
            // In a list without groups that is sorted by a column nobody has chosen a place, so what stands here keeps its own.
            boolean chosen = landing.beside() != null || !owner.list().groups().isEmpty();
            if (!chosen || !unchanged(landing.place())) arrivals.put(load, chosen ? landing.place() : null, moves(event));
        }
        event.setDropCompleted(landing.possible());
        left();
    }
}
