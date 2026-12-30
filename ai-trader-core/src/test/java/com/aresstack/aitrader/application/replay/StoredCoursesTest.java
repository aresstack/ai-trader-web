package com.aresstack.aitrader.application.replay;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HistoryGroup;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.replay.ReplayCourse;
import com.aresstack.aitrader.domain.replay.ReplayHappening;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StoredCoursesTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 20);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-03-20T15:00:00Z"), ZoneOffset.UTC);

    private static DailySeries demo(String isin, int days, boolean home) {
        List<DailyBar> bars = new ArrayList<>();
        for (int i = days - 1; i >= 0; i--) {
            BigDecimal price = BigDecimal.valueOf(100 + i % 7);
            bars.add(new DailyBar(TODAY.minusDays(i), price, price.add(BigDecimal.ONE), price.subtract(BigDecimal.ONE), price, i % 5 == 0 ? null : BigDecimal.TEN));
        }
        return new DailySeries(isin, "id-" + isin, "", "Demo " + isin, "", new Listing(new ListingId("l"), "id-" + isin, "ETR", "Xetra", "EUR", BigDecimal.ONE), home, TODAY.minusDays(days), bars, Instant.EPOCH);
    }

    private static HistoryGroup.Member member(String isin) {
        return new HistoryGroup.Member(isin, "Demo " + isin, HomeMarket.GERMANY);
    }

    private final DailyHistory history = new DailyHistory() {
        @Override public Optional<DailySeries> series(String isin, String name, HomeMarket market, int sessions) {
            throw new AssertionError("must not ask the broker");
        }

        @Override public Optional<DailySeries> stored(String isin, HomeMarket market) {
            return switch (isin) {
                case "DEMOLANG" -> Optional.of(demo(isin, 400, true));
                case "DEMOKURZ" -> Optional.of(demo(isin, 90, true));
                case "DEMOFREMD" -> Optional.of(demo(isin, 400, false));
                default -> Optional.empty();
            };
        }
    };

    private final StoredCourses courses = new StoredCourses(() -> Optional.of(history),
            () -> List.of(new HistoryGroup("a", "A", List.of(member("DEMOLANG"), member("DEMOKURZ"))),
                    new HistoryGroup("b", "B", List.of(member("DEMOFREMD"), member("DEMOLANG"), member("DEMOLEER")))),
            (isin, from, to) -> List.of(new ReplayHappening(from, "Zahlen")), CLOCK);

    @Test void everyShareCountsOnceAndOnlyFinishedDaysDo() {
        assertEquals(List.of("DEMOLANG", "DEMOKURZ", "DEMOFREMD", "DEMOLEER"), courses.entries().stream().map(ReplayLibrary.Entry::id).toList());
        ReplayCourse course = courses.course(courses.entries().get(0)).orElseThrow();
        assertEquals(399, course.size(), "today is not over yet");
        assertEquals(TODAY.minusDays(1), course.bar(course.size() - 1).day());
        assertEquals("Xetra", course.market());
        assertFalse(course.invented());
        assertEquals("Zahlen", courses.happenings(course, TODAY.minusDays(20), TODAY).get(0).text());
    }

    @Test void tooShortForeignOrMissingCoursesAreLeftOut() {
        for (int i = 1; i < 4; i++) assertTrue(courses.course(courses.entries().get(i)).isEmpty(), courses.entries().get(i).id());
        assertTrue(courses.course(new ReplayLibrary.Entry("DEMOFEHLT", "")).isEmpty());
    }

    @Test void withoutAStoreThereIsNothing() {
        assertEquals(List.of(), new StoredCourses(Optional::empty, List::of, (isin, from, to) -> List.of(), CLOCK).entries());
    }
}
