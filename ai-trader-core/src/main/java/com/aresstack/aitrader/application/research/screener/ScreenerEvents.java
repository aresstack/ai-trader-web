package com.aresstack.aitrader.application.research.screener;

import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EarningsOutlook;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.research.screener.EarningsDate;
import com.aresstack.aitrader.domain.research.screener.EarningsInfo;
import com.aresstack.aitrader.domain.research.screener.ScreenerProfile;
import com.aresstack.aitrader.domain.research.screener.ScreenerRow;
import com.aresstack.aitrader.domain.research.screener.ScreenerRun;
import com.aresstack.aitrader.domain.research.screener.SymbolLink;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Passes the earnings dates of an accepted run on to the shared event calendar. A hit without a
 * date is not reported; a date whose year is unclear is reported with its raw text only.
 */
public final class ScreenerEvents {
    /** Name of the group of current hits in the event calendar. */
    public static final String GROUP = "Screener-Treffer";
    /** Column that carries the market capitalisation, when the view delivers it. */
    public static final String MARKET_CAP = "Market Cap";

    private static final DateTimeFormatter EX_DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private ScreenerEvents() {
    }

    /**
     * @param number reads a provider cell such as "12.5B" as a number
     */
    public static List<MarketEvent> of(Screeners screeners, ScreenerProfile profile, ScreenerRun run,
                                       Function<String, Optional<BigDecimal>> number) {
        EventSource source = new EventSource(screeners.port().providerName(), screeners.port().link(profile), run.retrievedAt());
        List<MarketEvent> events = new ArrayList<>();
        for (ScreenerRow row : run.rows()) {
            EarningsDate earnings = row.earnings();
            if (earnings == null || earnings.date() == null && !earnings.yearUnclear()) continue;
            EventTiming timing = earnings.yearUnclear() || earnings.date() == null
                    ? EventTiming.undated(earnings.raw())
                    : EventTiming.us(earnings.date(), phase(earnings.phase())).withRawText(earnings.raw());
            String isin = screeners.link(row).map(SymbolLink::isin).orElse("");
            EventSubject subject = EventSubject.company(row.symbol(), isin, row.company());
            Optional<BigDecimal> cap = Optional.ofNullable(row.cells().get(MARKET_CAP)).flatMap(number);
            if (cap.isPresent()) subject = subject.withMarketCap(cap.get(), "USD");
            events.add(MarketEvent.earnings(subject, timing, EventStatus.UNKNOWN, source));
        }
        return events;
    }

    /** Symbols of the latest valid run of every stored profile. */
    public static Set<String> currentSymbols(Screeners screeners) {
        Set<String> symbols = new LinkedHashSet<>();
        for (ScreenerProfile profile : screeners.profiles()) {
            screeners.latest(profile.id()).ifPresent(run -> run.rows().forEach(row -> symbols.add(row.symbol())));
        }
        return symbols;
    }

    /**
     * The report date of a hit as the shared calendar sees it across all sources, so that screener
     * and calendar show the same event. Empty when the calendar knows nothing about the company.
     *
     * @param raw the screener's own wording, kept for the tooltip
     */
    public static Optional<EarningsInfo> fromCalendar(EventCalendar calendar, String symbol, String isin, String raw, Instant now) {
        EarningsOutlook outlook = symbol == null || symbol.isBlank() ? EarningsOutlook.unknown() : calendar.earnings(symbol, now);
        if (outlook.shown().isEmpty() && isin != null && !isin.isBlank()) outlook = calendar.earnings(isin, now);
        Optional<CalendarEntry> shown = outlook.shown();
        if (shown.isEmpty()) return Optional.empty();
        CalendarEntry entry = shown.get();
        EventTiming timing = entry.timing();
        String wording = raw == null || raw.isBlank() ? timing.rawText() : raw;
        if (!timing.dated()) {
            return Optional.of(new EarningsInfo(null, EarningsDate.Phase.UNKNOWN, "", "", EarningsDate.Status.UNKNOWN, false, "",
                    timing.rawText().isBlank() ? wording : timing.rawText()));
        }
        EarningsDate.Status status = switch (entry.when(now)) {
            case PAST -> EarningsDate.Status.PAST;
            case TODAY -> EarningsDate.Status.TODAY;
            case UPCOMING -> EarningsDate.Status.UPCOMING;
            case UNKNOWN -> EarningsDate.Status.UNKNOWN;
        };
        return Optional.of(new EarningsInfo(timing.date(), phase(timing.phase()), entry.source().name(), entry.phaseSource(), status,
                outlook.next().isPresent(), entry.conflict(), wording));
    }

    /**
     * The next ex-dividend day of a company from the shared calendar, e.g. "Ex-Dividende 14.03. (Quelle)";
     * empty when none lies today or ahead.
     */
    public static String exDividend(EventCalendar calendar, String symbol, String isin, String name, Instant now) {
        return calendar.eventsOf(EventSubject.company(symbol, isin, name)).stream()
                .filter(entry -> entry.kind() == EventKind.EX_DIVIDEND && entry.timing().dated())
                .filter(entry -> entry.when(now) == CalendarEntry.When.TODAY || entry.when(now) == CalendarEntry.When.UPCOMING)
                .min(Comparator.comparing(entry -> entry.timing().date()))
                .map(entry -> "Ex-Dividende " + (entry.when(now) == CalendarEntry.When.TODAY ? "heute" : EX_DAY.format(entry.timing().date()))
                        + " (" + entry.source().name() + ")")
                .orElse("");
    }

    private static EarningsDate.Phase phase(MarketPhase phase) {
        if (phase == MarketPhase.BEFORE_OPEN) return EarningsDate.Phase.BEFORE_OPEN;
        if (phase == MarketPhase.AFTER_CLOSE) return EarningsDate.Phase.AFTER_CLOSE;
        return EarningsDate.Phase.UNKNOWN;
    }

    private static MarketPhase phase(EarningsDate.Phase phase) {
        if (phase == EarningsDate.Phase.BEFORE_OPEN) return MarketPhase.BEFORE_OPEN;
        if (phase == EarningsDate.Phase.AFTER_CLOSE) return MarketPhase.AFTER_CLOSE;
        return MarketPhase.UNKNOWN;
    }
}
