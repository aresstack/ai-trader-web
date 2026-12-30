package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.WatchlistPlace;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * What happens when rows are let go at a point of a list, and how that is shown before. It is worked out from the rows on screen
 * alone, so the line under the mouse and the drop itself never disagree.
 *
 * @param place  where the rows go; null where nothing can be put
 * @param beside the row at whose edge a line shows the place; null for no line
 * @param below  whether that is its lower edge
 * @param into   the group that gets a frame because the rows join it, "" for those without one; null for no frame
 * @param words  what line and frame do not tell; empty for nothing
 */
record WatchLanding(WatchlistPlace place, WatchRow beside, boolean below, String into, String words) {
    /**
     * The list as it stands on screen.
     *
     * @param sorted the column that puts the rows in order; null for the user's own order
     * @param folded the groups whose rows are hidden
     */
    record Shown(List<WatchSection> sections, QuoteColumn sorted, Set<String> folded) {
        private boolean grouped() {
            return sections.stream().anyMatch(section -> section.head() != null);
        }

        /** Whether the user puts the rows in order himself; what is urgent stands above them. */
        private boolean own() {
            return sorted == null || sorted == QuoteColumn.URGENT;
        }

        /** Whether a row stands at the top for as long as it is urgent, wherever the user has put it. */
        private boolean lifted(WatchRow row) {
            return sorted == QuoteColumn.URGENT && row.raw(QuoteColumn.URGENT) != null;
        }

        /** The rows on screen that stand where the user has put them. */
        Set<ListingId> settled() {
            return sections.stream().flatMap(section -> section.rows().stream()).filter(row -> !lifted(row)).map(WatchRow::listingId).collect(Collectors.toSet());
        }

        private WatchSection of(WatchRow row) {
            return sections.stream().filter(section -> row.same(section.head()) || section.rows().contains(row)).findFirst().orElse(null);
        }

        private WatchSection of(String group) {
            return sections.stream().filter(section -> section.head() != null && section.head().group().equals(group)).findFirst().orElse(null);
        }
    }

    static WatchLanding nowhere(String why) {
        return new WatchLanding(null, null, false, null, why);
    }

    boolean possible() {
        return place != null;
    }

    /** The same place where the end of the list is out of sight: its line shows at the last row on screen. */
    WatchLanding above(WatchRow last) {
        return beside == null ? this : new WatchLanding(place, last, true, into, words);
    }

    /**
     * @param at    the row under the mouse; null below the last one
     * @param lower whether the mouse is on the lower half of it
     * @param from  the groups the rows are in as long as they stand on this list already; empty when they come from elsewhere
     */
    static WatchLanding at(Shown shown, WatchRow at, boolean lower, Set<String> from) {
        if (at == null) return behind(shown, from);
        WatchSection section = shown.of(at);
        if (section == null) return nowhere("");
        if (section.head() != null && WatchSection.isUrgent(section.head())) {
            // What comes from elsewhere joins the list all the same.
            return from.isEmpty() ? new WatchLanding(WatchlistPlace.END, null, false, null, WatchRow.UNGROUPED) : nowhere("„" + WatchSection.URGENT + "“ füllt sich selbst.");
        }
        if (at.isHead()) return shown.own() && !shown.folded().contains(at.group()) && !section.rows().isEmpty()
                ? new WatchLanding(new WatchlistPlace(at.group(), section.rows().getFirst().listingId()), at, true, joined(at.group(), from), "") : group(shown, at.group(), from);
        if (!shown.own()) return group(shown, section.head() == null ? null : section.head().group(), from);
        if (shown.lifted(at)) {
            // The user's own order begins behind the last urgent one: that is the nearest place there is.
            WatchRow last = section.rows().stream().filter(shown::lifted).reduce(at, (upper, below) -> below), first = next(section, last);
            return new WatchLanding(new WatchlistPlace("", first == null ? null : first.listingId()), last, true, null, "");
        }
        WatchRow before = lower ? next(section, at) : at;
        String group = section.head() == null ? "" : section.head().group();
        return new WatchLanding(new WatchlistPlace(group, before == null ? null : before.listingId()), at, lower, section.head() == null ? null : joined(group, from), "");
    }

    /** Below all rows: behind everything else, and where there are groups, in none of them. */
    private static WatchLanding behind(Shown shown, Set<String> from) {
        if (!shown.grouped()) {
            if (!shown.own()) return group(shown, null, from);
            List<WatchRow> rows = shown.sections().isEmpty() ? List.of() : shown.sections().getLast().rows();
            return new WatchLanding(WatchlistPlace.END, rows.isEmpty() ? null : rows.getLast(), true, rows.isEmpty() ? "" : null, "");
        }
        WatchSection none = shown.of("");
        if (none != null && (!shown.own() || shown.folded().contains(""))) return group(shown, "", from);
        if (none == null && !from.isEmpty() && from.equals(Set.of(""))) return nowhere("Steht schon ohne Gruppe.");
        WatchSection last = shown.sections().getLast();
        WatchRow lowest = shown.folded().contains(last.head().group()) || last.rows().isEmpty() ? last.head() : last.rows().getLast();
        return new WatchLanding(WatchlistPlace.END, lowest, true, none == null ? null : joined("", from), none == null ? WatchRow.UNGROUPED : "");
    }

    /** Where the place inside a group is not to be chosen, the rows only join it. Null for a list without groups. */
    private static WatchLanding group(Shown shown, String group, Set<String> from) {
        boolean there = !from.isEmpty() && (group == null || from.equals(Set.of(group)));
        if (there && !shown.own()) return nowhere("Sortiert nach „" + title(shown.sorted()) + "“, der Platz liegt fest.");
        if (there) return nowhere("Steht schon in „" + (group.isEmpty() ? WatchRow.UNGROUPED : group) + "“.");
        return new WatchLanding(WatchlistPlace.in(group), null, false, group == null ? "" : group, "");
    }

    private static String title(QuoteColumn sorted) {
        for (WatchOrder order : WatchOrder.values()) if (order != WatchOrder.OWN && order.by() == sorted) return order.label();
        return sorted.label();
    }

    /** The group as something to frame; null when the rows are in it anyway and only change their place. */
    private static String joined(String group, Set<String> from) {
        return from.equals(Set.of(group)) ? null : group;
    }

    private static WatchRow next(WatchSection section, WatchRow row) {
        int at = section.rows().indexOf(row) + 1;
        return at < section.rows().size() ? section.rows().get(at) : null;
    }
}
