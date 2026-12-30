package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.briefing.ReportDays;
import com.aresstack.aitrader.application.events.PastFigures;
import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The quarterly reports of the invented companies: on which day, what was expected, what came and how the price
 * answers. All of it follows from the company and the date alone, so a report announced today is still the same one
 * tomorrow, and the eight before it are there from the first start.
 *
 * <p>Three groups report: the American shares on the days their prices jump ({@link DemoUsPrices}), the twelve
 * companies at home at Demo Xetra once in thirteen weeks, and some four hundred small American companies that exist
 * in the calendar only, so that a week looks as full as a real one.
 */
public final class DemoReports {
    /** Weeks between two reports of a company. */
    static final int WEEKS = 13;
    /** A Monday; the schedule of every company is counted from it. */
    static final LocalDate FIRST_WEEK = LocalDate.of(2026, 12, 28);
    private static final TradingCalendar NEW_YORK = VenueCalendars.newYork();
    private static final TradingCalendar XETRA = VenueCalendars.of("ETR");
    private static final LocalTime EVENING = LocalTime.of(16, 5), MORNING = LocalTime.of(7, 0);

    /**
     * @param figures   expectation and result, the result also for a day to come
     * @param published when the figures are out
     */
    public record Report(EventSubject subject, EventTiming timing, LocalDate periodEnd, EventDetails.Earnings figures, Instant published) {
        public LocalDate day() {
            return timing.date();
        }

        /** What the calendar may know at that moment: before the publication the expectation only. */
        public EventDetails.Earnings knownAt(Instant now) {
            return published.isAfter(now) ? new EventDetails.Earnings(figures.epsEstimate(), null, figures.revenueEstimate(), null, figures.currency()) : figures;
        }
    }

    /** A company of Demo Xetra with its place in the thirteen weeks. */
    private record German(DemoCompanies.Company company, int week, int weekday, MarketPhase phase, double price, double priceEarnings, double margin) {
    }

    /** A small company of the calendar; it has neither a price nor a chart. */
    private record Small(EventSubject subject, int week, int weekday, MarketPhase phase, double earnings, double revenue, long seed) {
    }

    private static final Map<String, int[]> GERMAN_WEEKS = Map.ofEntries(
            // Week and weekday; 0 as third number: the company names no time, 1: before the open, 2: after New York's close.
            Map.entry("DEMO-A", new int[]{1, 4, 1}), Map.entry("DEMO-US", new int[]{1, 3, 2}), Map.entry("DEMO-B", new int[]{0, 2, 1}),
            Map.entry("DEMO-C", new int[]{2, 2, 1}), Map.entry("DEMO-D", new int[]{3, 3, 1}), Map.entry("DEMO-E", new int[]{2, 4, 1}),
            Map.entry("DEMO-F", new int[]{4, 4, 0}), Map.entry("DEMO-G", new int[]{5, 3, 1}), Map.entry("DEMO-H", new int[]{1, 2, 0}),
            Map.entry("DEMO-I", new int[]{7, 4, 1}), Map.entry("DEMO-J", new int[]{9, 2, 1}), Map.entry("DEMO-K", new int[]{11, 3, 0}));

    private static final String[] STEMS = {"Adrivo", "Belquor", "Cavento", "Dorvani", "Elbrixa", "Fandero", "Gaveris", "Hintaro", "Ivendra",
            "Jorvale", "Kelmira", "Lorvexa", "Mandivo", "Nuvaris", "Ostrelo", "Pelaro", "Quimbra", "Rovento", "Sandelo", "Tarvello", "Ulmora",
            "Verdanto", "Wistaro", "Xanoria", "Yorvani", "Zentrava", "Brinovo", "Crestaro", "Daltrex", "Fenwaro", "Glimora", "Kolvenda",
            "Marquento", "Pravelo", "Tolvaro"};
    /** Second word of the name, sector and industry; the first letters differ, so they end the tickers. */
    private static final String[][] TRADES = {{"Software", "Technologie", "Software"}, {"Xemicon", "Technologie", "Halbleiter"},
            {"Biosciences", "Gesundheit", "Biotechnologie"}, {"Kapital Bancorp", "Finanzen", "Banken"}, {"Medical", "Gesundheit", "Medizintechnik"},
            {"Industrial", "Industrie", "Maschinenbau"}, {"Retail", "Zyklischer Konsum", "Einzelhandel"}, {"Foods", "Basiskonsum", "Nahrungsmittel"},
            {"Petroleum", "Energie", "Öl und Gas"}, {"Assurance", "Finanzen", "Versicherungen"}, {"Logistics", "Industrie", "Transport"},
            {"Chemicals", "Grundstoffe", "Chemie"}, {"Homes", "Zyklischer Konsum", "Hausbau"}};
    /** American shares that report after the close; the others before the open. */
    private static final Set<String> EVENING_SECTORS = Set.of("Technologie", "Kommunikation", "Zyklischer Konsum", "Immobilien");

    private static final List<German> GERMAN = DemoCompanies.all().stream().map(DemoReports::german).toList();
    private static final List<Small> SMALL = small();

    private DemoReports() {
    }

    // ── What the calendar, the history and the prices ask for ───

    /** Every report with its day between the two, both included, by day. */
    public static List<Report> between(LocalDate from, LocalDate to) {
        List<Report> reports = new ArrayList<>();
        for (DemoUsCompanies.Share share : DemoUsCompanies.shares()) reports.addAll(of(share, from, to));
        for (German german : GERMAN) reports.addAll(of(german, from, to));
        for (Small small : SMALL) {
            for (LocalDate day : days(small.week(), small.weekday(), NEW_YORK, from, to)) reports.add(report(small, day));
        }
        reports.sort(Comparator.comparing(Report::day).thenComparing(report -> report.subject().symbol()));
        return reports;
    }

    /** The last reports of a company that were out at that moment, newest first. */
    public static List<Report> past(String symbol, Instant now, int most) {
        LocalDate today = LocalDate.ofInstant(now, MarketSession.BERLIN);
        LocalDate from = today.minusDays((most + 1) * 7L * WEEKS + 30);
        String wanted = symbol == null ? "" : symbol.strip().toUpperCase(Locale.ROOT);
        List<Report> reports = new ArrayList<>();
        for (DemoUsCompanies.Share share : DemoUsCompanies.shares()) {
            if (share.company().instrument().symbol().equals(wanted)) reports.addAll(of(share, from, today));
        }
        for (German german : GERMAN) {
            if (german.company().instrument().symbol().equals(wanted)) reports.addAll(of(german, from, today));
        }
        return reports.stream().filter(report -> !report.published().isAfter(now)).sorted(Comparator.comparing(Report::published).reversed()).limit(most).toList();
    }

    /** Publication times as an official directory keeps them. */
    public static ReportDays reportDays(Clock clock) {
        return (symbol, most) -> past(symbol, clock.instant(), most).stream().map(report -> new ReportDays.ReportDay(report.published(), "Demo", "")).toList();
    }

    /** Expectation and result of the quarters before, as a data provider keeps them. */
    public static PastFigures figures(Clock clock) {
        return (symbol, most) -> past(symbol, clock.instant(), most).stream().map(report -> new PastFigures.Quarter(report.periodEnd(), report.day(),
                report.figures().epsEstimate(), report.figures().epsActual(), report.figures().revenueEstimate(), report.figures().revenueActual(),
                report.figures().currency())).toList();
    }

    /** The reports of the companies at home at Demo Xetra as jumps in their prices; the American ones have theirs already. */
    static DemoMarket.DayShape course(String instrumentId) {
        German german = GERMAN.stream().filter(company -> company.company().instrument().id().equals(instrumentId)).findFirst().orElseThrow();
        return new DemoMarket.DayShape() {
            @Override public double factor(LocalDate day, LocalDate today) {
                double factor = 1;
                for (LocalDate report : days(german.week(), german.weekday(), calendar(german), day.minusDays(FADES_WITHIN), day)) {
                    LocalDate answer = answer(german, report);
                    if (answer.isAfter(day)) continue;
                    factor *= 1 + jump(german, report) * Math.exp(-ChronoUnit.DAYS.between(answer, day) / 60d);
                }
                return factor;
            }

            @Override public long volume(LocalDate day, LocalDate today) {
                boolean answered = days(german.week(), german.weekday(), calendar(german), day.minusDays(5), day).stream().anyMatch(report -> answer(german, report).equals(day));
                return answered ? 320_000L : DemoMarket.DayShape.super.volume(day, today);
            }
        };
    }

    private static final int FADES_WITHIN = 330;

    // ── The American shares ─────────────────────────────────────

    private static List<Report> of(DemoUsCompanies.Share share, LocalDate from, LocalDate to) {
        boolean evening = EVENING_SECTORS.contains(share.company().sector());
        List<Report> reports = new ArrayList<>();
        for (LocalDate answer : DemoUsPrices.reports(share, from, to.plusDays(6))) {
            LocalDate day = evening ? before(answer, NEW_YORK) : answer;
            if (day.isBefore(from) || day.isAfter(to)) continue;
            LocalDate period = period(day);
            long seed = seed(share.company().instrument().symbol(), day);
            double season = 0.88 + 0.24 * unit(seed(share.company().instrument().symbol(), null), period.getMonthValue() % 4);
            double earnings = share.earnings(period.getYear()).doubleValue() / 4 * season;
            double revenue = share.revenueMillions(period.getYear()).doubleValue() * 1_000_000 / 4 * (0.6 + 0.4 * season);
            reports.add(report(subject(share.company(), "USD"), EventTiming.us(day, evening ? MarketPhase.AFTER_CLOSE : MarketPhase.BEFORE_OPEN), period,
                    earnings, revenue, surprise(DemoUsPrices.reaction(share, answer), seed), "USD", seed));
        }
        return reports;
    }

    // ── The companies of Demo Xetra ─────────────────────────────

    private static German german(DemoCompanies.Company company) {
        int[] place = GERMAN_WEEKS.get(company.instrument().id());
        long seed = seed(company.instrument().symbol(), null);
        MarketPhase phase = switch (place[2]) {
            case 0 -> MarketPhase.UNKNOWN;
            case 1 -> MarketPhase.BEFORE_OPEN;
            default -> MarketPhase.AFTER_CLOSE;
        };
        double price = company.open() == null ? 100 : Double.parseDouble(company.open());
        return new German(company, place[0], place[1], phase, price, 11 + 14 * unit(seed, 1), 0.05 + 0.13 * unit(seed, 2));
    }

    private static boolean american(German german) {
        return german.phase() == MarketPhase.AFTER_CLOSE;
    }

    private static TradingCalendar calendar(German german) {
        return american(german) ? NEW_YORK : XETRA;
    }

    private static List<Report> of(German german, LocalDate from, LocalDate to) {
        String currency = american(german) ? "USD" : "EUR";
        List<Report> reports = new ArrayList<>();
        for (LocalDate day : days(german.week(), german.weekday(), calendar(german), from, to)) {
            LocalDate period = period(day);
            long seed = seed(german.company().instrument().symbol(), day);
            double earnings = german.price() / german.priceEarnings() / 4 * (0.9 + 0.2 * unit(seed, 3)) * Math.pow(1.06, period.getYear() - 2026);
            double revenue = german.price() * german.company().shares() * 1_000_000d / german.priceEarnings() / german.margin() / 4;
            EventTiming timing = EventTiming.on(day, german.phase(), american(german) ? MarketSession.NEW_YORK : MarketSession.BERLIN);
            double jump = german.company().instrument().id().equals(DemoPullback.INSTRUMENT_ID) ? 0.03 * (unit(seed, 4) - 0.4) : jump(german, day);
            reports.add(report(subject(german.company(), currency), timing, period, earnings, revenue, surprise(jump, seed), currency, seed));
        }
        return reports;
    }

    /** The trading day whose prices know the report. */
    private static LocalDate answer(German german, LocalDate report) {
        LocalDate day = american(german) ? report.plusDays(1) : report;
        while (!calendar(german).tradingDay(day)) day = day.plusDays(1);
        return day;
    }

    /** How far the price jumps: 2 to 9 percent, up a little more often than down. */
    private static double jump(German german, LocalDate report) {
        long seed = seed(german.company().instrument().symbol(), report);
        double size = 0.02 + 0.07 * unit(seed, 5) * unit(seed, 6);
        return unit(seed, 7) < 0.55 ? size : -size;
    }

    // ── The small companies of the calendar ─────────────────────

    private static List<Small> small() {
        List<Small> companies = new ArrayList<>();
        double[] weekdays = {0.1, 0.35, 0.63, 0.92, 1};
        for (int trade = 0; trade < TRADES.length; trade++) {
            for (int stem = 0; stem < STEMS.length; stem++) {
                String name = STEMS[stem] + " " + TRADES[trade][0];
                String ticker = (STEMS[stem].substring(0, 3) + TRADES[trade][0].charAt(0)).toUpperCase(Locale.ROOT);
                long seed = seed(ticker, null);
                double billions = 0.15 * Math.exp(4.1 * unit(seed, 1));
                int weekday = 1;
                while (weekdays[weekday - 1] < unit(seed, 2)) weekday++;
                boolean loss = unit(seed, 3) < 0.3;
                double earnings = (loss ? -0.6 : 1.6) * (0.05 + unit(seed, 4));
                double revenue = billions * 1_000_000_000 * (0.05 + 0.2 * unit(seed, 5));
                EventSubject subject = EventSubject.company(ticker, "", name + " Inc").withClassification(TRADES[trade][1], TRADES[trade][2])
                        .withMarketCap(BigDecimal.valueOf(Math.round(billions * 1000)).movePointRight(6), "USD");
                companies.add(new Small(subject, (stem + 5 * trade) % WEEKS, weekday, unit(seed, 6) < 0.5 ? MarketPhase.BEFORE_OPEN : MarketPhase.AFTER_CLOSE,
                        earnings, revenue, seed));
            }
        }
        return List.copyOf(companies);
    }

    private static Report report(Small small, LocalDate day) {
        long seed = seed(small.subject().symbol(), day);
        return report(small.subject(), EventTiming.us(day, small.phase()), period(day), small.earnings() * (0.9 + 0.2 * unit(seed, 8)), small.revenue(),
                0.2 * (unit(seed, 9) - 0.42), "USD", seed);
    }

    // ── Shared arithmetic ───────────────────────────────────────

    private static EventSubject subject(DemoCompanies.Company company, String currency) {
        double price = company.open() == null ? 100 : Double.parseDouble(company.open());
        return EventSubject.company(company.instrument().symbol(), company.isin(), company.instrument().name()).withClassification(company.sector(), company.branch())
                .withMarketCap(BigDecimal.valueOf(Math.round(price * company.shares())).movePointRight(6), currency);
    }

    private static Report report(EventSubject subject, EventTiming timing, LocalDate period, double earnings, double revenue, double surprise,
                                 String currency, long seed) {
        double actual = earnings + Math.abs(earnings) * surprise;
        double sales = revenue * (1 + 0.25 * surprise + 0.02 * (unit(seed, 10) - 0.5));
        LocalTime time = timing.phase() == MarketPhase.AFTER_CLOSE ? EVENING : MORNING;
        return new Report(subject, timing, period, new EventDetails.Earnings(cents(earnings), cents(actual), millions(revenue), millions(sales), currency),
                timing.date().atTime(time).atZone(timing.marketZone()).toInstant());
    }

    /**
     * Better or worse than expected, as a fraction of the expectation. It mostly has the sign of the price's
     * answer; one time in seven good figures disappoint the market or bad ones relieve it, as in real life.
     */
    private static double surprise(double reaction, long seed) {
        double surprise = 0.9 * reaction + 0.02 * (unit(seed, 11) - 0.5);
        return unit(seed, 12) < 0.14 ? -0.6 * surprise : surprise;
    }

    /** The days on which a company with that place reports; a closed exchange moves the report to the trading day before or after. */
    private static List<LocalDate> days(int week, int weekday, TradingCalendar calendar, LocalDate from, LocalDate to) {
        List<LocalDate> days = new ArrayList<>();
        LocalDate monday = from.minusDays(7).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        long ahead = Math.floorMod(week - ChronoUnit.WEEKS.between(FIRST_WEEK, monday), WEEKS);
        for (monday = monday.plusWeeks(ahead); !monday.isAfter(to); monday = monday.plusWeeks(WEEKS)) {
            LocalDate day = monday.plusDays(weekday - 1L);
            // Within the same week: earlier from Wednesday on, later before that.
            while (!calendar.tradingDay(day)) day = day.plusDays(weekday >= 3 ? -1 : 1);
            if (!day.isBefore(from) && !day.isAfter(to)) days.add(day);
        }
        return days;
    }

    private static LocalDate before(LocalDate day, TradingCalendar calendar) {
        LocalDate before = day.minusDays(1);
        while (!calendar.tradingDay(before)) before = before.minusDays(1);
        return before;
    }

    /** The quarter a report is about: it ended with a month at least three weeks earlier. */
    private static LocalDate period(LocalDate day) {
        return YearMonth.from(day.minusDays(21)).minusMonths(1).atEndOfMonth();
    }

    private static BigDecimal cents(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_EVEN);
    }

    private static BigDecimal millions(double value) {
        return BigDecimal.valueOf(Math.round(value / 100_000)).movePointRight(5);
    }

    static long seed(String text, LocalDate day) {
        return text.hashCode() * 0x9E3779B97F4A7C15L + (day == null ? 0 : day.toEpochDay() * 0xBF58476D1CE4E5B9L);
    }

    /** A repeatable number from 0 up to 1. */
    static double unit(long seed, int salt) {
        long z = seed + 0x9E3779B97F4A7C15L * (salt + 1);
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return ((z ^ (z >>> 31)) >>> 11) * 0x1.0p-53;
    }
}
