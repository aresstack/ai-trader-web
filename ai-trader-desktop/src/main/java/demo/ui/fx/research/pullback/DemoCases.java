package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.adapter.demo.app.DemoSetbacks;
import com.aresstack.aitrader.application.pullback.CauseCandidate;
import com.aresstack.aitrader.application.pullback.CauseSource;
import com.aresstack.aitrader.application.pullback.CauseSources;
import com.aresstack.aitrader.domain.pullback.CauseReport;
import com.aresstack.aitrader.domain.pullback.PullbackStock;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

/** The invented reasons of the demo mode, told to the radar like the headlines of a real source. */
final class DemoCases {
    private static final String NEWS = "Demo-Nachrichten";
    private static final ZoneId GERMANY = ZoneId.of("Europe/Berlin");

    private DemoCases() {
    }

    /** Why the invented shares fell; a report opens inside the program like one of the broker's. */
    static CauseSource stories(Clock clock) {
        DemoSetbacks setbacks = new DemoSetbacks(clock);
        return new CauseSource() {
            @Override public String name() {
                return NEWS;
            }

            @Override public Effort effort() {
                return Effort.NONE;
            }

            @Override public Answer reports(PullbackStock stock, Instant from, Instant until) {
                return Answer.of(setbacks.about(stock.isin(), from, until).stream()
                        .map(story -> CauseCandidate.headline(CauseReport.at(CauseSources.BROKER + story.id(), story.headline(), NEWS, story.at(), GERMANY, "", "de", true))).toList());
            }
        };
    }
}
