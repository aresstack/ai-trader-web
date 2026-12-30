package com.aresstack.aitrader.application.research.screener;

import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EarningsOutlook;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.ReportForecast;
import com.aresstack.aitrader.application.research.sectors.ScreenerHits;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.MarketSession;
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
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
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
        EventSource source = new EventSource(screeners.port(profile).providerName(), screeners.port(profile).link(profile), run.retrievedAt());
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
        String source = entry.source().name() + (entry.status() == EventStatus.ESTIMATED && !ReportForecast.made(entry) ? " (geschätzt)" : "");
        return Optional.of(new EarningsInfo(timing.date(), phase(timing.phase()), source, entry.phaseSource(), status,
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

    /**
     * The trading day a run's figures belong to: the day of the retrieval in New York, and the trading
     * day before while that day's session has not opened yet. Holidays are not known here.
     */
    public static LocalDate tradingDayOf(Instant retrievedAt) {
        ZonedDateTime local = retrievedAt.atZone(MarketSession.NEW_YORK);
        LocalDate day = local.toLocalDate();
        if (local.toLocalTime().isBefore(MarketSession.US_EQUITIES.open())) day = day.minusDays(1);
        while (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) day = day.minusDays(1);
        return day;
    }

    /**
     * The ex-dividend note of a hit. When the day of the run was the ex-day the note says so: the
     * drop that made the stock a hit contains the dividend markdown. Otherwise the next ex-day as in
     * {@link #exDividend(EventCalendar, String, String, String, Instant)}.
     */
    public static String exDividend(EventCalendar calendar, String symbol, String isin, String name, Instant now, Instant runAt) {
        return exDividendOn(calendar, symbol, isin, name, now, runAt == null ? null : tradingDayOf(runAt));
    }

    /**
     * As above, for a run that knows the trading day of its figures itself.
     *
     * @param day the trading day the run's figures belong to; null when unknown
     */
    public static String exDividendOn(EventCalendar calendar, String symbol, String isin, String name, Instant now, LocalDate day) {
        if (day != null) {
            Optional<CalendarEntry> onRunDay = calendar.eventsOf(EventSubject.company(symbol, isin, name)).stream()
                    .filter(entry -> entry.kind() == EventKind.EX_DIVIDEND && day.equals(entry.timing().date())).findFirst();
            if (onRunDay.isPresent()) {
                CalendarEntry entry = onRunDay.get();
                String amount = entry.details() instanceof EventDetails.Dividend dividend && dividend.amount() != null
                        ? ", Dividende " + dividend.amount().stripTrailingZeros().toPlainString().replace('.', ',')
                        + (dividend.currency().isEmpty() ? "" : " " + dividend.currency()) : "";
                return "Rücksetzer am Ex-Tag " + EX_DAY.format(day) + amount + " (" + entry.source().name() + ")";
            }
        }
        return exDividend(calendar, symbol, isin, name, now);
    }

    /**
     * The hits sector comparison and market map mark: the rows of the run accepted last over all
     * profiles. Read anew on every call, so a new run shows without further wiring.
     */
    public static ScreenerHits hits(Screeners screeners) {
        return new ScreenerHits() {
            private Optional<ScreenerRun> newest() {
                return screeners.profiles().stream().map(profile -> screeners.latest(profile.id())).flatMap(Optional::stream)
                        .max(Comparator.comparing(ScreenerRun::retrievedAt));
            }

            @Override public String profile() {
                return newest().flatMap(run -> screeners.profile(run.profileId())).map(ScreenerProfile::name).orElse("");
            }

            @Override public Set<String> symbols() {
                Set<String> symbols = new LinkedHashSet<>();
                newest().ifPresent(run -> run.rows().forEach(row -> symbols.add(row.symbol().toUpperCase(Locale.ROOT))));
                return symbols;
            }
        };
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
