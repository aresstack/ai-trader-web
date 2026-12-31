package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarScope;
import com.aresstack.aitrader.application.events.CalendarSelection;
import com.aresstack.aitrader.application.events.CalendarText;

/**
 * What stands in place of the days when none of them has a date of what is chosen: what was looked for in vain, when the
 * next one is, and the one button that leads on.
 */
record EmptyPage(String sentence, Step step) {
    /** What the button does. */
    enum Step {
        NOTHING(""), THERE("Dorthin"), IMPORTANT("Wichtiges zeigen"), ALL("Alle zeigen"), UNFILTERED("Filter entfernen");

        private final String label;

        Step(String label) {
            this.label = label;
        }

        String label() {
            return label;
        }
    }

    /**
     * @param page a page without any chosen date
     * @param next the next date of what is chosen after its days; null when none is known
     */
    static EmptyPage of(EventPage page, CalendarItem next) {
        CalendarSelection selection = page.selection();
        String when = switch (page.layout()) {
            case WEEK -> "In dieser Woche";
            case LIST -> "In diesen Wochen";
            case MONTH -> "In diesem Monat";
        };
        String from = CalendarScope.from(page.scope()), missing = when + (selection == CalendarSelection.MINE ? " hat keiner deiner Werte " : selection == CalendarSelection.REPORTS ? " sind " : " ist ")
                + (from.isEmpty() ? "" : from + " ") + missing(selection);
        int smaller = selection == CalendarSelection.IMPORTANT ? page.within().size() : 0;
        if (smaller > 0) return new EmptyPage(missing + ", nur " + (smaller == 1 ? "ein kleinerer" : smaller + " kleinere") + ".", Step.ALL);
        if (next != null) {
            String title = next.group().security() ? next.title() + ", " + next.group().label() : next.title();
            return new EmptyPage(missing + ". Als Nächstes: " + title + " " + CalendarText.on(next, page.today()) + ".", Step.THERE);
        }
        return new EmptyPage(missing + ".", selection == CalendarSelection.MINE ? Step.IMPORTANT : page.scope().everything() ? Step.NOTHING : Step.UNFILTERED);
    }

    private static String missing(CalendarSelection selection) {
        return switch (selection) {
            case MINE -> "einen Termin";
            case IMPORTANT -> "kein wichtiger Termin bekannt";
            case REPORTS -> "keine Quartalszahlen bekannt";
            case ECONOMY -> "kein Termin von Notenbank oder Konjunktur bekannt";
            case DIVIDENDS -> "keine Dividende bekannt";
            case COMPANY -> "kein weiterer Firmentermin bekannt";
            case EXPIRY -> "kein Verfallstag bekannt";
            case ALL -> "kein Termin bekannt";
        };
    }
}
