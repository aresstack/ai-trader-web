package demo.ui.fx.header;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/**
 * Decides when the bell is due: once at every full and every half hour. A clock that was asleep over the
 * moment (a suspended computer, a stalled window) does not ring late.
 */
final class HalfHourChime {
    /** How long after the half hour a stroke still counts as on time. */
    private static final int LATEST_SECOND = 10;

    private LocalDateTime lastRung;

    /** True exactly once for each half hour, when asked within its first seconds. */
    boolean due(LocalDateTime now) {
        if (now.getMinute() % 30 != 0 || now.getSecond() > LATEST_SECOND) return false;
        LocalDateTime slot = now.truncatedTo(ChronoUnit.MINUTES);
        if (slot.equals(lastRung)) return false;
        lastRung = slot;
        return true;
    }
}
