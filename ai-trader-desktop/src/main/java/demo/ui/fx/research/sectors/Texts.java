package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.analysis.research.sectors.Period;

/** How periods read in the windows of the sectors and the map. */
final class Texts {
    private Texts() {
    }

    /** The column of a period: the day is "Heute", as everywhere in the program. */
    static String title(Period period) {
        return period == Period.DAY ? "Heute" : period.title();
    }

    /** Within a sentence, e.g. "in einer Woche". */
    static String within(Period period) {
        return switch (period) {
            case DAY -> "heute";
            case WEEK -> "in einer Woche";
            case MONTH -> "in einem Monat";
            case QUARTER -> "in drei Monaten";
        };
    }
}
