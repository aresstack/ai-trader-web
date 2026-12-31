package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventFeed;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketSession;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The invented reports: a full week at any time of the year, repeatable, and with an answer in the prices. */
class DemoReportsTest {
    private static final Instant NOW = Instant.parse("2026-12-30T10:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneId.of("Europe/Berlin"));

    @Test void everyWeekOfTheYearIsAFullWeekOfReports() {
        for (LocalDate monday = LocalDate.of(2026, 3, 2); monday.isBefore(LocalDate.of(2027, 6, 1)); monday = monday.plusWeeks(1)) {
            List<DemoReports.Report> week = DemoReports.between(monday, monday.plusDays(6));
            assertTrue(week.size() >= 25 && week.size() <= 70, monday + ": " + week.size());
            assertTrue(week.stream().noneMatch(report -> report.day().getDayOfWeek() == DayOfWeek.SATURDAY || report.day().getDayOfWeek() == DayOfWeek.SUNDAY));
            assertTrue(week.stream().map(DemoReports.Report::day).distinct().count() >= 3, "spread over the week of " + monday);
        }
    }

    @Test void aReportStaysTheSameWhicheverSpanIsAskedFor() {
        LocalDate from = LocalDate.of(2026, 11, 2), to = LocalDate.of(2027, 1, 29);
        List<String> whole = DemoReports.between(from, to).stream().map(DemoReportsTest::text).toList();
        List<String> daily = new java.util.ArrayList<>();
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) DemoReports.between(day, day).forEach(report -> daily.add(text(report)));
        assertEquals(whole, daily);
        assertEquals(whole.size(), Set.copyOf(whole).size(), "nobody reports twice");
    }

    private static String text(DemoReports.Report report) {
        return report.subject().symbol() + ' ' + report.day() + ' ' + report.figures();
    }

    @Test void everyCompanyWithPricesHasEightReportsBehindItAndOneAhead() {
        for (DemoCompanies.Company company : DemoCompanies.everywhere()) {
            String symbol = company.instrument().symbol();
            List<DemoReports.Report> past = DemoReports.past(symbol, NOW, 8);
            assertEquals(8, past.size(), symbol);
            assertTrue(past.stream().allMatch(report -> report.published().isBefore(NOW) && report.periodEnd().isBefore(report.day())), symbol);
            LocalDate today = LocalDate.of(2026, 12, 30);
            assertTrue(DemoReports.between(today, today.plusDays(100)).stream().anyMatch(report -> report.subject().symbol().equals(symbol)), symbol);
        }
    }

    @Test void theQuartersOfACompanyFitItsYears() {
        for (String now : List.of("2026-03-02T11:30:00Z", "2026-11-20T15:00:00Z", "2026-12-31T08:00:00Z")) {
            DemoSecurityInfo information = new DemoSecurityInfo(Clock.fixed(Instant.parse(now), ZoneId.of("Europe/Berlin")), id -> null);
            for (DemoCompanies.Company company : DemoCompanies.everywhere()) {
                String about = company.instrument().symbol() + " on " + now;
                Map<String, Double> sales = information.collectFundamentals(company.isin()).figures().stream().filter(figure -> figure.label().equals("Umsatz"))
                        .collect(Collectors.toMap(FundamentalFigure::period, figure -> figure.value().doubleValue()));
                List<String> quarters = sales.keySet().stream().filter(period -> period.startsWith("Q")).toList();
                if (!company.instrument().currency().equals("USD")) {
                    assertEquals(List.of(), quarters, about + " reports once a year");
                    continue;
                }
                assertEquals(8, quarters.size(), about);
                String year = sales.keySet().stream().filter(period -> period.matches("\\d{4}")).max(String::compareTo).orElseThrow();
                double four = 0;
                for (int number = 1; number <= 4; number++) four += sales.get("Q" + number + " " + year);
                assertEquals(1, four / sales.get(year), 0.12, about + ": four quarters are a year");
            }
        }
    }

    @Test void theCalendarTellsAResultOnlyOnceItIsOut() {
        LocalDate monday = LocalDate.of(2026, 12, 28);
        EventFeed feed = new DemoEventCalendar(CLOCK).load(EventQuery.between(monday, monday.plusDays(60)).ofKinds(Set.of(EventKind.EARNINGS_RELEASE)));
        int before = 0, after = 0;
        for (MarketEvent event : feed.events()) {
            EventDetails.Earnings figures = (EventDetails.Earnings) event.details();
            assertNotNull(figures.epsEstimate());
            if (event.timing().date().isBefore(LocalDate.of(2026, 12, 30))) {
                assertNotNull(figures.epsActual(), event.subject().symbol());
                after++;
            } else if (event.timing().date().isAfter(LocalDate.of(2026, 12, 30))) {
                assertNull(figures.epsActual(), event.subject().symbol());
                before++;
            }
        }
        assertTrue(before > 100 && after > 5, before + " ahead, " + after + " gone by");
        assertEquals(Set.of(EventStatus.CONFIRMED, EventStatus.ESTIMATED), feed.events().stream().map(MarketEvent::status).collect(Collectors.toSet()));
    }

    @Test void theCalendarHoldsEveryKindOfDateAndReadingItAgainChangesNothing() {
        EventCalendar calendar = new EventCalendar(CLOCK);
        calendar.addSource(new DemoEventCalendar(CLOCK));
        EventQuery span = EventQuery.between(LocalDate.of(2026, 12, 1), LocalDate.of(2027, 2, 28));
        assertTrue(calendar.refresh(span).stream().noneMatch(state -> state.warning()));
        Set<EventKind> kinds = calendar.all().stream().map(entry -> entry.kind()).collect(Collectors.toSet());
        assertTrue(kinds.containsAll(Set.of(EventKind.EARNINGS_RELEASE, EventKind.EX_DIVIDEND, EventKind.DIVIDEND_PAYMENT, EventKind.GENERAL_MEETING,
                EventKind.ECONOMIC_RELEASE)), kinds.toString());
        int known = calendar.all().size();
        List<Object> changes = new java.util.ArrayList<>();
        calendar.onChange(changes::addAll);
        calendar.refresh(span);
        assertEquals(known, calendar.all().size());
        assertEquals(List.of(), changes);
    }

    @Test void theSharePriceAnswersOnTheDayOfTheReport() {
        DemoBroker broker = DemoBroker.create(TradingEnvironment.forTest(TradingMode.DEMO, CLOCK));
        broker.connect();
        double onReports = 0, else_ = 0;
        int reports = 0, others = 0;
        for (DemoCompanies.Company company : DemoCompanies.everywhere()) {
            Instrument instrument = company.instrument();
            boolean american = instrument.currency().equals("USD");
            ZoneId zone = american ? MarketSession.NEW_YORK : MarketSession.BERLIN;
            Listing listing = DemoMarket.listing(instrument, instrument.exchangeIds().getFirst());
            List<Candle> candles = broker.market().load(listing, new HistoryRequest(LocalDate.of(2025, 1, 2), AggregationPeriod.ONE_DAY)).candles();
            List<DemoReports.Report> past = DemoReports.past(instrument.symbol(), NOW, 6);
            for (int index = 1; index < candles.size(); index++) {
                LocalDate day = candles.get(index).time().atZone(zone).toLocalDate(), before = candles.get(index - 1).time().atZone(zone).toLocalDate();
                double move = Math.abs(candles.get(index).close().doubleValue() / candles.get(index - 1).close().doubleValue() - 1);
                boolean answered = past.stream().anyMatch(report -> {
                    boolean evening = report.published().atZone(MarketSession.NEW_YORK).getHour() >= 16;
                    return evening ? report.day().equals(before) : report.day().equals(day);
                });
                if (answered) {
                    onReports += move;
                    reports++;
                } else {
                    else_ += move;
                    others++;
                }
            }
        }
        broker.shutdown();
        assertTrue(reports > 300, "reports found in the prices: " + reports);
        assertTrue(onReports / reports > 2 * else_ / others, "after a report " + onReports / reports + ", on other days " + else_ / others);
    }
}
