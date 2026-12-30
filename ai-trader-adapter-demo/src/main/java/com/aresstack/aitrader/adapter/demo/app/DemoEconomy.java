package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The economic calendar of the demo: the releases a week in New York and Frankfurt really has, under the titles and
 * at the hours data providers give them, with invented figures. Every figure follows from its release and its month
 * alone, so the previous value of one month is the result of the month before.
 */
final class DemoEconomy {
    static final String USA = "USA", GERMANY = "Deutschland", EURO_AREA = "Euroraum";
    private static final TradingCalendar NEW_YORK = VenueCalendars.newYork();
    private static final TradingCalendar XETRA = VenueCalendars.of("ETR");
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMM uuuu", Locale.ENGLISH);

    /** The days of a release within a month. */
    private interface Schedule {
        List<LocalDate> days(YearMonth month, TradingCalendar calendar);
    }

    /**
     * @param base   where the figure usually stands
     * @param swing  how far it moves around that from one release to the next
     * @param digits decimals of the figure
     * @param about  months between the release and the month it is about; negative for weekly figures
     */
    private record Release(String country, String title, LocalTime time, String unit, double base, double swing, int digits, int about, Schedule schedule) {
        boolean figure() {
            return swing > 0;
        }
    }

    private static final List<Release> RELEASES = releases();

    private DemoEconomy() {
    }

    private static List<Release> releases() {
        List<Release> all = new ArrayList<>();
        LocalTime early = LocalTime.of(8, 30), ten = LocalTime.of(10, 0);
        usa(all, early, workday(5), 1, new Object[][]{{"Non Farm Payrolls", "K", 118d, 75d, 0}, {"Unemployment Rate", "%", 4.3, 0.15, 1},
                {"Average Hourly Earnings MoM", "%", 0.3, 0.1, 1}, {"Average Hourly Earnings YoY", "%", 3.7, 0.2, 1}});
        usa(all, LocalTime.of(8, 15), workday(3), 1, new Object[][]{{"ADP Employment Change", "K", 96d, 60d, 0}});
        usa(all, ten, workday(2), 1, new Object[][]{{"ISM Manufacturing PMI", "", 49.4, 1.6, 1}, {"ISM Manufacturing Prices", "", 58.2, 3.5, 1},
                {"ISM Manufacturing New Orders", "", 49.1, 2.6, 1}});
        usa(all, ten, workday(2), 2, new Object[][]{{"JOLTs Job Openings", "M", 7.4, 0.35, 3}, {"JOLTs Job Quits", "M", 3.2, 0.12, 3}});
        usa(all, ten, workday(4), 1, new Object[][]{{"ISM Services PMI", "", 52.6, 1.4, 1}, {"ISM Services Prices", "", 63.4, 3d, 1}});
        usa(all, early, workday(8), 1, new Object[][]{{"Inflation Rate YoY", "%", 2.8, 0.2, 1}, {"Inflation Rate MoM", "%", 0.2, 0.12, 1},
                {"Core Inflation Rate YoY", "%", 3.0, 0.14, 1}, {"Core Inflation Rate MoM", "%", 0.3, 0.09, 1}});
        usa(all, early, workday(9), 1, new Object[][]{{"PPI MoM", "%", 0.2, 0.2, 1}, {"Core PPI MoM", "%", 0.2, 0.15, 1}});
        usa(all, early, workday(11), 1, new Object[][]{{"Retail Sales MoM", "%", 0.3, 0.45, 1}, {"Retail Sales Ex Autos MoM", "%", 0.3, 0.3, 1}});
        usa(all, early, workday(13), 1, new Object[][]{{"Housing Starts", "M", 1.36, 0.06, 3}, {"Building Permits", "M", 1.41, 0.05, 3}});
        usa(all, ten, workday(15), 1, new Object[][]{{"Existing Home Sales", "M", 4.05, 0.12, 2}});
        usa(all, ten, last(DayOfWeek.TUESDAY), 0, new Object[][]{{"CB Consumer Confidence", "", 96.5, 4d, 1}});
        usa(all, early, workday(18), 1, new Object[][]{{"Durable Goods Orders MoM", "%", 0.3, 1.8, 1}, {"Durable Goods Orders Ex Transp MoM", "%", 0.2, 0.4, 1}});
        usa(all, early, workday(19), 1, new Object[][]{{"Core PCE Price Index YoY", "%", 2.8, 0.12, 1}, {"Core PCE Price Index MoM", "%", 0.2, 0.08, 1},
                {"Personal Income MoM", "%", 0.4, 0.15, 1}, {"Personal Spending MoM", "%", 0.4, 0.2, 1}});
        usa(all, ten, nth(DayOfWeek.FRIDAY, 2), 0, new Object[][]{{"Michigan Consumer Sentiment Prel", "", 58.5, 3.5, 1},
                {"Michigan Inflation Expectations Prel", "%", 4.1, 0.3, 1}});
        usa(all, early, every(DayOfWeek.THURSDAY), -1, new Object[][]{{"Initial Jobless Claims", "K", 224d, 11d, 0}, {"Continuing Jobless Claims", "K", 1890d, 30d, 0}});
        usa(all, LocalTime.of(10, 30), every(DayOfWeek.WEDNESDAY), -1, new Object[][]{{"EIA Crude Oil Stocks Change", "M", -0.6, 3.4, 3},
                {"EIA Gasoline Stocks Change", "M", 0.4, 2.4, 3}});
        usa(all, LocalTime.of(14, 0), meeting(DayOfWeek.WEDNESDAY, 4), 0, new Object[][]{{"Fed Interest Rate Decision", "%", 3.75, 0.0001, 2}});
        usa(all, LocalTime.of(14, 30), meeting(DayOfWeek.WEDNESDAY, 4), 0, new Object[][]{{"Fed Press Conference", "", 0d, 0d, 0}});
        usa(all, LocalTime.of(14, 0), meeting(DayOfWeek.WEDNESDAY, 1), 0, new Object[][]{{"FOMC Minutes", "", 0d, 0d, 0}});

        // German statistics are announced for a day; the providers rarely give the hour.
        europe(all, GERMANY, null, workday(19), 0, new Object[][]{{"Verbraucherpreisindex (Schnellmeldung)", "%", 2.1, 0.2, 1}});
        europe(all, GERMANY, null, workday(5), 2, new Object[][]{{"Auftragseingang im Verarbeitenden Gewerbe", "%", 0.4, 2.2, 1}});
        europe(all, GERMANY, null, workday(6), 2, new Object[][]{{"Produktion im Produzierenden Gewerbe", "%", 0.1, 1.2, 1}});
        europe(all, GERMANY, LocalTime.of(10, 0), workday(17), 0, new Object[][]{{"ifo-Geschäftsklimaindex", "", 88.6, 1.1, 1}});
        europe(all, GERMANY, LocalTime.of(11, 0), workday(9), 0, new Object[][]{{"ZEW-Konjunkturerwartungen", "", 36.5, 7d, 1}});
        europe(all, EURO_AREA, LocalTime.of(11, 0), workday(3), 1, new Object[][]{{"Verbraucherpreise", "%", 2.1, 0.15, 1}});
        europe(all, EURO_AREA, LocalTime.of(14, 15), meeting(DayOfWeek.THURSDAY, 5), 0, new Object[][]{{"Zinsentscheid der EZB", "%", 2.0, 0.0001, 2}});
        return List.copyOf(all);
    }

    private static void usa(List<Release> all, LocalTime time, Schedule schedule, int about, Object[][] rows) {
        for (Object[] row : rows) all.add(release(USA, time, schedule, about, row));
    }

    private static void europe(List<Release> all, String country, LocalTime time, Schedule schedule, int about, Object[][] rows) {
        for (Object[] row : rows) all.add(release(country, time, schedule, about, row));
    }

    private static Release release(String country, LocalTime time, Schedule schedule, int about, Object[] row) {
        return new Release(country, (String) row[0], time, (String) row[1], (Double) row[2], (Double) row[3], (Integer) row[4], about, schedule);
    }

    // ── Schedules ───────────────────────────────────────────────

    /** The n-th trading day of the month. */
    private static Schedule workday(int number) {
        return (month, calendar) -> {
            LocalDate day = month.atDay(1).minusDays(1);
            for (int count = 0; count < number; count++) {
                do day = day.plusDays(1);
                while (!calendar.tradingDay(day));
            }
            return YearMonth.from(day).equals(month) ? List.of(day) : List.of();
        };
    }

    private static Schedule nth(DayOfWeek weekday, int number) {
        return (month, calendar) -> List.of(open(month.atDay(1).with(TemporalAdjusters.dayOfWeekInMonth(number, weekday)), calendar));
    }

    private static Schedule last(DayOfWeek weekday) {
        return (month, calendar) -> List.of(open(month.atDay(1).with(TemporalAdjusters.lastInMonth(weekday)), calendar));
    }

    private static Schedule every(DayOfWeek weekday) {
        return (month, calendar) -> {
            List<LocalDate> days = new ArrayList<>();
            for (LocalDate day = month.atDay(1).with(TemporalAdjusters.nextOrSame(weekday)); !day.isAfter(month.atEndOfMonth()); day = day.plusWeeks(1)) {
                days.add(open(day, calendar));
            }
            return days;
        };
    }

    /** Every sixth week, as central banks meet about eight times a year. */
    private static Schedule meeting(DayOfWeek weekday, int week) {
        return (month, calendar) -> {
            List<LocalDate> days = new ArrayList<>();
            for (LocalDate day = month.atDay(1).with(TemporalAdjusters.nextOrSame(weekday)); !day.isAfter(month.atEndOfMonth()); day = day.plusWeeks(1)) {
                LocalDate monday = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                if (Math.floorMod(ChronoUnit.WEEKS.between(DemoReports.FIRST_WEEK, monday), 6) == week % 6) days.add(open(day, calendar));
            }
            return days;
        };
    }

    /** A holiday moves a release to the trading day before it. */
    private static LocalDate open(LocalDate day, TradingCalendar calendar) {
        while (!calendar.tradingDay(day)) day = day.minusDays(1);
        return day;
    }

    // ── Figures ─────────────────────────────────────────────────

    /** Every release between two days, both included; results of what is out at {@code now} only. */
    static List<MarketEvent> between(LocalDate from, LocalDate to, Instant now, EventSource source) {
        List<MarketEvent> events = new ArrayList<>();
        for (YearMonth month = YearMonth.from(from); !month.isAfter(YearMonth.from(to)); month = month.plusMonths(1)) {
            for (Release release : RELEASES) {
                boolean american = release.country().equals(USA);
                ZoneId zone = american ? MarketSession.NEW_YORK : MarketSession.BERLIN;
                for (LocalDate day : release.schedule().days(month, american ? NEW_YORK : XETRA)) {
                    if (day.isBefore(from) || day.isAfter(to)) continue;
                    EventTiming timing = release.time() == null ? EventTiming.on(day, MarketPhase.UNKNOWN, zone) : EventTiming.at(day, release.time(), zone);
                    boolean out = !day.atTime(release.time() == null ? LocalTime.of(8, 0) : release.time()).atZone(zone).toInstant().isAfter(now);
                    events.add(new MarketEvent(EventKind.ECONOMIC_RELEASE, EventSubject.country(release.country()), timing, EventStatus.CONFIRMED, source,
                            period(release, day), details(release, day, out)));
                }
            }
        }
        return events;
    }

    private static String period(Release release, LocalDate day) {
        if (!release.figure()) return "";
        return release.about() < 0 ? day.minusDays(5).format(DateTimeFormatter.ofPattern("MM/dd uuuu")) : MONTH.format(day.minusMonths(release.about()));
    }

    private static EventDetails details(Release release, LocalDate day, boolean out) {
        if (!release.figure()) return new EventDetails.Economic(release.title(), null, null, null);
        LocalDate before = release.about() < 0 ? day.minusWeeks(1) : day.minusMonths(1);
        BigDecimal actual = figure(release, day);
        double doubt = release.swing() * 0.35 * (DemoReports.unit(seed(release, day), 3) - 0.5) * 2;
        BigDecimal expected = rounded(release, actual.doubleValue() + doubt);
        return new EventDetails.Economic(release.title(), new EventDetails.Reading(figure(release, before), release.unit(), period(release, day)),
                new EventDetails.Reading(expected, release.unit(), period(release, day)),
                out ? new EventDetails.Reading(actual, release.unit(), period(release, day)) : null);
    }

    /** The figure of a month or, for weekly releases, of a week. */
    private static BigDecimal figure(Release release, LocalDate day) {
        long seed = seed(release, day);
        return rounded(release, release.base() + release.swing() * (DemoReports.unit(seed, 1) + DemoReports.unit(seed, 2) - 1));
    }

    private static BigDecimal rounded(Release release, double value) {
        return BigDecimal.valueOf(value).setScale(release.digits(), RoundingMode.HALF_EVEN);
    }

    private static long seed(Release release, LocalDate day) {
        LocalDate anchor = release.about() < 0 ? day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) : YearMonth.from(day).atDay(1);
        return DemoReports.seed(release.country() + release.title(), anchor);
    }
}
