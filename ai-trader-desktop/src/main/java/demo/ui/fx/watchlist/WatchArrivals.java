package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.WatchlistPlace;
import demo.ui.fx.dnd.InstrumentLoad;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;

import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.List;
import java.util.Queue;
import java.util.Set;

/**
 * Puts values on the list of a window, whether they were dropped or typed, and shows what became of them: their rows are marked, and
 * where they do not stand at the place the user has given them a sentence says where they are.
 */
final class WatchArrivals {
    /** The window around it. */
    interface Owner {
        /** The list on screen; null without one. */
        Watchlist list();

        /** Its rows as they stand on screen. */
        List<WatchSection> sections();

        /** The order the rows stand in, and which groups are folded. */
        WatchlistSettings settings();

        /** These values have just arrived: mark them. */
        void arrived(List<ListingId> entries);

        void fold(String group, boolean folded);

        /** Bring the list with this id into the window. */
        void show(String list);

        void notice(String text);

        /** The list as it stands on screen. */
        default WatchLanding.Shown shown() {
            return new WatchLanding.Shown(sections(), QuoteColumn.parse(settings().sortColumn()).orElse(null), Set.copyOf(settings().collapsedGroups()));
        }
    }

    private final FxWorkspace workspace;
    private final Stars stars;
    private final Owner owner;
    /** What was typed and is not on its list yet; the broker is asked about the first one. */
    private final Queue<Runnable> typed = new ArrayDeque<>();

    WatchArrivals(FxWorkspace workspace, Stars stars, Owner owner) {
        this.workspace = workspace;
        this.stars = stars;
        this.owner = owner;
    }

    /** The entries with which a value stands on the list on screen, on whatever venue. */
    List<WatchlistEntry> there(InstrumentTransfer value) {
        return owner.list().entriesOf(value.instrumentId(), value.resolved() ? value.instrument().isin() : value.instrumentId());
    }

    /**
     * What was dropped gets its place.
     *
     * @param place null for behind everything else, without moving what stands here already
     * @param move  whether the values leave the list they come from
     */
    void put(InstrumentLoad load, WatchlistPlace place, boolean move) {
        String to = owner.list().id();
        List<InstrumentTransfer> values = load.values();
        Runnable done = () -> arrived(to, values, false);
        if (move) move(load.from(), to, values.stream().map(value -> value.listing().id()).toList(), place, done);
        else add(values.iterator(), to, place, done);
    }

    /**
     * What was typed joins the list that was on screen then, behind everything that was typed before it, however long the broker
     * takes for each.
     *
     * @param group the group it was typed for; null for behind everything else
     * @param done  told when it stands there or did not work
     */
    void typed(InstrumentTransfer value, String group, Runnable done) {
        String to = owner.list().id();
        typed.add(() -> typed(value, to, group, done));
        if (typed.size() == 1) typed.element().run();
    }

    private void typed(InstrumentTransfer value, String to, String group, Runnable done) {
        List<WatchlistEntry> there = shows(to) ? there(value) : List.of();
        boolean known = group == null ? !there.isEmpty() : there.stream().anyMatch(entry -> entry.group().equals(group));
        add(List.of(value).iterator(), to, group == null || known ? null : WatchlistPlace.in(group), () -> {
            arrived(to, List.of(value), known);
            done.run();
            typed.remove();
            if (!typed.isEmpty()) typed.element().run();
        });
    }

    /**
     * Many at once, each into the group it carries. The window shows the list they went to, and the groups they are in open, so
     * that nobody has to look for them.
     *
     * @param name what the list is called when it is made for them; null when there is one with this id
     */
    void many(String to, String name, List<WatchlistEntry> entries) {
        workspace.execute(new WorkspaceCommand.AddManyToWatchlist(to, name, entries)).whenComplete((result, failure) -> Platform.runLater(() -> {
            if (failure != null || !result.ok()) return;
            owner.show(to);
            if (!shows(to)) return;
            if (!owner.list().groups().isEmpty()) entries.stream().map(WatchlistEntry::group).distinct()
                    .filter(owner.settings().collapsedGroups()::contains).toList().forEach(group -> owner.fold(group, false));
            owner.arrived(entries.stream().map(entry -> entry.listing().id()).toList());
        }));
    }

    private void move(String from, String to, List<ListingId> ids, WatchlistPlace place, Runnable done) {
        workspace.execute(new WorkspaceCommand.MoveWatchlistEntries(from, to, ids.stream().map(ListingId::value).toList(), place))
                .whenComplete((result, failure) -> Platform.runLater(done));
    }

    /** One after the other, so that they stand in the order in which they came. What stands here already goes to the place as well. */
    private void add(Iterator<InstrumentTransfer> values, String to, WatchlistPlace place, Runnable done) {
        if (!values.hasNext()) {
            done.run();
            return;
        }
        InstrumentTransfer value = values.next();
        List<ListingId> there = shows(to) ? there(value).stream().map(entry -> entry.listing().id()).toList() : List.of();
        Runnable next = () -> add(values, to, place, done);
        if (there.isEmpty()) stars.add(workspace, to, value, place, next);
        else if (place == null) next.run();
        else move(to, to, there, place, next);
    }

    private boolean shows(String list) {
        return owner.list() != null && owner.list().id().equals(list);
    }

    /** @param known whether nothing has changed, because the value stood there before */
    private void arrived(String to, List<InstrumentTransfer> values, boolean known) {
        if (!shows(to)) return;
        List<WatchlistEntry> entries = values.stream().flatMap(value -> there(value).stream()).distinct().toList();
        if (entries.isEmpty()) return;
        List<ListingId> ids = entries.stream().map(entry -> entry.listing().id()).toList();
        owner.arrived(ids);
        boolean one = values.size() == 1;
        String who = one ? "„" + entries.getFirst().instrumentName() + "“" : values.size() + " Werte";
        String folded = owner.list().groups().isEmpty() ? null : entries.stream().map(WatchlistEntry::group)
                .filter(owner.settings().collapsedGroups()::contains).map(group -> group.isEmpty() ? WatchRow.UNGROUPED : group).findFirst().orElse(null);
        if (known) owner.notice(who + " steht schon hier" + (folded == null ? "." : ", in „" + folded + "“."));
        else if (folded != null) owner.notice(who + (one ? " liegt" : " liegen") + " jetzt in „" + folded + "“.");
        else if (lifted(ids)) owner.notice(who + (one ? " steht oben, solange der Wert heute wichtig ist." : " stehen oben, solange sie heute wichtig sind."));
    }

    /** Whether one of them is on screen, but not where it was put. */
    private boolean lifted(List<ListingId> entries) {
        Set<ListingId> settled = owner.shown().settled();
        return owner.sections().stream().flatMap(section -> section.rows().stream()).map(WatchRow::listingId).anyMatch(id -> entries.contains(id) && !settled.contains(id));
    }
}
