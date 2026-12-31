package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.today.DayPhase;
import com.aresstack.aitrader.application.today.TodayContent;
import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.today.TodayMoment;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyReport;
import com.aresstack.aitrader.domain.briefing.daily.DailySection;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketPhase;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The report on the page "Heute": one click to listen to it, and below what it says to keep an eye on. */
class ReportCardTest {
    /** A program whose clock the test turns. */
    private static final class Bench implements ReportCard.Room, DailySources {
        private Instant now = DailyFixtures.at(DailyFixtures.TUESDAY, 7, 0);
        private DailyInputs in;
        private int asked;
        private boolean connected = true;
        private boolean writing;
        private final Clock clock = new Clock() {
            @Override public ZoneId getZone() {
                return DailyFixtures.BERLIN;
            }

            @Override public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override public Instant instant() {
                return now;
            }
        };
        private final DailyReports reports = new DailyReports(clock, DailyFixtures.BERLIN, this, Optional::empty, DailyReportStore.inMemory(), DailyFixtures.PLACES);

        @Override public DailyInputs read(DailyKind kind, Instant at, Consumer<String> progress) {
            asked++;
            return in;
        }

        @Override public Collection<String> knownNames() {
            return List.of();
        }

        @Override public DailyReports reports() {
            return reports;
        }

        @Override public boolean connected() {
            return connected;
        }

        @Override public boolean writing() {
            return writing;
        }

        @Override public int minutes(DailyReport report) {
            return 2;
        }

        DailyReport write(DailyInputs data) {
            in = data;
            now = data.now();
            return reports.create(data.kind(), DailyReports.Words.PROGRAM, step -> { });
        }

        TodayContent at(LocalDate day, int hour, int minute) {
            now = DailyFixtures.at(day, hour, minute);
            return new ReportCard(this).load(TodayMoment.at(now));
        }
    }

    private static List<String> texts(TodayContent content) {
        return content.lines().stream().map(line -> (line.lead().isEmpty() ? "" : line.lead() + ": ") + line.text() + (line.value().isEmpty() ? "" : " = " + line.value())).toList();
    }

    private static ReportWish wish(TodayLine line) {
        return ReportWish.of(line.target().reference());
    }

    @Test
    void aClickReadsTheReportAlsoWhenNobodyHasWrittenItYet() {
        Bench bench = new Bench();
        TodayContent content = bench.at(DailyFixtures.TUESDAY, 7, 0);
        assertEquals("Morgenbericht", content.title());
        assertEquals("▶ Vorlesen", content.head().text());
        assertEquals("mit den Daten von jetzt", content.head().note());
        assertTrue(content.head().detail().contains("kostenlos"), content.head().detail());
        assertEquals(ReportWish.LISTEN, wish(content.head()));
        assertEquals(List.of(), content.lines());
        assertEquals(0, bench.asked, "the card itself writes nothing");
        // Without a connection the click would lead to nothing.
        bench.connected = false;
        assertSame(TodayContent.NOTHING, bench.at(DailyFixtures.TUESDAY, 7, 0));
    }

    @Test
    void onAHolidayTheCardOffersTheMorningsReportAllDay() {
        Bench bench = new Bench();
        LocalDate newYear = LocalDate.of(2027, 1, 1);
        bench.write(DailyFixtures.read(DailyFixtures.morning(), DailyKind.MORNING, DailyFixtures.at(newYear, 9, 0)));
        for (int hour : new int[] {10, 14, 21}) {
            TodayContent content = bench.at(newYear, hour, 0);
            assertEquals("Morgenbericht", content.title(), hour + " Uhr");
            assertEquals("Stand 9:00 Uhr", content.head().note(), hour + " Uhr");
        }
    }

    @Test
    void thePointsOfTheMorningLeadToTheirSentences() {
        Bench bench = new Bench();
        DailyReport morning = bench.write(DailyFixtures.morning());
        TodayContent content = bench.at(DailyFixtures.TUESDAY, 8, 0);
        assertEquals("Stand 7:30 Uhr", content.head().note());
        assertEquals("2 Minuten", content.head().change());
        assertEquals(List.of("DAX", "Zahlen von Demo Halbleiter", "US-Inflation", "Demo Industrie"), texts(content));
        assertEquals("14:30 Uhr · Steigen die Preise schneller als erwartet, hält die Notenbank die Zinsen eher hoch.", DailyText.plain(content.lines().get(2).note()));
        // What concerns everybody is no security of the user's.
        assertEquals(List.of(false, true, false, true), content.lines().stream().map(TodayLine::own).toList());
        for (TodayLine line : content.lines()) {
            ReportWish wish = wish(line);
            assertEquals(morning.id(), wish.report());
            assertFalse(wish.aloud());
            assertEquals(DailySection.WATCH, morning.telling(wish.fact()).orElseThrow().section());
            assertEquals(line.detail(), DailyText.plain(morning.fact(wish.fact()).orElseThrow().statement()));
        }
        // A report that cannot be written again is still there to be read.
        bench.connected = false;
        assertEquals(4, bench.at(DailyFixtures.TUESDAY, 8, 0).lines().size());
    }

    @Test
    void whatTheMorningNamedStaysUntilItHasCome() {
        Bench bench = new Bench();
        DailyReport morning = bench.write(DailyFixtures.morning());
        assertEquals(List.of("DAX", "Zahlen von Demo Halbleiter", "US-Inflation", "Demo Industrie"), texts(bench.at(DailyFixtures.TUESDAY, 8, 59)));
        // From the opening on everybody sees for themselves how the day goes.
        assertEquals(List.of("Zahlen von Demo Halbleiter", "US-Inflation", "Demo Industrie"), texts(bench.at(DailyFixtures.TUESDAY, 9, 0)));
        TodayContent noon = bench.at(DailyFixtures.TUESDAY, 14, 0);
        assertEquals("Bericht vor New York", noon.title());
        assertEquals("mit den Daten von jetzt", noon.head().note());
        assertEquals(List.of("Zahlen von Demo Halbleiter", "US-Inflation", "Demo Industrie"), texts(noon));
        assertEquals(morning.id(), wish(noon.lines().getFirst()).report());
        assertEquals(List.of("Zahlen von Demo Halbleiter", "Demo Industrie"), texts(bench.at(DailyFixtures.TUESDAY, 14, 30)), "the figure is out");
        // New York has closed: the price has held or not, and the company reports from now on.
        assertEquals(List.of("Zahlen von Demo Halbleiter"), texts(bench.at(DailyFixtures.TUESDAY, 22, 20)));
        assertEquals(List.of(), bench.at(DailyFixtures.TUESDAY.plusDays(1), 7, 0).lines());
    }

    @Test
    void resultsBeforeTheOpeningHaveComeWhenNewYorkTrades() {
        Bench bench = new Bench();
        bench.write(DailyFixtures.withDates(DailyFixtures.morning(), DailyFixtures.appointments(DailyFixtures.entry("eb", EventKind.EARNINGS_RELEASE,
                EventSubject.company("DEMOB", "", "Demo Halbleiter SE").withMarketCap(new BigDecimal("96500000000"), "USD"), EventTiming.us(DailyFixtures.TUESDAY, MarketPhase.BEFORE_OPEN), EventDetails.NONE))));
        assertEquals(List.of("Zahlen von Demo Halbleiter", "Demo Industrie"), texts(bench.at(DailyFixtures.TUESDAY, 15, 29)));
        assertEquals(List.of("Demo Industrie"), texts(bench.at(DailyFixtures.TUESDAY, 15, 30)));
    }

    @Test
    void aReportWhosePointsHaveComeDoesNotCallTheDayQuiet() {
        Bench bench = new Bench();
        bench.write(new DailyInputs(DailyKind.MORNING, DailyFixtures.at(DailyFixtures.TUESDAY, 7, 30), DailyFixtures.BERLIN, DailyFixtures.morningMarkets(), List.of(), List.of(), null, null, List.of(), List.of(), List.of()));
        assertEquals(List.of("DAX"), texts(bench.at(DailyFixtures.TUESDAY, 8, 0)));
        TodayContent trading = bench.at(DailyFixtures.TUESDAY, 9, 30);
        assertEquals(List.of(), texts(trading));
        assertEquals("Stand 7:30 Uhr", trading.head().note(), "it can still be read and listened to");
    }

    @Test
    void theEveningTellsHowItWentAndWhatComesNext() {
        Bench bench = new Bench();
        bench.write(DailyFixtures.morning());
        DailyReport evening = bench.write(DailyFixtures.evening());
        TodayContent content = bench.at(DailyFixtures.TUESDAY, 22, 20);
        assertEquals("Abendbericht", content.title());
        assertEquals(List.of("Heute: US-Inflation = anders gekommen", "Heute: DAX = eingetreten", "Heute: Demo Industrie = eingetreten", "Morgen: ifo-Geschäftsklima"), texts(content));
        assertEquals(DailySection.REVIEW, evening.telling(wish(content.lines().getFirst()).fact()).orElseThrow().section());
        assertEquals(DailySection.WATCH, evening.telling(wish(content.lines().getLast()).fact()).orElseThrow().section());
    }

    @Test
    void theWeekIsCountedInOneLineAndLooksAhead() {
        Bench bench = new Bench();
        bench.write(DailyFixtures.morning());
        bench.write(DailyFixtures.evening());
        bench.write(DailyFixtures.week());
        TodayContent content = bench.at(DailyFixtures.SATURDAY, 11, 0);
        assertEquals("Wochenbericht", content.title());
        assertEquals("Woche: 2 von 5 eingetreten", texts(content).getFirst());
        assertTrue(content.lines().stream().skip(1).allMatch(line -> line.lead().equals("Mi")), texts(content).toString());
        // On Sunday it is still the report that fits.
        TodayContent sunday = bench.at(DailyFixtures.SATURDAY.plusDays(1), 9, 0);
        assertEquals(texts(content), texts(sunday));
        assertEquals("Stand gestern, 10:00 Uhr", sunday.head().note());
    }

    @Test
    void aQuietDayIsSaidToBeOne() {
        Bench bench = new Bench();
        bench.write(new DailyInputs(DailyKind.MORNING, DailyFixtures.at(DailyFixtures.TUESDAY, 7, 30), DailyFixtures.BERLIN, List.of(), List.of(), List.of(), null, null, List.of(), List.of(), List.of()));
        TodayContent content = bench.at(DailyFixtures.TUESDAY, 8, 0);
        assertEquals(List.of("Nichts drängt sich auf"), texts(content));
        assertEquals("Kein großer Termin, und keiner deiner Werte steht an einer wichtigen Marke.", content.lines().getFirst().note());
    }

    @Test
    void whoeverIsWritingIsSeenToBe() {
        Bench bench = new Bench();
        assertFalse(bench.at(DailyFixtures.TUESDAY, 7, 0).pending());
        bench.writing = true;
        assertTrue(bench.at(DailyFixtures.TUESDAY, 7, 0).pending());
        ReportCard card = new ReportCard(bench);
        assertTrue(card.rank(DayPhase.MORNING) < card.rank(DayPhase.EVENING) && card.rank(DayPhase.EVENING) < card.rank(DayPhase.TRADING));
    }

    @Test
    void aWishFitsIntoOneWord() {
        for (ReportWish wish : List.of(ReportWish.NOW, ReportWish.LISTEN, new ReportWish("2026-03-03-073000-morgen", true, "A1"), new ReportWish("2026-03-03-073000-morgen", false, ""))) {
            assertEquals(wish, ReportWish.of(wish.reference()));
            assertFalse(wish.reference().isBlank());
        }
        // The id of something else is no report.
        assertEquals(ReportWish.NOW, ReportWish.of("DEMO-1"));
        assertEquals(ReportWish.NOW, ReportWish.of(null));
    }
}
