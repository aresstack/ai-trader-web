package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.UnderlyingId;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The list "Offene Positionen" reaches the underlying of a derivative position. Synthetic data only. */
class PositionSubjectsTest {
    private Instant now = Instant.parse("2027-01-18T11:00:00Z");
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return ZoneId.of("Europe/Berlin"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };
    private static final InstrumentRef SHARE = new InstrumentRef("TESTSHARE", "", "DE000TEST001", "Test AG");
    private static final List<AccountPosition> CERTIFICATE = List.of(new AccountPosition("TESTCERT", BigDecimal.TEN, BigDecimal.ONE, BigDecimal.TEN));

    @Test void aCertificatePositionShowsTheReportOfItsUnderlyingOnceResolved() {
        EventCalendar calendar = new EventCalendar(clock);
        calendar.record(List.of(
                MarketEvent.earnings(EventSubject.company("TESTA", "DE000TEST001", "Test AG"), EventTiming.us(LocalDate.of(2027, 1, 20), MarketPhase.AFTER_CLOSE),
                        EventStatus.UNKNOWN, EventSource.of("Testimport", now)),
                MarketEvent.earnings(EventSubject.company("OTHER", "DE000TEST002", "Andere AG"), EventTiming.us(LocalDate.of(2027, 1, 21), MarketPhase.AFTER_CLOSE),
                        EventStatus.UNKNOWN, EventSource.of("Testimport", now))));
        List<Runnable> queue = new ArrayList<>();
        AtomicInteger reloads = new AtomicInteger();
        calendar.onChange(changes -> reloads.incrementAndGet());
        PositionSubjects subjects = new PositionSubjects(product -> UnderlyingLink.unique(product, new UnderlyingId("ISIN:DE000TEST001"), SHARE, "Test"),
                queue::add, clock, calendar::groupsChanged);
        calendar.registerGroup(EventsFeature.POSITIONS, () -> subjects.keys(CERTIFICATE));
        EventQuery own = EventQuery.between(LocalDate.of(2027, 1, 18), LocalDate.of(2027, 1, 24)).forSubjects(calendar.group(EventsFeature.POSITIONS));

        // Nothing blocks and nothing is guessed while the resolution is under way.
        assertTrue(calendar.entries(own).isEmpty());
        assertEquals(1, queue.size());
        subjects.keys(CERTIFICATE);
        assertEquals(1, queue.size());

        queue.get(0).run();
        assertEquals(1, reloads.get());
        var entries = calendar.entries(EventQuery.between(LocalDate.of(2027, 1, 18), LocalDate.of(2027, 1, 24)).forSubjects(calendar.group(EventsFeature.POSITIONS)));
        assertEquals(List.of("TESTA"), entries.stream().map(entry -> entry.subject().symbol()).toList());
    }

    @Test void anAmbiguousUnderlyingCountsWithAllCandidatesAndAnUnknownOneIsAskedAgainLater() {
        AtomicInteger asked = new AtomicInteger();
        boolean[] found = {false};
        var both = new UnderlyingLink(new InstrumentRef("TESTCERT", "", "", ""), UnderlyingLink.Resolution.AMBIGUOUS, Optional.empty(), List.of(
                new UnderlyingLink.Candidate(new UnderlyingId("ISIN:DE000TEST001"), SHARE),
                new UnderlyingLink.Candidate(new UnderlyingId("WKN:TEST02"), new InstrumentRef("TESTSHARE2", "TEST02", "", "Test AG Vz"))), "Test");
        PositionSubjects subjects = new PositionSubjects(product -> {
            asked.incrementAndGet();
            if (!found[0]) throw new IllegalStateException("Seite nicht lesbar");
            return both;
        }, Runnable::run, clock, () -> { });

        assertEquals(Set.of("TESTCERT"), subjects.keys(CERTIFICATE));
        subjects.keys(CERTIFICATE);
        assertEquals(1, asked.get());

        found[0] = true;
        now = now.plus(PositionSubjects.RETRY);
        subjects.keys(CERTIFICATE);
        assertEquals(2, asked.get());
        assertEquals(Set.of("TESTCERT", "DE000TEST001", "TESTSHARE", "TEST02", "TESTSHARE2"), subjects.keys(CERTIFICATE));
        assertEquals(2, asked.get());
    }
}
