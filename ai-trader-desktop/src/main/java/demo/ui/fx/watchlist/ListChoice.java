package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.smart.SmartList;
import com.aresstack.aitrader.domain.Watchlist;
import demo.ui.fx.toolwindow.Icons;

/**
 * One entry in the choice of lists: a list of the user, or one that fills itself.
 *
 * @param automatic null for a list of the user
 */
record ListChoice(String id, String name, SmartList automatic) {
    static ListChoice of(Watchlist list) {
        return new ListChoice(list.id(), list.name(), null);
    }

    static ListChoice of(SmartList list) {
        return new ListChoice(list.id(), list.name(), list);
    }

    /** What tells the lists that fill themselves apart at a glance; null for a list of the user. */
    String icon() {
        if (automatic == null) return null;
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
