package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import com.aresstack.aitrader.application.world.MarketCentres;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.world.MarketCentre;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * When a listing trades, as far as a chart needs to know it: which trading day a price belongs to,
 * from when a new one counts as running at its venue, which day was the last one, and which hours
 * are the regular session of the security's home exchange. Prices outside those hours come from the
 * trading before the open or after the close.
 *
 * <p>What counts is where the paper itself is traded, not what it depends on: a warrant on the dollar
 * or on gold has the trading day of its exchange, while the pair of currencies has the day of the
 * currency market, which ends at 17:00 in New York (23:00 in Germany most of the year). Raw materials
 * quoted outside an exchange follow the same day. Crypto currencies never close; their day begins at
 * midnight UTC, as at the crypto exchanges.
 *
 * <p>Only published hours are built in: New York with its trading before and after the session,
 * Xetra, and the German venues that quote from the morning until late in the evening. Any other
 * venue trades from Monday to Friday around the clock as far as this class says ({@link #known()} is
 * false), and a chart finds its last trading day from the candles instead.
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

    /** The closing auction belongs to the session: its price, a few minutes after 17:30 (14:00 on the last day of the year), is the close. */
    private static final Duration CLOSING_AUCTION = Duration.ofMinutes(6);
    private static final ZoneId BERLIN = VenueCalendars.BERLIN;
    private static final TradingCalendar XETRA = withAuction(VenueCalendars.of("ETR"));
    private static final TradingCalendar FRANKFURT = VenueCalendars.of("FRA");
    /** Tradegate, gettex, Stuttgart, Lang &amp; Schwarz and the like; the earliest opening and the latest common close. */
    private static final TradingCalendar GERMAN_EVENING = new Weekdays(BERLIN, LocalTime.of(7, 30), LocalTime.of(22, 0));
    /** Where and when the day of the currency market ends. */
    public static final ZoneId CURRENCY_ZONE = ZoneId.of("America/New_York");
    public static final LocalTime CURRENCY_DAY_END = LocalTime.of(17, 0);
    private static final TradingCalendar CURRENCIES = new EveningDay(CURRENCY_ZONE, CURRENCY_DAY_END);
    private static final TradingCalendar CRYPTO = new EveryDay(ZoneId.of("UTC"));
    private static final List<String> XETRA_IDS = List.of("XTR", "ETR", "XETR", "XETRA");
    private static final List<String> FRANKFURT_IDS = List.of("FRA", "XFRA");
    private static final List<String> GERMAN_IDS = List.of("TDG", "TGT", "STU", "STG", "DUS", "HAM", "HAN", "MUN", "BER", "GTX",
            "LSX", "LUS", "QTX");
    private static final List<String> GERMAN_WORDS = List.of("tradegate", "gettex", "stuttgart", "düsseldorf", "hamburg", "hannover",
            "münchen", "berlin", "quotrix", "lang & schwarz", "ls exchange");
    private static final List<String> CRYPTO_WORDS = List.of("krypto", "crypto", "bitstamp", "coinbase", "kraken", "binance", "bitfinex");
    /** "FX" is the broker's venue for currency pairs. */
    private static final List<String> CURRENCY_IDS = List.of("FX", "FOREX");
    private static final List<String> CURRENCY_WORDS = List.of("devisen", "forex", "currenc", "wechselkurs");
    private static final List<String> CURRENCY_TYPES = List.of("währung", "devisen", "currenc", "wechselkurs", "cross rate", "rohstoff", "edelmetall",
            "commodit");

    /** The first prices of a day come a little before the hours say, those of New York long before. */
    private static final Duration EARLY = Duration.ofMinutes(30);
    private static final Duration EARLY_NEW_YORK = Duration.ofHours(6);
    /** So long after its opening every paper that trades at all is expected to have a price. */
    private static final Duration SETTLED = Duration.ofHours(1);
    /** The same for a venue without known hours, as a time of day: most open at eight or nine. */
    private static final LocalTime SETTLED_AT = LocalTime.of(10, 0);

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
        String type = instrument == null ? "" : instrument.type().toLowerCase(Locale.ROOT);
        if (CRYPTO_WORDS.stream().anyMatch(word -> name.contains(word) || type.contains(word))) return new VenueHours(CRYPTO, null, true);
        if (CURRENCY_IDS.contains(id) || CURRENCY_WORDS.stream().anyMatch(name::contains) || CURRENCY_TYPES.stream().anyMatch(type::contains)) {
            return new VenueHours(CURRENCIES, null, true);
        }
        return unknown(ZoneId.systemDefault());
    }

    /** A venue whose hours nobody knows: Monday to Friday, from midnight to midnight. */
    public static VenueHours unknown(ZoneId zone) {
        return new VenueHours(TradingCalendar.weekdays(zone, LocalTime.MIDNIGHT, LocalTime.MAX, null), null, false);
    }

    /** Whether hours and trading days of the venue are built in. */
    public boolean known() {
        return known;
    }

    /** The zone whose calendar day is the trading day. A day in New York ends after midnight in Berlin. */
    public ZoneId zone() {
        return venue.zone();
    }

    /** The trading day a price of this moment belongs to. */
    public LocalDate dateOf(Instant time) {
        return venue.dayOf(time);
    }

    /** The first moment of a trading day: midnight at the venue, for currencies the evening before. No price of the day lies before it. */
    public Instant startOf(LocalDate day) {
        if (venue instanceof EveningDay evening) return day.minusDays(1).atTime(evening.end()).atZone(zone()).toInstant();
        return day.atStartOfDay(zone()).toInstant();
    }

    /** When the first prices of a day can come at the earliest, as far as known; never before {@link #startOf}. */
    public Instant firstPricesOf(LocalDate day) {
        Instant start = startOf(day);
        if (!known || aroundTheClock()) return start;
        Instant early = day.atTime(venue.sessionOpen(day)).atZone(zone()).toInstant()
                .minus(zone().equals(CURRENCY_ZONE) ? EARLY_NEW_YORK : EARLY);
        return early.isAfter(start) ? early : start;
    }

    /** Currencies and crypto currencies: one trading day follows the other without a pause. */
    public boolean aroundTheClock() {
        return venue instanceof EveningDay || venue instanceof EveryDay;
    }

    /** Crypto currencies: traded on weekends as well, so the running day never ends without a next one. */
    public boolean everyDay() {
        return venue instanceof EveryDay;
    }

    /**
     * Whether the running trading day has been going for a while, so that prices of it can be expected.
     * Before that, and on days without trading, the last day is the one before.
     */
    public boolean settled(Instant now) {
        LocalDate day = dayAt(now);
        // No new day has begun: the last one is complete.
        if (!day.equals(calendarDay(now))) return true;
        if (aroundTheClock()) return !now.isBefore(startOf(day).plus(SETTLED));
        if (!known) return !now.atZone(zone()).toLocalTime().isBefore(SETTLED_AT);
        return !now.isBefore(day.atTime(venue.sessionOpen(day)).atZone(zone()).toInstant().plus(SETTLED));
    }

    /** The date at the venue, also on a day without trading; for currencies from the evening on the next one. */
    private LocalDate calendarDay(Instant now) {
        return venue instanceof EveningDay evening ? evening.calendarDay(now) : now.atZone(zone()).toLocalDate();
    }

    /** When the main session of the day ends. */
    public Instant endOf(LocalDate day) {
        return venue.sessionEnd(day);
    }

    /** Whether the venue's main session runs at this moment. */
    public boolean running(Instant now) {
        return venue.inSession(now);
    }

    /**
     * Whether a trading day is finished: a new date has begun at the venue or, where the hours are known, the main
     * session of the day has ended. A day whose first prices came before the opening is not.
     */
    public boolean over(LocalDate day, Instant now) {
        return day.isBefore(dateOf(now)) || known && !now.isBefore(endOf(day));
    }

    /** The running trading day; before its opening and on days without trading the last one before. */
    public LocalDate dayAt(Instant now) {
        if (aroundTheClock()) return venue.dayOf(now);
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
        if (venue instanceof EveningDay evening) return Optional.of(startOf(venue.plusTradingDays(evening.calendarDay(now), 0)));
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

    private static TradingCalendar withAuction(TradingCalendar calendar) {
        return new TradingCalendar() {
            @Override public ZoneId zone() { return calendar.zone(); }
            @Override public boolean tradingDay(LocalDate day) { return calendar.tradingDay(day); }
            @Override public LocalTime sessionOpen(LocalDate day) { return calendar.sessionOpen(day); }
            @Override public LocalTime sessionClose(LocalDate day) { return calendar.sessionClose(day).plus(CLOSING_AUCTION); }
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

    /** A day that ends in the evening: what is traded after that belongs to the next day, and what still comes after Friday's end to Friday. */
    private record EveningDay(ZoneId zone, LocalTime end) implements TradingCalendar {
        LocalDate calendarDay(Instant instant) {
            ZonedDateTime local = instant.atZone(zone);
            return local.toLocalTime().isBefore(end) ? local.toLocalDate() : local.toLocalDate().plusDays(1);
        }

        @Override public LocalDate dayOf(Instant instant) {
            LocalDate day = calendarDay(instant);
            while (!tradingDay(day)) day = day.minusDays(1);
            return day;
        }

        @Override public boolean inSession(Instant instant) { return tradingDay(calendarDay(instant)); }
        @Override public boolean tradingDay(LocalDate day) {
            return day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY;
        }
        @Override public LocalTime sessionOpen(LocalDate day) { return LocalTime.MIDNIGHT; }
        @Override public LocalTime sessionClose(LocalDate day) { return end; }
        @Override public boolean holidaysKnown() { return false; }
    }

    private record EveryDay(ZoneId zone) implements TradingCalendar {
        @Override public boolean tradingDay(LocalDate day) { return true; }
        @Override public LocalTime sessionOpen(LocalDate day) { return LocalTime.MIDNIGHT; }
        @Override public LocalTime sessionClose(LocalDate day) { return LocalTime.MAX; }
        @Override public boolean holidaysKnown() { return false; }
    }
}
