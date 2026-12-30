package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import com.aresstack.aitrader.application.world.MarketCentres;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.world.MarketCentre;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * When a listing trades, as far as a chart needs to know it: from when a new trading day counts as
 * running at its venue, which day was the last one, and which hours are the regular session of the
 * security's home exchange. Prices outside those hours come from the trading before the open or
 * after the close.
 *
 * <p>Only published hours are built in: New York with its trading before and after the session,
 * Xetra, and the German venues that quote from the morning until late in the evening. Any other
 * venue trades every day around the clock as far as this class says ({@link #known()} is false),
 * and a chart finds its last trading day from the candles instead.
 */
public final class VenueHours {
    /** Where a moment lies relative to the regular session of the home exchange. */
    public enum Phase {
        REGULAR(""), BEFORE_OPEN("vorbörslich"), AFTER_CLOSE("nachbörslich"), HOME_CLOSED("Heimatbörse geschlossen");

        private final String label;

        Phase(String label) {
            this.label = label;
        }

        /** The German word for it; empty for the regular session. */
        public String label() {
            return label;
        }
    }

    /** The closing auction belongs to the session: its price, a few minutes after 17:30, is the close. */
    private static final LocalTime XETRA_END = LocalTime.of(17, 36);
    private static final ZoneId BERLIN = VenueCalendars.BERLIN;
    private static final TradingCalendar XETRA = until(VenueCalendars.of("ETR"), XETRA_END);
    private static final TradingCalendar FRANKFURT = VenueCalendars.of("FRA");
    /** Tradegate, gettex, Stuttgart, Lang &amp; Schwarz and the like; the earliest opening and the latest common close. */
    private static final TradingCalendar GERMAN_EVENING = new Weekdays(BERLIN, LocalTime.of(7, 30), LocalTime.of(22, 0));
    private static final List<String> XETRA_IDS = List.of("XTR", "ETR", "XETR", "XETRA");
    private static final List<String> FRANKFURT_IDS = List.of("FRA", "XFRA");
    private static final List<String> GERMAN_IDS = List.of("TDG", "TGT", "STU", "STG", "DUS", "HAM", "HAN", "MUN", "BER", "GTX",
            "LSX", "LUS", "QTX");
    private static final List<String> GERMAN_WORDS = List.of("tradegate", "gettex", "stuttgart", "düsseldorf", "hamburg", "hannover",
            "münchen", "berlin", "quotrix", "lang & schwarz", "ls exchange");

    private final TradingCalendar venue;
    /** Regular session of the home exchange; null when it is not known. */
    private final TradingCalendar home;
    private final boolean known;

    private VenueHours(TradingCalendar venue, TradingCalendar home, boolean known) {
        this.venue = venue;
        this.home = home;
        this.known = known;
    }

    /** @param instrument decides the home exchange of a share quoted elsewhere; may be null */
    public static VenueHours of(Instrument instrument, Listing listing) {
        if (listing == null) return unknown(ZoneId.systemDefault());
        String id = listing.exchangeId().strip().toUpperCase(Locale.ROOT);
        String name = listing.venue().toLowerCase(Locale.ROOT);
        if (HomeMarket.US.exchangeIds().contains(id) || HomeMarket.US.venueWords().stream().anyMatch(name::contains)) {
            TradingCalendar newYork = centre("newyork");
            return new VenueHours(newYork, newYork, true);
        }
        if (instrument != null && instrument.isIndex()) {
            return exchange(country(instrument)).map(calendar -> new VenueHours(calendar, null, true))
                    .orElseGet(() -> unknown(ZoneId.systemDefault()));
        }
        if (XETRA_IDS.contains(id) || name.contains("xetra")) return new VenueHours(XETRA, XETRA, true);
        if (FRANKFURT_IDS.contains(id) || name.contains("frankfurt")) return new VenueHours(FRANKFURT, homeOf(instrument), true);
        if (GERMAN_IDS.contains(id) || GERMAN_WORDS.stream().anyMatch(name::contains)) {
            return new VenueHours(GERMAN_EVENING, homeOf(instrument), true);
        }
        return unknown(ZoneId.systemDefault());
    }

    /** A venue whose hours nobody knows: every day counts, from midnight to midnight. */
    public static VenueHours unknown(ZoneId zone) {
        return new VenueHours(new EveryDay(zone), null, false);
    }

    /** Whether hours and trading days of the venue are built in. */
    public boolean known() {
        return known;
    }

    /** The zone whose calendar day is the trading day. A day in New York ends after midnight in Berlin. */
    public ZoneId zone() {
        return venue.zone();
    }

    public LocalDate dateOf(Instant time) {
        return venue.dayOf(time);
    }

    /** Midnight of the day at the venue; prices of the day before the opening lie after it. */
    public Instant startOf(LocalDate day) {
        return day.atStartOfDay(zone()).toInstant();
    }

    /** When the main session of the day ends. */
    public Instant endOf(LocalDate day) {
        return venue.sessionEnd(day);
    }

    /** Whether the venue's main session runs at this moment. */
    public boolean running(Instant now) {
        return venue.inSession(now);
    }

    /** The running trading day; before its opening and on days without trading the last one before. */
    public LocalDate dayAt(Instant now) {
        ZonedDateTime local = now.atZone(zone());
        LocalDate day = local.toLocalDate();
        boolean begun = venue.tradingDay(day) && !local.toLocalTime().isBefore(venue.sessionOpen(day));
        return begun ? day : before(day);
    }

    /** The trading day before this day. */
    public LocalDate before(LocalDate day) {
        LocalDate earlier = day.minusDays(1);
        while (!venue.tradingDay(earlier)) earlier = earlier.minusDays(1);
        return earlier;
    }

    /** When trading begins again; empty while it runs and for a venue whose hours are not known. */
    public Optional<Instant> nextOpening(Instant now) {
        if (!known || running(now)) return Optional.empty();
        ZonedDateTime local = now.atZone(zone());
        LocalDate day = local.toLocalDate();
        if (!venue.tradingDay(day) || !local.toLocalTime().isBefore(venue.sessionOpen(day))) day = venue.plusTradingDays(day.plusDays(1), 0);
        return Optional.of(day.atTime(venue.sessionOpen(day)).atZone(zone()).toInstant());
    }

    /** Whether prices outside the home exchange's session can be told from those inside. */
    public boolean phasesKnown() {
        return home != null;
    }

    public Phase phase(Instant time) {
        if (home == null) return Phase.REGULAR;
        ZonedDateTime local = time.atZone(home.zone());
        LocalDate day = local.toLocalDate();
        if (!home.tradingDay(day)) return Phase.HOME_CLOSED;
        LocalTime clock = local.toLocalTime();
        if (clock.isBefore(home.sessionOpen(day))) return Phase.BEFORE_OPEN;
        return clock.isBefore(home.sessionClose(day)) ? Phase.REGULAR : Phase.AFTER_CLOSE;
    }

    /** Only a share has a home exchange whose session matters; a certificate is quoted by its issuer all day. */
    private static TradingCalendar homeOf(Instrument instrument) {
        if (instrument == null) return null;
        String type = instrument.type().toLowerCase(Locale.ROOT);
        boolean share = type.contains("aktie") || type.contains("share") || type.contains("stock") || type.contains("adr");
        return share ? exchange(country(instrument)).orElse(null) : null;
    }

    private static String country(Instrument instrument) {
        String isin = instrument.isin().strip().toUpperCase(Locale.ROOT);
        return isin.length() == 12 ? isin.substring(0, 2) : "";
    }

    /** The main exchange of a country as far as its session is known here. */
    private static Optional<TradingCalendar> exchange(String country) {
        return switch (country) {
            case "DE", "EU", "AT" -> Optional.of(XETRA);
            case "FR", "NL", "BE", "PT", "IT", "ES" -> Optional.of(centre("paris"));
            case "" -> Optional.empty();
            default -> Centres.ALL.stream().filter(centre -> centre.countryCode().equals(country)).findFirst().map(MarketCentre::calendar);
        };
    }

    private static TradingCalendar centre(String id) {
        return Centres.ALL.stream().filter(centre -> centre.id().equals(id)).findFirst().orElseThrow().calendar();
    }

    /** Built once: the calendars carry the holidays of the years around today. */
    private static final class Centres {
        static final List<MarketCentre> ALL = MarketCentres.major();
    }

    private static TradingCalendar until(TradingCalendar calendar, LocalTime close) {
        return new TradingCalendar() {
            @Override public ZoneId zone() { return calendar.zone(); }
            @Override public boolean tradingDay(LocalDate day) { return calendar.tradingDay(day); }
            @Override public LocalTime sessionOpen(LocalDate day) { return calendar.sessionOpen(day); }
            @Override public LocalTime sessionClose(LocalDate day) { return close; }
            @Override public boolean holidaysKnown() { return calendar.holidaysKnown(); }
        };
    }

    /**
     * Monday to Friday without the days on which no German venue trades. Heiligabend and Silvester
     * differ from venue to venue and count as trading days: a day that turns out to be empty is
     * passed over by the chart.
     */
    private record Weekdays(ZoneId zone, LocalTime open, LocalTime close) implements TradingCalendar {
        @Override public boolean tradingDay(LocalDate day) {
            if (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) return false;
            LocalDate easter = VenueCalendars.easterSunday(day.getYear());
            return !(day.equals(LocalDate.of(day.getYear(), 1, 1)) || day.equals(easter.minusDays(2)) || day.equals(easter.plusDays(1))
                    || day.equals(LocalDate.of(day.getYear(), 5, 1)) || day.equals(LocalDate.of(day.getYear(), 12, 25))
                    || day.equals(LocalDate.of(day.getYear(), 12, 26)));
        }

        @Override public LocalTime sessionOpen(LocalDate day) { return open; }
        @Override public LocalTime sessionClose(LocalDate day) { return close; }
        @Override public boolean holidaysKnown() { return true; }
    }

    private record EveryDay(ZoneId zone) implements TradingCalendar {
        @Override public boolean tradingDay(LocalDate day) { return true; }
        @Override public LocalTime sessionOpen(LocalDate day) { return LocalTime.MIDNIGHT; }
        @Override public LocalTime sessionClose(LocalDate day) { return LocalTime.MAX; }
        @Override public boolean holidaysKnown() { return false; }
    }
}
