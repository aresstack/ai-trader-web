package com.aresstack.aitrader.application.news.reaction;

import com.aresstack.aitrader.application.news.reaction.NewsReactions.Question;
import com.aresstack.aitrader.application.news.story.NewsReport;
import com.aresstack.aitrader.application.news.story.NewsStory;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.news.NewsKind;
import com.aresstack.aitrader.domain.news.NewsTimePrecision;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

import static com.aresstack.aitrader.application.news.reaction.PriceCourseTest.BERLIN;
import static com.aresstack.aitrader.application.news.reaction.PriceCourseTest.NEW_YORK;
import static com.aresstack.aitrader.application.news.reaction.PriceCourseTest.XETRA;
import static com.aresstack.aitrader.application.news.reaction.PriceCourseTest.at;
import static com.aresstack.aitrader.application.news.reaction.PriceCourseTest.steps;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which prices are asked for, and in which order. The broker of this test is a list of invented prices; nothing is read by itself. */
class NewsReactionsTest {
    private static final Listing TRADEGATE = new Listing(new ListingId("DEMO.TDG"), "DEMO", "TDG", "Tradegate", "EUR", BigDecimal.ONE);

    /** Every question that reached the broker. */
    private final List<String> asked = new ArrayList<>();
    private Instant now = at("15 12:00");
    private Listing home = XETRA, beside;
    private Function<Instant, Double> price = steps("15 10:00", 95);
    private RuntimeException failure;

    private final NewsReactions reactions = new NewsReactions(new NewsReactions.Prices() {
        @Override public Optional<Place> home(String security) {
            asked.add(security);
            if (failure != null) throw failure;
            return Optional.ofNullable(home).map(listing -> new Place(null, listing));
        }

        @Override public Optional<Place> beside(String security, Place home) {
            asked.add(security + " daneben");
            return Optional.ofNullable(beside).map(listing -> new Place(null, listing));
        }

        @Override public HistoricalDataSnapshot candles(Listing listing, HistoryRequest request) {
            asked.add(listing.venue() + " " + request.period());
            List<Candle> candles = new ArrayList<>();
            for (LocalDate day = request.startDate(); !day.isAfter(LocalDate.of(2026, 12, 18)); day = day.plusDays(1)) {
                if (day.getDayOfWeek().getValue() > 5 || day.getMonthValue() != 12) continue;
                String number = day.toString().substring(8);
                if (request.period() == AggregationPeriod.ONE_DAY) {
                    BigDecimal close = BigDecimal.valueOf(price.apply(at(number + " 17:30")));
                    if (!day.atStartOfDay(BERLIN).toInstant().isAfter(now)) candles.add(new Candle(day.atStartOfDay(BERLIN).toInstant(), close, close, close, close, 1));
                    continue;
                }
                String hours = listing == XETRA ? " 09:00-17:30" : listing == NEW_YORK ? " 15:30-22:00" : " 07:30-22:00";
                candles.addAll(PriceCourseTest.candles(request.period(), now, price, number + hours));
            }
            return new HistoricalDataSnapshot(listing, request.period(), candles, null, null);
        }
    }, new Clock() {
        @Override public ZoneId getZone() {
            return BERLIN;
        }

        @Override public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override public Instant instant() {
            return now;
        }
    }, BERLIN, null);

    private static Question question(String security, String time) {
        return new Question(security, at(time), true);
    }

    /** Reads everything that is missing and says what was asked for. */
    private List<String> read() {
        asked.clear();
        for (int k = 0; k < 100; k++) if (!reactions.step()) return List.copyOf(asked);
        throw new AssertionError("Never done: " + asked);
    }

    @Test void oneQuestionAnswersAllReportsOfTheseDays() {
        Question early = question("DEMO", "14 12:00"), late = question("DEMO", "15 10:00");
        assertTrue(reactions.answer(late).isEmpty());
        reactions.show(this, List.of(early, late));
        assertEquals(List.of("DEMO", "Xetra 5m"), read());
        assertEquals(-5, reactions.answer(late).orElseThrow().hour(), 0.001);
        assertEquals(0, reactions.answer(early).orElseThrow().day(), 0.001);
        assertEquals(-5, reactions.answer(late).orElseThrow().first(), 0.001);
        assertEquals(-5, reactions.answer(early).orElseThrow().since(), 0.001);
        // Only the candles are read again, and only once they are old.
        assertEquals(List.of(), read());
        now = now.plus(Duration.ofMinutes(5));
        assertEquals(List.of("Xetra 5m"), read());
    }

    @Test void olderReportsNeedLongerCandles() {
        reactions.show(this, List.of(question("DEMO", "15 10:00"), question("DEMO", "09 12:00"), question("DEMO", "02 12:00")));
        assertEquals(List.of("DEMO", "Xetra 5m", "Xetra 15m", "Xetra 1h"), read());
        reactions.show(this, List.of(question("DEMO", "01 12:00")));
        assertEquals(List.of(), read());
        now = at("18 12:00");
        assertEquals(List.of("Xetra 1d"), read());
    }

    @Test void anotherPlaceAnswersWhileTheHomeExchangeIsClosed() {
        home = NEW_YORK;
        beside = TRADEGATE;
        price = steps("16 07:30", 97, "16 15:30", 94);
        now = at("16 06:30");
        Question report = question("DEMO", "15 22:30");
        reactions.show(this, List.of(report));
        assertEquals(List.of("DEMO", "New York 5m", "DEMO daneben"), read());
        assertFalse(reactions.answer(report).orElseThrow().traded());
        now = at("16 09:00");
        assertEquals(List.of("Tradegate 5m"), read());
        assertEquals("Tradegate", reactions.answer(report).orElseThrow().listing().venue());
        assertEquals(-3, reactions.answer(report).orElseThrow().since(), 0.001);
        now = at("16 15:45");
        assertEquals(List.of("New York 5m"), read());
        assertEquals("New York", reactions.answer(report).orElseThrow().listing().venue());
        assertEquals(-6, reactions.answer(report).orElseThrow().since(), 0.001);
    }

    @Test void whatCannotBeReadIsLeftAloneUntilThereIsANewConnection() {
        Question report = question("DEMO", "15 10:00");
        failure = new IllegalStateException("not known");
        reactions.show(this, List.of(report));
        assertEquals(List.of("DEMO"), read());
        assertEquals(List.of(), read());
        reactions.online(false);
        failure = null;
        now = now.plus(Duration.ofHours(1));
        assertEquals(List.of(), read());
        reactions.online(true);
        assertEquals(List.of("DEMO", "Xetra 5m"), read());
        assertTrue(reactions.answer(report).isPresent());
    }

    @Test void whatIsLookedAtNowComesFirst() {
        Object other = new Object();
        reactions.show(this, List.of(question("A", "15 10:00"), question("B", "15 10:00")));
        reactions.show(other, List.of(question("C", "15 10:00")));
        assertEquals(List.of("C", "Xetra 5m", "A", "B"), read());
        reactions.show(other, List.of());
        now = now.plus(Duration.ofMinutes(5));
        assertEquals(List.of("Xetra 5m"), read());
    }

    @Test void whoeverWaitsIsToldOnceSomethingIsThere() {
        int[] told = {0};
        var listening = reactions.onChange(() -> told[0]++);
        reactions.show(this, List.of(question("DEMO", "15 10:00")));
        read();
        assertEquals(2, told[0]);
        listening.close();
        now = now.plus(Duration.ofMinutes(5));
        read();
        assertEquals(2, told[0]);
    }

    private static NewsStory story(String id, String time, int weight, String... companies) {
        NewsReport report = new NewsReport(id, "Erfunden", "", "de", at(time), NewsTimePrecision.EXACT, at(time), NewsKind.NEWS, List.of(), List.of(companies), List.of(), List.of());
        return new NewsStory(id, List.of(report), report, at(time), "", false, Set.of(), Set.of(), List.of(companies), Set.of(companies), Set.of(companies), weight, List.of());
    }

    @Test void recentReportsOnACompanyAreMeasuredThoughNobodyLooks() {
        List<NewsStory> stories = List.of(story("old", "11 09:00", 5, "A"), story("light", "15 09:00", 1, "B"), story("market", "15 09:10", 5), story("list", "15 09:20", 5, "A", "B", "C"),
                story("first", "14 08:00", 4, "D"), story("second", "15 08:00", 7, "E", "F"));
        assertEquals(List.of("second", "first"), NewsReactions.worth(stories, LocalDate.of(2026, 12, 13), BERLIN).stream().map(NewsStory::id).toList());
        List<NewsStory> many = new ArrayList<>();
        for (int k = 0; k < 60; k++) many.add(story("s" + k, "15 08:" + (k < 10 ? "0" : "") + k, 4, "C" + k));
        assertEquals(40, NewsReactions.worth(many, LocalDate.of(2026, 12, 13), BERLIN).size());
    }

    @Test void theFirstDaySaysHowMuchAReportWeighs() {
        price = steps("15 10:00", 95, "16 09:00", 120);
        now = at("16 12:00");
        NewsStory story = story("s", "15 10:00", 4, "A", "B");
        assertTrue(reactions.move(story).isEmpty());
        reactions.show(this, List.of(Question.of(story, "A")));
        read();
        assertEquals(-5, reactions.move(story).orElseThrow(), 0.001);
        assertEquals(20, reactions.answer(Question.of(story, "A")).orElseThrow().since(), 0.001);
    }
}
