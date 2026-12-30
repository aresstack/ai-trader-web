package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/** How a share went since its signal, from invented closes. */
class SignalCourseTest {
    private static final LocalDate FIRST = LocalDate.of(2026, 11, 2);

    /** One close a day, counted up from 100. */
    private static DailySeries series(int days) {
        List<DailyBar> bars = IntStream.range(0, days).mapToObj(i -> new DailyBar(FIRST.plusDays(i), null, null, null, BigDecimal.valueOf(100 + i), null)).toList();
        Listing listing = new Listing(new ListingId("DEMO01@H"), "DEMO01", "H", "Heimat", "EUR", BigDecimal.ONE);
        return new DailySeries("XX0000000001", "DEMO01", "DMO", "Demo Eins", "DEMO01", listing, true, FIRST, bars, Instant.parse("2026-12-30T05:00:00Z"));
    }

    @Test void theCourseBeginsSomeWeeksBeforeTheSignalAndEndsNow() {
        SignalCourse.Prices prices = SignalCourse.Prices.of(series(50), FIRST.plusDays(49)).orElseThrow();
        SignalCourse course = prices.since(FIRST.plusDays(30)).orElseThrow();
        assertEquals(130, course.signal());
        assertEquals((149 / 130.0 - 1) * 100, course.since(), 1e-9);
        assertEquals(110, course.closes().getFirst(), "twenty trading days before");
        assertEquals(149, course.closes().getLast());
        assertEquals(FIRST.plusDays(49), course.newest());
        assertEquals("Demo Eins", prices.instrument().name());
        assertEquals("XX0000000001", prices.instrument().isin());
        // A signal of the first days has less before it.
        assertEquals(50, prices.since(FIRST.plusDays(3)).orElseThrow().closes().size());
    }

    @Test void aSignalOfTheNewestDayHasNoCourseYet() {
        SignalCourse.Prices prices = SignalCourse.Prices.of(series(50), FIRST.plusDays(49)).orElseThrow();
        assertNull(prices.since(FIRST.plusDays(49)).orElseThrow().since());
    }

    @Test void theDayThatIsStillTradedDoesNotCount() {
        SignalCourse.Prices prices = SignalCourse.Prices.of(series(50), FIRST.plusDays(48)).orElseThrow();
        assertEquals(FIRST.plusDays(48), prices.since(FIRST.plusDays(47)).orElseThrow().newest());
        assertEquals((148 / 147.0 - 1) * 100, prices.since(FIRST.plusDays(47)).orElseThrow().since(), 1e-9);
        assertTrue(SignalCourse.Prices.of(series(1), FIRST.minusDays(1)).isEmpty());
    }

    @Test void withoutTheDayOfTheSignalNothingIsShown() {
        assertTrue(SignalCourse.Prices.of(series(50), FIRST.plusDays(49)).orElseThrow().since(FIRST.minusDays(5)).isEmpty());
    }
}
