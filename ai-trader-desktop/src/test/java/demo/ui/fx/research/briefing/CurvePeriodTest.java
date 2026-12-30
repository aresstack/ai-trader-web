package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.chart.VenueHours;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which day the small chart shows as "1 Tag". */
class CurvePeriodTest {
    private static final VenueHours XETRA = hours("ETR", "Demo Xetra", "EUR"), NEW_YORK = hours("NYSE", "Demo NYSE", "USD");

    private static VenueHours hours(String exchange, String venue, String currency) {
        return VenueHours.of(null, new Listing(new ListingId("L-" + exchange), "DEMO-X", exchange, venue, currency, BigDecimal.ONE));
    }

    private static List<PriceCurve.Point> points(String... times) {
        return Arrays.stream(times).map(time -> new PriceCurve.Point(Instant.parse(time), 100)).toList();
    }

    @Test void ofSeveralDaysTheLastOneIsShown() {
        List<PriceCurve.Point> found = CurvePeriod.DAY.cut(points("2026-03-02T09:00:00Z", "2026-03-02T15:00:00Z", "2026-03-03T08:00:00Z", "2026-03-03T08:01:00Z"), XETRA);
        assertEquals(points("2026-03-03T08:00:00Z", "2026-03-03T08:01:00Z"), found);
    }

    @Test void theFirstPriceOfANewDayIsNoCourseYet() {
        List<PriceCurve.Point> found = CurvePeriod.DAY.cut(points("2026-03-02T09:00:00Z", "2026-03-02T15:00:00Z", "2026-03-03T08:00:00Z"), XETRA);
        assertEquals(points("2026-03-02T09:00:00Z", "2026-03-02T15:00:00Z"), found);
        assertEquals(1, CurvePeriod.DAY.cut(points("2026-03-03T08:00:00Z"), XETRA).size());
        assertTrue(CurvePeriod.DAY.cut(List.of(), XETRA).isEmpty());
    }

    @Test void anEveningInNewYorkGoesOnAfterMidnight() {
        List<PriceCurve.Point> late = points("2026-03-02T21:00:00Z", "2026-03-02T23:30:00Z", "2026-03-03T00:30:00Z");
        assertEquals(late, CurvePeriod.DAY.cut(late, NEW_YORK));
    }
}
