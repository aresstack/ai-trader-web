package demo.ui.fx.chart.events;

import com.aresstack.aitrader.application.chart.ChartEvents;
import com.aresstack.aitrader.domain.Instrument;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

/**
 * Reads what the marks of a chart still lack, but only once a chart stays on a security: whoever leafs through a list
 * causes no reading. What was asked for is not asked for again for a while, whether it was found or not.
 */
final class Settled {
    private static final Duration AGAIN = Duration.ofMinutes(20);

    private final ChartEvents charts;
    private final Executor later;
    private final Clock clock;
    private final Map<String, Instant> asked = new ConcurrentHashMap<>();

    /** @param later runs what it is given after the time a chart has to stay on a security */
    Settled(ChartEvents charts, Executor later, Clock clock) {
        this.charts = charts;
        this.later = later;
        this.clock = clock;
    }

    /**
     * @param charted the security of the chart
     * @param what    names the reading; each is done once in a while
     */
    void read(Instrument charted, String what, Runnable reading) {
        Instant now = clock.instant();
        Instant before = asked.putIfAbsent(what, now);
        if (before != null) {
            if (Duration.between(before, now).compareTo(AGAIN) < 0 || !asked.replace(what, before, now)) return;
        }
        later.execute(() -> {
            if (!charts.onScreen(charted)) {
                asked.remove(what);
                return;
            }
            try {
                reading.run();
            } catch (RuntimeException unavailable) {
                // The marks of this kind stay away; whoever shows the figures themselves says why.
                System.getLogger(Settled.class.getName()).log(System.Logger.Level.DEBUG, "Nicht gelesen: " + what, unavailable);
            }
        });
    }
}
