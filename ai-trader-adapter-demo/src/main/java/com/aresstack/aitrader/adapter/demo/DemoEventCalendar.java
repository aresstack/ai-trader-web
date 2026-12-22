package com.aresstack.aitrader.adapter.demo;

import com.aresstack.aitrader.application.events.EventCalendarSource;
import com.aresstack.aitrader.application.events.EventCoverage;
import com.aresstack.aitrader.application.events.EventFeed;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

/**
 * Synthetic calendar events around today for UI work and demonstrations: invented companies
 * with recognisably invented names, never real dates. Only attached with -Daitrader.events=demo.
 */
public final class DemoEventCalendar implements EventCalendarSource {
    public static final String NAME = "Demo";
    private final Clock clock;

    public DemoEventCalendar(Clock clock) {
        this.clock = clock;
    }

    @Override public String name() {
        return NAME;
    }

    @Override public EventFeed load(EventQuery query) {
        LocalDate today = LocalDate.now(clock);
        EventSource source = new EventSource(NAME, "", clock.instant());
        List<MarketEvent> events = new ArrayList<>();
        EventSubject software = company("DEMOA", "Demo Software AG", "Technologie", "Software", "182000000000");
        EventSubject chips = company("DEMOB", "Demo Halbleiter SE", "Technologie", "Halbleiter", "96500000000");
        EventSubject chipsSmall = company("DEMOC", "Demo Chipdesign Inc.", "Technologie", "Halbleiter", "14200000000");
        EventSubject chipsMid = company("DEMOF", "Demo Speicher Corp.", "Technologie", "Halbleiter", "41800000000");
        EventSubject retail = company("DEMOD", "Demo Handel Corp.", "Konsum", "Einzelhandel", "38250000000");
        EventSubject drinks = company("DEMOE", "Demo Getränke Co.", "Konsum", "Getränke", "46290000000");
        LocalDate first = trading(today.plusDays(1));
        LocalDate second = trading(first.plusDays(1));
        LocalDate third = trading(second.plusDays(2));
        events.add(MarketEvent.earnings(retail, EventTiming.us(trading(today), MarketPhase.BEFORE_OPEN).withRawText("vor Handelsbeginn"),
                EventStatus.CONFIRMED, source).withDetails(new EventDetails.Earnings(new BigDecimal("1.24"), null, null, null, "USD")));
        events.add(new MarketEvent(EventKind.EARNINGS_CALL, retail, EventTiming.at(trading(today), LocalTime.of(9, 30), MarketSession.NEW_YORK),
                EventStatus.CONFIRMED, source, "", EventDetails.NONE));
        events.add(MarketEvent.earnings(chips, EventTiming.us(first, MarketPhase.AFTER_CLOSE), EventStatus.CONFIRMED, source)
                .withDetails(new EventDetails.Earnings(new BigDecimal("3.10"), null, null, null, "USD")));
        events.add(MarketEvent.earnings(chipsSmall, EventTiming.us(first, MarketPhase.AFTER_CLOSE), EventStatus.ESTIMATED, source));
        events.add(MarketEvent.earnings(chipsMid, EventTiming.us(second, MarketPhase.BEFORE_OPEN), EventStatus.CONFIRMED, source));
        events.add(MarketEvent.earnings(software, EventTiming.us(second, MarketPhase.UNKNOWN), EventStatus.ESTIMATED, source));
        events.add(MarketEvent.earnings(drinks, EventTiming.us(third, MarketPhase.BEFORE_OPEN), EventStatus.UNKNOWN, source));
        EventDetails.Dividend dividend = new EventDetails.Dividend(new BigDecimal("0.48"), "USD");
        events.add(MarketEvent.of(EventKind.EX_DIVIDEND, drinks, EventTiming.us(first, MarketPhase.UNKNOWN), EventStatus.CONFIRMED, source).withDetails(dividend));
        events.add(MarketEvent.of(EventKind.DIVIDEND_PAYMENT, drinks, EventTiming.us(trading(first.plusDays(14)), MarketPhase.UNKNOWN),
                EventStatus.CONFIRMED, source).withDetails(dividend));
        events.add(MarketEvent.of(EventKind.ECONOMIC_RELEASE, EventSubject.country("US"),
                        EventTiming.at(first, LocalTime.of(8, 30), MarketSession.NEW_YORK), EventStatus.CONFIRMED, source)
                .withPeriod("Vormonat").withDetails(new EventDetails.Economic("Demo-Preisindex (Jahresrate)",
                        new EventDetails.Reading(new BigDecimal("3.1"), "%", ""), new EventDetails.Reading(new BigDecimal("3.0"), "%", "Vormonat"), null)));
        events.add(MarketEvent.of(EventKind.ECONOMIC_RELEASE, EventSubject.country("DE"),
                        EventTiming.at(second, LocalTime.of(10, 0), MarketSession.BERLIN), EventStatus.CONFIRMED, source)
                .withDetails(new EventDetails.Economic("Demo-Geschäftsklima", new EventDetails.Reading(new BigDecimal("88.4"), "Punkte", ""), null, null)));
        List<EventCoverage> coverage = List.of(new EventCoverage(NAME, EnumSet.allOf(EventKind.class), today.minusDays(1), today.plusDays(21), clock.instant()));
        return new EventFeed(events, coverage, List.of("Synthetische Demo-Ereignisse, keine echten Termine."));
    }

    private static EventSubject company(String symbol, String name, String sector, String industry, String marketCap) {
        return EventSubject.company(symbol, "", name).withClassification(sector, industry).withMarketCap(new BigDecimal(marketCap), "USD");
    }

    private static LocalDate trading(LocalDate day) {
        LocalDate result = day;
        while (result.getDayOfWeek() == DayOfWeek.SATURDAY || result.getDayOfWeek() == DayOfWeek.SUNDAY) result = result.plusDays(1);
        return result;
    }
}
