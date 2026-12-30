package demo.ui.fx.research.daily;

import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import demo.ui.fx.toolwindow.Icons;

/** The symbols of the reports, in the 24 pixel grid of {@link Icons}. */
final class DailyIcons {
    /** The sun above the horizon. */
    private static final String SUNRISE = "M3 18.5 H21 M7 18.5 A5 5 0 0 1 17 18.5 M12 10 V5.5 M5.8 12.3 L3.9 10.4 M18.2 12.3 L20.1 10.4";
    private static final String MOON = "M20 14.3 A8.3 8.3 0 1 1 9.7 4 A6.8 6.8 0 0 0 20 14.3 Z";
    /** Back to the beginning of a sentence, the counterpart of {@link Icons#SKIP_END}. */
    static final String SKIP_START = "M19 5 L9 12 L19 19 Z M5 5 V19";
    /** Two windows, one behind the other. */
    static final String WINDOWS = "M8 4.5 H20.5 V13.5 H8 Z M8 9 H3.5 V19.5 H16 V13.5 M8 7 H20.5";

    private DailyIcons() {
    }

    static String of(DailyKind kind) {
        return switch (kind) {
            case MORNING -> SUNRISE;
            case BEFORE_NEW_YORK -> Icons.BELL;
            case EVENING -> MOON;
            case WEEK -> Icons.CALENDAR;
        };
    }
}
