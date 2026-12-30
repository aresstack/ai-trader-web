package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings;
import com.aresstack.aitrader.domain.WatchlistEntry;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/**
 * A run of rows below one head, in the order they are shown; the one section of a list without groups has no head.
 *
 * @param head null without groups
 */
record WatchSection(WatchRow head, List<WatchRow> rows) {
    /** The head of the values that need attention today, above the groups of a list. */
    static final String URGENT = "Heute wichtig";

    WatchSection {
        rows = List.copyOf(rows);
    }

    /** Whether the user can fold it: what needs attention always stays open. */
    boolean folds() {
        return head != null && !isUrgent(head);
    }

    static boolean isUrgent(WatchRow head) {
        return head.isHead() && URGENT.equals(head.group());
    }

    /**
     * Put the rows of a list in order: groups keep the place the user gave them, inside a group the chosen order counts, and
     * what is equal there stays in the user's own order.
     *
     * @param rows   in the user's own order
     * @param passes which rows are shown at all
     */
    static List<WatchSection> of(Collection<WatchRow> rows, WatchlistSettings settings, Predicate<WatchRow> passes) {
        QuoteColumn column = QuoteColumn.parse(settings.sortColumn()).orElse(null);
        List<WatchRow> shown = new ArrayList<>(rows.stream().filter(passes).toList());
        if (column != null) shown.sort(order(column, settings.sortAscending()));
        boolean grouped = rows.stream().anyMatch(row -> row.entry().grouped());
        if (!grouped) return shown.isEmpty() ? List.of() : List.of(new WatchSection(null, shown));

        List<WatchSection> sections = new ArrayList<>();
        if (column == QuoteColumn.URGENT) {
            List<WatchRow> urgent = shown.stream().filter(row -> row.raw(QuoteColumn.URGENT) != null).toList();
            if (!urgent.isEmpty()) sections.add(section(URGENT, urgent));
            shown.removeAll(urgent);
        }
        Map<String, List<WatchRow>> groups = new LinkedHashMap<>();
        for (WatchRow row : rows) if (row.entry().grouped()) groups.putIfAbsent(row.entry().group(), new ArrayList<>());
        groups.put("", new ArrayList<>());
        for (WatchRow row : shown) groups.get(row.entry().group()).add(row);
        groups.forEach((group, members) -> {
            if (!members.isEmpty()) sections.add(section(group, members));
        });
        return List.copyOf(sections);
    }

    /** Only the first rows of all sections together, e.g. the twenty values that move most. */
    static List<WatchSection> first(List<WatchSection> sections, int limit) {
        List<WatchSection> kept = new ArrayList<>();
        int room = limit;
        for (WatchSection section : sections) {
            if (room <= 0) break;
            if (section.rows().size() <= room) kept.add(section);
            else kept.add(section.head() == null ? new WatchSection(null, section.rows().subList(0, room)) : section(section.head().group(), section.rows().subList(0, room)));
            room -= section.rows().size();
        }
        return List.copyOf(kept);
    }

    private static WatchSection section(String group, List<WatchRow> rows) {
        return new WatchSection(WatchRow.head(group, rows.size()), rows);
    }

    private static Comparator<WatchRow> order(QuoteColumn column, boolean ascending) {
        Comparator<Object> values = QuoteColumn.order(ascending);
        return (left, right) -> values.compare(left.raw(column), right.raw(column));
    }

    /** Whether every word is found somewhere in what the row says: its name, its numbers, its hints, the user's note. */
    static Predicate<WatchRow> matching(String words) {
        List<String> wanted = List.of(words == null ? new String[0] : words.strip().toLowerCase(Locale.ROOT).split("\\s+"));
        if (wanted.isEmpty() || wanted.getFirst().isEmpty()) return row -> true;
        return row -> {
            WatchlistEntry entry = row.entry();
            StringBuilder text = new StringBuilder(String.join(" ", entry.instrumentName(), entry.wkn(), entry.isin(), entry.group()));
            row.value().hints().forEach(hint -> text.append(' ').append(hint.text()));
            text.append(' ').append(row.value().own().note());
            String all = text.toString().toLowerCase(Locale.ROOT);
            return wanted.stream().allMatch(all::contains);
        };
    }
}
