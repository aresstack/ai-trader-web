package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.smart.SmartList;
import com.aresstack.aitrader.domain.Watchlist;
import demo.ui.fx.toolwindow.Icons;

/**
 * One entry in the choice of lists: a list of the user, or one that fills itself.
 *
 * @param automatic null for a list of the user
 * @param index     whether it follows an index
 * @param standard  whether every star of the program means this list
 */
record ListChoice(String id, String name, SmartList automatic, boolean index, boolean standard) {
    static ListChoice of(Watchlist list, boolean standard) {
        return new ListChoice(list.id(), list.name(), null, list.index().isPresent(), standard);
    }

    static ListChoice of(SmartList list) {
        return new ListChoice(list.id(), list.name(), list, false, false);
    }

    /** What tells the kinds of lists apart at a glance. Only the standard list has a star, so the star says which one it is. */
    String icon() {
        if (automatic == null) return standard ? Icons.STAR : index ? Icons.INDEX : Icons.LIST;
        return switch (id.substring(SmartList.PREFIX.length())) {
            case "depot" -> Icons.BRIEFCASE;
            case "recent" -> Icons.CLOCK;
            case "movers" -> Icons.LINE_CHART;
            case "reports" -> Icons.CALENDAR;
            case "ideas" -> Icons.BULB;
            default -> Icons.LIST;
        };
    }

    @Override public String toString() {
        return name;
    }
}
