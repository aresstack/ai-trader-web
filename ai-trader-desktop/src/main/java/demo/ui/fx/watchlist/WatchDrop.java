package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.WatchlistPlace;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.dnd.InstrumentLoad;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.workspace.FxWorkspace;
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
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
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
    interface Owner {
        /** The list on screen; null without one. */
        Watchlist list();

        /** Why nothing can be put on this list, e.g. because it fills itself; null when something can. */
        String closed();

        List<WatchSection> sections();

        /** The order the rows stand in. */
        WatchlistSettings settings();

        WatchView view();

        void fold(String group, boolean folded);

        /** These values have just arrived: mark them. */
        void arrived(List<ListingId> entries);

        void notice(String text);
    }

    private final StackPane body;
    private final FxWorkspace workspace;
    private final Stars stars;
    private final Owner owner;
    private final WatchMarks marks = new WatchMarks();
    private final PauseTransition opening = new PauseTransition(OPENS);
    private final Timeline scrolling = new Timeline(new KeyFrame(STEP, event -> scroll()));
    /** The folded group under the mouse, and the one that was opened for this drag. */
    private String resting, opened;
    private InstrumentLoad load;
    private Point2D mouse = Point2D.ZERO;

    WatchDrop(StackPane body, FxWorkspace workspace, Stars stars, Owner owner) {
        this.body = body;
        this.workspace = workspace;
        this.stars = stars;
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
        if (load == null) return;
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
        Set<ListingId> settled = shown().settled();
        return carried.stream().allMatch(entry -> settled.contains(entry.listing().id())) && of(list, settled).equals(of(placed, settled));
    }

    private static List<WatchlistEntry> of(Watchlist list, Set<ListingId> rows) {
        return list.entries().stream().filter(entry -> rows.contains(entry.listing().id())).toList();
    }

    private WatchLanding.Shown shown() {
        WatchlistSettings settings = owner.settings();
        return new WatchLanding.Shown(owner.sections(), QuoteColumn.parse(settings.sortColumn()).orElse(null), Set.copyOf(settings.collapsedGroups()));
    }

    private WatchFlow flow() {
        return new WatchFlow(owner.view().node());
    }

    private WatchLanding landing() {
        String closed = owner.closed();
        if (owner.list() == null || closed != null && !stays()) return WatchLanding.nowhere(closed == null ? "" : closed);
        List<WatchFlow.Spot> rows = flow().rows(marks);
        WatchFlow.Spot at = rows.stream().filter(spot -> spot.holds(mouse.getY())).findFirst().orElse(null);
        // The titles of the columns stand for the first row.
        if (at == null && !rows.isEmpty() && mouse.getY() < rows.getFirst().top()) at = rows.getFirst();
        return WatchLanding.at(shown(), at == null ? null : at.row(), at != null && mouse.getY() >= (at.top() + at.bottom()) / 2, groups());
    }

    /** The entries of this list that are carried, in the order they have in the hand; also those that were picked up elsewhere and only stand here as well. */
    private List<WatchlistEntry> standing() {
        if (!stays()) return load.values().stream().flatMap(value -> there(value).stream()).toList();
        return load.values().stream().flatMap(value -> owner.list().entries().stream().filter(entry -> entry.listing().id().equals(value.listing().id()))).toList();
    }

    private List<WatchlistEntry> there(InstrumentTransfer value) {
        return owner.list().entriesOf(value.instrumentId(), value.resolved() ? value.instrument().isin() : value.instrumentId());
    }

    /** The groups they are in; empty as long as one of them does not stand here yet or leaves another list. */
    private Set<String> groups() {
        boolean here = stays() || !load.leaves() && load.values().stream().noneMatch(value -> there(value).isEmpty());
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
        if (below < EDGE && below > -EDGE) return FASTEST * Math.min(1, 1 - below / EDGE);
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
        if (load == null) return;
        event.consume();
        if (owner.view() == null) return;
        mouse = marks.sceneToLocal(event.getSceneX(), event.getSceneY());
        WatchLanding landing = landing();
        if (landing.possible()) {
            // The group it went into stays open.
            if (opened != null && opened.equals(landing.place().group())) opened = null;
            // In a list without groups that is sorted by a column nobody has chosen a place, so what stands here keeps its own.
            boolean chosen = landing.beside() != null || !owner.list().groups().isEmpty();
            land(load, chosen ? landing.place() : null, moves(event));
        }
        event.setDropCompleted(landing.possible());
        left();
    }

    /** @param place null for behind everything else, without moving what stands here already */
    private void land(InstrumentLoad load, WatchlistPlace place, boolean move) {
        if (place != null && unchanged(place)) return;
        String to = owner.list().id();
        List<InstrumentTransfer> values = load.values();
        if (move) move(load.from(), to, values.stream().map(value -> value.listing().id()).toList(), place, () -> arrived(to, values, place));
        else add(values.iterator(), to, place, () -> arrived(to, values, place));
    }

    private void move(String from, String to, List<ListingId> ids, WatchlistPlace place, Runnable done) {
        workspace.execute(new WorkspaceCommand.MoveWatchlistEntries(from, to, ids.stream().map(ListingId::value).toList(), place))
                .whenComplete((result, failure) -> Platform.runLater(done));
    }

    /** One after the other, so that they stand in the order in which they were carried. What stands here already goes to the place as well. */
    private void add(Iterator<InstrumentTransfer> values, String to, WatchlistPlace place, Runnable done) {
        if (!values.hasNext()) {
            done.run();
            return;
        }
        InstrumentTransfer value = values.next();
        List<ListingId> there = owner.list() == null || !owner.list().id().equals(to) ? List.of() : there(value).stream().map(entry -> entry.listing().id()).toList();
        Runnable next = () -> add(values, to, place, done);
        if (there.isEmpty()) stars.add(workspace, to, value, place, next);
        else if (place == null) next.run();
        else move(to, to, there, place, next);
    }

    /** They have their place; where that cannot be seen, a sentence says it. */
    private void arrived(String to, List<InstrumentTransfer> values, WatchlistPlace place) {
        Watchlist list = owner.list();
        if (list == null || !list.id().equals(to)) return;
        List<ListingId> entries = values.stream().flatMap(value -> there(value).stream()).map(entry -> entry.listing().id()).distinct().toList();
        owner.arrived(entries);
        String who = values.size() == 1 ? "„" + values.getFirst().label() + "“" : values.size() + " Werte", group = place == null ? "" : place.group();
        if (!list.groups().isEmpty() && owner.settings().collapsedGroups().contains(group)) {
            owner.notice(who + (values.size() == 1 ? " liegt" : " liegen") + " jetzt in „" + (group.isEmpty() ? WatchRow.UNGROUPED : group) + "“.");
        } else if (lifted(entries)) {
            owner.notice(who + (values.size() == 1 ? " steht oben, solange der Wert heute wichtig ist." : " stehen oben, solange sie heute wichtig sind."));
        }
    }

    /** Whether one of them is on screen, but not where it was put. */
    private boolean lifted(List<ListingId> entries) {
        Set<ListingId> settled = shown().settled();
        return owner.sections().stream().flatMap(section -> section.rows().stream()).map(WatchRow::listingId).anyMatch(id -> entries.contains(id) && !settled.contains(id));
    }
}
