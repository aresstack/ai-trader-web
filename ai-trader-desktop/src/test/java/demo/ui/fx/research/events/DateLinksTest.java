package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.events.CalendarUpcomingEvents;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.InstrumentLinks;
import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A position in a product reaches the dates of the company behind it. Invented data only. */
class DateLinksTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2027-01-18T11:00:00Z"), ZoneId.of("Europe/Berlin"));
    private static final Instrument SHARE = security("DE000TEST001", "Test AG");
    private static final Instrument OTHER_SHARE = security("DE000TEST002", "Test AG Vz.");
    private static final Instrument WARRANT = security("DE000TESTOS1", "Call Test AG");

    /** What is known about products, changed by the test. */
    private static final class Products implements ProductLinks {
        private ProductLink link = ProductLink.searching(WARRANT);
        private final List<Consumer<ProductLink>> listeners = new ArrayList<>();

        void learn(ProductLink known) {
            link = known;
            listeners.forEach(listener -> listener.accept(known));
        }

        @Override public ProductLink find(Instrument instrument) {
            return instrument.isin().equals(WARRANT.isin()) || instrument.id().equals(WARRANT.id()) ? link : ProductLink.itself(instrument);
        }
        @Override public List<ProductLink> on(Instrument underlying) { return List.of(); }
        @Override public Subscription onChange(Consumer<ProductLink> listener) {
            listeners.add(listener);
            return () -> listeners.remove(listener);
        }
        @Override public void learn(Instrument product, Instrument underlying, DerivativeTerms terms) { }
        @Override public void choose(Instrument product, Instrument underlying) { }
    }

    private static Instrument security(String isin, String name) {
        return new Instrument(isin, name, "", "", isin, "", null, List.of());
    }

    private static UsTickers tickers(java.util.concurrent.Executor worker) {
        return new UsTickers(instrument -> instrument.isin().equals(SHARE.isin()) ? Set.of("TESTA") : Set.of(), worker, CLOCK);
    }

    @Test void aWarrantShowsTheReportOfItsShareOnceItsUnderlyingIsKnown() {
        EventCalendar calendar = new EventCalendar(CLOCK);
        calendar.record(List.of(report("TESTA", 20), report("OTHER", 21)));
        Products products = new Products();
        DateLinks links = new DateLinks(() -> products, tickers(Runnable::run));
        CalendarUpcomingEvents upcoming = new CalendarUpcomingEvents(calendar, links, null);
        AtomicInteger heard = new AtomicInteger();
        upcoming.onChange(heard::incrementAndGet);

        // While the underlying is being looked up nothing is claimed about its report.
        assertTrue(upcoming.between(WARRANT, day(18), day(24)).isEmpty());
        assertFalse(links.of(WARRANT).settled());

        products.learn(products.link.to(SHARE, Optional.empty()));
        assertTrue(heard.get() > 0, "whoever shows a warning hears that it may have to change");
        List<UpcomingEvent> events = upcoming.between(WARRANT, day(18), day(24));
        assertEquals(List.of(day(20)), events.stream().map(UpcomingEvent::day).toList());
        assertEquals(UpcomingEvent.Type.REPORT, events.get(0).type());
        assertTrue(links.of(WARRANT).settled());
    }

    @Test void aSecurityLeadsToTheCompanyThatReportsAndNeverToTheLettersOfAGermanExchange() {
        Products products = new Products();
        DateLinks links = new DateLinks(() -> products, tickers(Runnable::run));
        Instrument listed = new Instrument("4711", "Test AG", "ETR", "EUR", SHARE.isin(), "", null, List.of(), "TSTG", "Aktie");
        assertEquals(EventSubject.company("TESTA", SHARE.isin(), "Test AG"), links.company(listed));
        assertEquals(EventSubject.company("", WARRANT.isin(), "Call Test AG"), links.company(WARRANT), "until its underlying is known a product has no reports");
        products.learn(products.link.to(SHARE, Optional.empty()));
        assertEquals("TESTA", links.company(WARRANT).symbol());
    }

    @Test void onlyACompanyAndAProductOnOneHaveReports() {
        Products products = new Products();
        DateLinks links = new DateLinks(() -> products, tickers(Runnable::run));
        Instrument index = new Instrument("INDEX", "Testindex", "", "", "DE000TEST900", "", null, List.of(), "", "Index");
        assertTrue(links.reports(SHARE));
        assertFalse(links.reports(index));
        products.learn(products.link.to(index, Optional.empty()));
        assertFalse(links.reports(WARRANT));
        products.learn(ProductLink.searching(WARRANT).between(List.of(index, SHARE)));
        assertTrue(links.reports(WARRANT), "a report is not ruled out while the share is possible");
    }

    @Test void whileTheUnderlyingIsAmbiguousEveryCandidateCounts() {
        Products products = new Products();
        products.learn(ProductLink.searching(WARRANT).between(List.of(SHARE, OTHER_SHARE)));
        InstrumentLinks.Link link = new DateLinks(() -> products, tickers(Runnable::run)).of(WARRANT);
        assertTrue(link.keys().containsAll(Set.of("DE000TESTOS1", "DE000TEST001", "TESTA", "DE000TEST002")), link.keys().toString());
        assertTrue(link.product());
    }

    @Test void theFirstQuestionForATickerWaitsForTheListsWithoutBlocking() {
        List<Runnable> queue = new ArrayList<>();
        DateLinks links = new DateLinks(ProductLinks::none, tickers(queue::add));
        AtomicInteger heard = new AtomicInteger();
        links.onChange(heard::incrementAndGet);

        assertEquals(Set.of("DE000TEST001"), links.of(SHARE).keys());
        assertFalse(links.of(SHARE).settled(), "the ticker is still being looked for");
        assertEquals(1, queue.size(), "asked once, however many rows want to know");

        queue.get(0).run();
        assertEquals(1, heard.get());
        assertEquals(Set.of("DE000TEST001", "TESTA"), links.of(SHARE).keys());
        assertTrue(links.of(SHARE).settled());
    }

    private static MarketEvent report(String ticker, int day) {
        return MarketEvent.earnings(EventSubject.company(ticker, "", ticker + " Inc."), EventTiming.us(day(day), MarketPhase.AFTER_CLOSE),
                EventStatus.CONFIRMED, EventSource.of("Testimport", CLOCK.instant()));
    }

    private static LocalDate day(int day) {
        return LocalDate.of(2027, 1, day);
    }
}
