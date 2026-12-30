package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.pullback.PullbackList;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Which falls stand in the table, in which order, and which of them is looked at. Rules only, nothing is drawn here. */
final class PullbackRows {
    /** What is shown as −5,0 % belongs to the falls of 5 % and more. */
    private static final double ROUNDING = 0.05;
    /** A list that has just been chosen is put in order while it fills, wherever the mouse is. */
    private static final Duration YOUNG = Duration.ofSeconds(3);

    private PullbackRows() {
    }

    /**
     * @param smallest  falls smaller than this many percent are left out
     * @param dismissed whether the ones the user dismissed stay
     */
    static List<Pullback> wanted(List<Pullback> rows, double smallest, boolean dismissed) {
        return rows.stream().filter(row -> dismissed || !row.dismissed()).filter(row -> smallest <= 0 || -row.drop().percent() >= smallest - ROUNDING).toList();
    }

    /**
     * Whether the rows keep their places. The rows of another span or market never do: theirs was the order of other
     * figures.
     *
     * @param filled  for how long there have been rows of the present choice; null when these are the first
     * @param pointed whether the user's mouse is at work in the table
     * @param menu    whether the menu of a row is open
     */
    static boolean stay(Duration filled, boolean pointed, boolean menu) {
        return filled != null && (menu || pointed && filled.compareTo(YOUNG) > 0);
    }

    /**
     * The next rows in the order of the present ones, and what is new at the end: while the user points at the
     * table, no row moves away under the mouse.
     */
    static List<Pullback> held(List<Pullback> present, List<Pullback> next) {
        Map<String, Pullback> left = new LinkedHashMap<>();
        for (Pullback row : next) left.put(row.isin(), row);
        List<Pullback> rows = new ArrayList<>();
        for (Pullback row : present) {
            Pullback now = left.remove(row.isin());
            if (now != null) rows.add(now);
        }
        rows.addAll(left.values());
        return rows;
    }

    /**
     * What stands in place of the rows when there is a price for every share and none has fallen.
     *
     * @param today whether the newest prices are from today; on a Sunday they are from Friday
     */
    static String none(int shares, PullbackSpan span, boolean today) {
        String when = span != PullbackSpan.TODAY || today ? span.phrase() : "am letzten Handelstag";
        return shares == 1 ? "Die Aktie ist " + when + " nicht gefallen." : "Keine dieser " + shares + " Aktien ist " + when + " gefallen.";
    }

    static Optional<Pullback> find(List<Pullback> rows, String isin) {
        return rows.stream().filter(row -> row.isin().equalsIgnoreCase(isin)).findFirst();
    }

    /**
     * What to look at when nobody has picked anything: the security of the other windows if it has really fallen, else the
     * fall most worth a look, else the largest one.
     */
    static Optional<Pullback> first(PullbackList list, List<Pullback> shown, String focus) {
        if (shown.isEmpty()) return Optional.empty();
        Optional<Pullback> focused = focus == null || focus.isBlank() ? Optional.empty() : find(shown, focus).filter(row -> !row.slight());
        return focused.or(() -> list.with(shown).interesting(1).stream().findFirst()).or(() -> Optional.of(shown.getFirst()));
    }

    /** What to look at once this one leaves the table: the one below it, at the end the one above. */
    static Optional<Pullback> beside(List<Pullback> rows, String isin) {
        for (int i = 0; i < rows.size(); i++) {
            if (!rows.get(i).isin().equalsIgnoreCase(isin)) continue;
            return i + 1 < rows.size() ? Optional.of(rows.get(i + 1)) : i > 0 ? Optional.of(rows.get(i - 1)) : Optional.empty();
        }
        return Optional.empty();
    }
}
