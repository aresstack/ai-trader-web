package com.aresstack.aitrader.adapter.comdirect.events;

import com.aresstack.aitrader.adapter.comdirect.events.ComdirectCalendarPage.Row;
import com.aresstack.aitrader.application.events.EventCountries;
import com.aresstack.aitrader.application.events.ExchangeCities;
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

    /** The provider's page of all kinds has boxes for these, but nobody has written down how it words them. */
    private static final Pattern SPLIT = Pattern.compile("split|zusammenlegung");
    private static final Pattern CAPITAL = Pattern.compile("kapitalerhöhung|kapitalherabsetzung|kapitalschnitt|kapitalmaßnahme|bezugsrecht|abspaltung|spin-?off"
            + "|gratisaktie|berichtigungsaktie|neue aktien");
    private static final Pattern LISTING = Pattern.compile("neuemission|börsengang|börseneinführung|erstnotiz|erstnotierung|handelsaufnahme|\\bipo\\b");
    private static final Pattern EX_DAY = Pattern.compile("\\bex\\b|dividendenabschlag"), PAY_DAY = Pattern.compile("zahltag|zahlung|zahlbar");
    private static final Pattern CLOSED = Pattern.compile("^Börsen? (?:bleibt |bleiben )?geschlossen(?:\\s*\\((.+)\\))?$");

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

    /**
     * The kind of a company row; null for rows that are not taken: conferences, meetings of a board or with investors,
     * and a dividend that does not say whether its day is the ex day or the payment day.
     */
    static EventKind kindOf(Row row) {
        String what = what(row).toLowerCase(Locale.GERMAN);
        if (what.startsWith("bericht")) return EventKind.EARNINGS_RELEASE;
        if (what.contains("hauptversammlung")) return EventKind.GENERAL_MEETING;
        if (SPLIT.matcher(what).find()) return EventKind.STOCK_SPLIT;
        if (CAPITAL.matcher(what).find()) return EventKind.CAPITAL_MEASURE;
        if (LISTING.matcher(what).find()) return EventKind.LISTING;
        if (!what.contains("dividende")) return null;
        return EX_DAY.matcher(what).find() ? EventKind.EX_DIVIDEND : PAY_DAY.matcher(what).find() ? EventKind.DIVIDEND_PAYMENT : null;
    }

    /**
     * @param isin   empty for a company that has no share yet; it is known by its name then
     * @param symbol its American ticker; empty when there is none or the caller does not know it
     */
    static Optional<MarketEvent> company(Row row, String isin, String symbol, EventSource source) {
        EventKind kind = kindOf(row);
        if (kind == null) return Optional.empty();
        Wording wording = Wording.of(row.text());
        EventSubject subject = EventSubject.company(symbol, isin, wording.name().isEmpty() ? row.company() : wording.name());
        // The day of a company that reports in New York is a day there, so another source can add the hour to it.
        boolean american = isin.startsWith("US") || !symbol.isEmpty() && !isin.startsWith("DE");
        EventTiming timing = EventTiming.on(row.day(), MarketPhase.UNKNOWN, american ? MarketSession.NEW_YORK : MarketSession.BERLIN);
        if (kind == EventKind.EARNINGS_RELEASE) {
            return Optional.of(new MarketEvent(kind, subject, timing, wording.status(), source,
                    wording.what().substring("Bericht".length()).strip(), EventDetails.NONE));
        }
        // An extraordinary meeting or the kind of new shares is said in the source's words; two of them are two events, so no period is set.
        if (!wording.what().equalsIgnoreCase(kind.label())) timing = timing.withRawText(wording.what());
        return Optional.of(MarketEvent.of(kind, subject, timing, wording.status(), source));
    }

    /**
     * A day on which the exchanges of a country stay closed, for the countries whose exchange is worth a word. New York and
     * Frankfurt are only told where the program's own calendar expects trading.
     */
    static Optional<MarketEvent> holiday(Row row, EventSource source) {
        Wording wording = Wording.of(row.text());
        Matcher closed = CLOSED.matcher(wording.what());
        String city = ExchangeCities.of(wording.name()).orElse("");
        if (!closed.find() || city.isEmpty()) return Optional.empty();
        String country = EventCountries.name(wording.name());
        boolean known = country.equals(EventCountries.USA) ? !VenueCalendars.newYork().tradingDay(row.day())
                : country.equals(EventCountries.GERMANY) && !VenueCalendars.of("ETR").tradingDay(row.day());
        if (known) return Optional.empty();
        EventTiming timing = EventTiming.on(row.day(), MarketPhase.UNKNOWN, MarketSession.BERLIN).withRawText(closed.group(1));
        return Optional.of(new MarketEvent(EventKind.EXCHANGE_HOLIDAY, EventSubject.country(country), timing, wording.status(), source, "",
                new EventDetails.Economic(EventKind.EXCHANGE_HOLIDAY.label(), null, null, null)));
    }

    /** Whether the row is about a closed exchange, taken or not. */
    static boolean closed(Row row) {
        return CLOSED.matcher(what(row)).find();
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
