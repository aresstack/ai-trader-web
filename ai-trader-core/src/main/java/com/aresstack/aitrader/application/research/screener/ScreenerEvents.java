package com.aresstack.aitrader.application.research.screener;

import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.research.screener.EarningsDate;
import com.aresstack.aitrader.domain.research.screener.ScreenerProfile;
import com.aresstack.aitrader.domain.research.screener.ScreenerRow;
import com.aresstack.aitrader.domain.research.screener.ScreenerRun;
import com.aresstack.aitrader.domain.research.screener.SymbolLink;

import java.math.BigDecimal;
import java.util.ArrayList;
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

    private static MarketPhase phase(EarningsDate.Phase phase) {
        if (phase == EarningsDate.Phase.BEFORE_OPEN) return MarketPhase.BEFORE_OPEN;
        if (phase == EarningsDate.Phase.AFTER_CLOSE) return MarketPhase.AFTER_CLOSE;
        return MarketPhase.UNKNOWN;
    }
}
