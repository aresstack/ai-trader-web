package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.ideas.IdeaFacts;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;
import com.aresstack.aitrader.domain.ideas.IdeaDate;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Which dates of the calendar an idea hears about. */
class IdeaDatesTest {
    private static final Instant NOW = Instant.parse("2027-01-04T10:00:00Z");
    private static final LocalDate MONDAY = LocalDate.of(2027, 1, 4);
    private static final EventSubject COMPANY = EventSubject.company("DMC", "DE000DEMO109", "Demo Chemie AG");

    private static MarketEvent dated(EventKind kind, LocalDate day, String words) {
        return MarketEvent.of(kind, COMPANY, EventTiming.on(day, MarketPhase.UNKNOWN, MarketSession.BERLIN).withRawText(words), EventStatus.CONFIRMED, EventSource.of("Demo", NOW));
    }

    @Test void aSplitOrNewSharesInsideTheIdeasTimeAreCriticalAndCalledByTheirName() {
        Clock clock = Clock.fixed(NOW, ZoneId.of("Europe/Berlin"));
        EventCalendar calendar = new EventCalendar(clock);
        calendar.record(List.of(dated(EventKind.CAPITAL_MEASURE, MONDAY.plusDays(2), "Kapitalerhöhung mit Bezugsrecht"), dated(EventKind.STOCK_SPLIT, MONDAY.plusDays(3), ""),
                dated(EventKind.EARNINGS_RELEASE, MONDAY.plusDays(4), "Dreikönigstreffen"), dated(EventKind.GENERAL_MEETING, MONDAY.plusDays(5), ""),
                dated(EventKind.STOCK_SPLIT, MONDAY.plusDays(40), "Aktiensplit 5:1")));
        ResearchServices services = new ResearchServices();
        services.provide(EventCalendar.class, calendar);

        IdeaFacts.Dates dates = new MarketFacts(null, () -> false, services, null, null, clock)
                .dates(new IdeaSecurity("DE000DEMO109", "", "DMC", "Demo Chemie AG", "EUR", "de", ""), MONDAY, MONDAY.plusDays(14));

        assertEquals(List.of(new IdeaDate(MONDAY.plusDays(2), "Kapitalerhöhung mit Bezugsrecht", true), new IdeaDate(MONDAY.plusDays(3), "Aktiensplit", true),
                new IdeaDate(MONDAY.plusDays(4), "Quartalszahlen", true), new IdeaDate(MONDAY.plusDays(5), "Hauptversammlung", false)), dates.dates());
        assertEquals(MONDAY.plusDays(4), dates.nextReport());
    }
}
