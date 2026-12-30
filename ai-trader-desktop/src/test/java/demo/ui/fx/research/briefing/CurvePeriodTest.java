package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.chart.ChartSpan;
import com.aresstack.aitrader.application.chart.VenueHours;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which days the small chart shows as "1 Tag" and "1 Woche": the rule of every chart, with a line instead of a single price. */
class CurvePeriodTest {
    private static final Listing XETRA = listing("ETR", "Demo Xetra", "EUR"), NEW_YORK = listing("NYSE", "Demo NYSE", "USD");

    private static Listing listing(String exchange, String venue, String currency) {
        return new Listing(new ListingId("L-" + exchange), "DEMO-X", exchange, venue, currency, BigDecimal.ONE);
    }

    /** What the curve shows at this moment when these are all the prices there are. */
    private static List<String> shown(CurvePeriod wanted, Listing listing, String now, String... prices) {
        List<Candle> all = Arrays.stream(prices).map(Instant::parse)
                .map(time -> new Candle(time, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.ONE)).toList();
        return ChartSpan.loadCurve(wanted.range(), wanted.step(), VenueHours.of(null, listing), Instant.parse(now), request -> {
            Instant from = request.startInstant(java.time.ZoneId.of("Europe/Berlin"));
            return new HistoricalDataSnapshot(listing, wanted.step(), all.stream().filter(candle -> !candle.time().isBefore(from)).toList(), null, null);
        }).candles().stream().map(candle -> candle.time().toString()).toList();
    }

    @Test void ofSeveralDaysTheLastOneIsShown() {
        assertEquals(List.of("2026-03-03T08:00:00Z", "2026-03-03T08:01:00Z"), shown(CurvePeriod.DAY, XETRA, "2026-03-03T08:01:30Z",
                "2026-03-02T09:00:00Z", "2026-03-02T15:00:00Z", "2026-03-03T08:00:00Z", "2026-03-03T08:01:00Z"));
    }

    @Test void theFirstPriceOfANewDayIsNoCourseYet() {
        assertEquals(List.of("2026-03-02T09:00:00Z", "2026-03-02T15:00:00Z"), shown(CurvePeriod.DAY, XETRA, "2026-03-03T08:00:30Z",
                "2026-03-02T09:00:00Z", "2026-03-02T15:00:00Z", "2026-03-03T08:00:00Z"));
        assertEquals(1, shown(CurvePeriod.DAY, XETRA, "2026-03-03T08:00:30Z", "2026-03-03T08:00:00Z").size());
        assertTrue(shown(CurvePeriod.DAY, XETRA, "2026-03-03T08:00:30Z").isEmpty());
    }

    @Test void anEveningInNewYorkGoesOnAfterMidnight() {
        String[] late = {"2026-03-02T21:00:00Z", "2026-03-02T23:30:00Z", "2026-03-03T00:30:00Z"};
        assertEquals(List.of(late), shown(CurvePeriod.DAY, NEW_YORK, "2026-03-03T00:31:00Z", late));
    }

    /** On a Sunday: from Friday back to Monday, not two days of the weekend and three others. */
    @Test void aWeekIsFiveTradingDays() {
        String[] prices = {"2026-02-26T09:00:00Z", "2026-02-27T09:00:00Z", "2026-03-02T09:00:00Z", "2026-03-03T09:00:00Z", "2026-03-04T09:00:00Z",
                "2026-03-05T09:00:00Z", "2026-03-06T15:00:00Z"};
        assertEquals(List.of(prices).subList(2, 7), shown(CurvePeriod.WEEK, XETRA, "2026-03-08T11:00:00Z", prices));
    }
}
