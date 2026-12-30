package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.fundamentals.CompanyFigures;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketPhase;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Invented data for the tests of the page "Aktie auf einen Blick". */
final class Samples {
    static final LocalDate TODAY = LocalDate.of(2026, 3, 4);

    private Samples() {
    }

    static BigDecimal number(String value) {
        return value == null ? null : new BigDecimal(value);
    }

    static DailyBar bar(LocalDate day, double close) {
        return new DailyBar(day, null, null, null, BigDecimal.valueOf(close), null);
    }

    /** One bar per working day ending on the given day, the last close last. */
    static List<DailyBar> bars(LocalDate last, double... closes) {
        List<LocalDate> days = new ArrayList<>();
        for (LocalDate day = last; days.size() < closes.length; day = day.minusDays(1)) {
            if (day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY) days.addFirst(day);
        }
        List<DailyBar> bars = new ArrayList<>();
        for (int i = 0; i < closes.length; i++) bars.add(bar(days.get(i), closes[i]));
        return bars;
    }

    static FundamentalFigure figure(String label, String period, String value, String unit) {
        FundamentalFigure.Kind kind = period.matches("\\d{4}e") ? FundamentalFigure.Kind.ESTIMATE
                : period.matches("\\d{4}") ? FundamentalFigure.Kind.HISTORICAL : FundamentalFigure.Kind.CURRENT;
        return new FundamentalFigure(label, period, number(value), unit, kind, null);
    }

    static CompanyFigures figures(FundamentalFigure... figures) {
        return CompanyFigures.of(List.of(new SecurityFundamentals("XX0000000017", "", "Demo", Instant.parse("2026-03-01T10:00:00Z"), "Demo", "",
                DataAvailability.AVAILABLE, false, null, List.of(figures), List.of(), null)));
    }

    /** One value per year, the last one for 2025. */
    static FundamentalFigure[] years(String label, String unit, double... values) {
        FundamentalFigure[] figures = new FundamentalFigure[values.length];
        for (int i = 0; i < values.length; i++) {
            figures[i] = figure(label, String.valueOf(2025 - values.length + 1 + i), String.valueOf(values[i]), unit);
        }
        return figures;
    }

    static FundamentalFigure[] join(FundamentalFigure[]... parts) {
        return java.util.Arrays.stream(parts).flatMap(java.util.Arrays::stream).toArray(FundamentalFigure[]::new);
    }

    static CalendarEntry entry(EventKind kind, LocalDate day, MarketPhase phase, EventStatus status, EventDetails details) {
        EventTiming timing = EventTiming.us(day, phase);
        return new CalendarEntry(kind + "-" + day, kind, EventSubject.company("DMU", "", "Demo US Corp"), timing, status, null, "",
                List.of(), "", "Q4 2025", details == null ? EventDetails.NONE : details, timing, null, 0, Instant.parse("2026-01-01T00:00:00Z"));
    }

    static EventDetails earnings(String expected, String actual) {
        return new EventDetails.Earnings(number(expected), number(actual), null, null, "USD");
    }
}
