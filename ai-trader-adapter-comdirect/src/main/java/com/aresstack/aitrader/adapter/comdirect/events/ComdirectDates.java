package com.aresstack.aitrader.adapter.comdirect.events;

import com.aresstack.aitrader.adapter.comdirect.events.ComdirectCalendarPage.Row;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Turns the rows of the public comdirect calendar into dated events. What a row does not say is never filled in. */
final class ComdirectDates {
    private static final Pattern STATUS = Pattern.compile("\\s*\\((bestätigt|unbestätigt)\\)\\s*$");
    private static final Pattern PERIOD = Pattern.compile("\\s+((?:(?:Januar|Februar|März|April|Mai|Juni|Juli|August|September|Oktober|November|Dezember)"
            + "|Q[1-4]|[1-4]\\. Quartal|[12]\\. Halbjahr|Jahr)\\s+\\d{4}|\\d{4})$");

    /**
     * Countries whose figures are taken, in the provider's spelling. The list covers every country
     * of the world; figures of small economies would bury the ones that move the markets traded here.
     */
    private static final Set<String> COUNTRIES = Set.of("Deutschland", "Eurozone", "Euroraum", "Euroland", "Europäische Union", "EU",
            "Frankreich", "Italien", "Spanien", "Niederlande", "Österreich", "Schweiz", "Großbritannien", "Japan", "China");
    private static final Set<String> USA = Set.of("USA", "Vereinigte Staaten");

    private ComdirectDates() {
    }

    /** The parts of "SAP SE: Bericht Geschäftsjahr 2026 (bestätigt)": who, what and how sure. */
    record Wording(String name, String what, EventStatus status) {
        static Wording of(String text) {
            Matcher marker = STATUS.matcher(text);
            EventStatus status = EventStatus.UNKNOWN;
            String rest = text;
            if (marker.find()) {
                status = marker.group(1).equals("bestätigt") ? EventStatus.CONFIRMED : EventStatus.ESTIMATED;
                rest = text.substring(0, marker.start());
            }
            int colon = rest.indexOf(": ");
            return colon < 0 ? new Wording("", rest.strip(), status)
                    : new Wording(rest.substring(0, colon).strip(), rest.substring(colon + 2).strip(), status);
        }
    }

    /** What the row announces in the provider's words, without the company and without its status. */
    static String what(Row row) {
        return Wording.of(row.text()).what();
    }

    /** The kind of a company row; null for rows that are not taken (dividends, conferences, board meetings). */
    static EventKind kindOf(Row row) {
        String what = what(row);
        if (what.startsWith("Bericht")) return EventKind.EARNINGS_RELEASE;
        if (what.toLowerCase(Locale.ROOT).contains("hauptversammlung")) return EventKind.GENERAL_MEETING;
        return null;
    }

    static Optional<MarketEvent> company(Row row, String isin, EventSource source) {
        EventKind kind = kindOf(row);
        if (kind == null) return Optional.empty();
        Wording wording = Wording.of(row.text());
        EventSubject subject = EventSubject.company("", isin, wording.name().isEmpty() ? row.company() : wording.name());
        EventTiming timing = EventTiming.on(row.day(), MarketPhase.UNKNOWN, MarketSession.BERLIN);
        if (kind == EventKind.EARNINGS_RELEASE) {
            return Optional.of(new MarketEvent(kind, subject, timing, wording.status(), source,
                    wording.what().substring("Bericht".length()).strip(), EventDetails.NONE));
        }
        // An extraordinary meeting is said in the source's words; two of them are two events, so no period is set.
        if (!wording.what().equalsIgnoreCase("Hauptversammlung")) timing = timing.withRawText(wording.what());
        return Optional.of(MarketEvent.of(kind, subject, timing, wording.status(), source));
    }

    /** @param includeUs whether American figures are taken as well */
    static Optional<MarketEvent> economic(Row row, EventSource source, boolean includeUs) {
        Wording wording = Wording.of(row.text());
        if (wording.name().isEmpty() || wording.what().isEmpty()) return Optional.empty();
        boolean american = USA.contains(wording.name());
        if (american ? !includeUs : !COUNTRIES.contains(wording.name())) return Optional.empty();
        String country = american ? "USA" : wording.name().equals("Deutschland") ? "DE" : wording.name();
        String title = wording.what();
        String period = "";
        Matcher tail = PERIOD.matcher(title);
        if (tail.find()) {
            period = tail.group(1);
            title = title.substring(0, tail.start()).strip();
        }
        return Optional.of(new MarketEvent(EventKind.ECONOMIC_RELEASE, EventSubject.country(country),
                EventTiming.on(row.day(), MarketPhase.UNKNOWN, MarketSession.BERLIN), wording.status(), source, period,
                new EventDetails.Economic(title, null, null, null)));
    }
}
