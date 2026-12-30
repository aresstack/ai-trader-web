package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.Locale;

/** How prices, spreads, ages and trading hours are written in the windows about quotes and in the answers of the advisors. */
public final class QuoteText {
    public static final String MISSING = "–";
    private static final String[] TIMES = {"", "", "doppelt", "dreimal", "viermal", "fünfmal", "sechsmal", "siebenmal", "achtmal", "neunmal", "zehnmal"};
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm"), DAY_TIME = DateTimeFormatter.ofPattern("dd.MM. HH:mm"),
            WEEKDAY_TIME = DateTimeFormatter.ofPattern("EEE HH:mm", Locale.GERMANY),
            WEEKDAY = DateTimeFormatter.ofPattern("'am' EEEE", Locale.GERMANY), DAY = DateTimeFormatter.ofPattern("'am' dd.MM.");

    private QuoteText() {
    }

    /** An amount to the cent, e.g. "2.004,90 €". */
    public static String money(Money money) {
        return format("#,##0.00", money.amount()) + " " + currency(money.currency());
    }

    /** The sign of the euro, the code of every other currency. */
    public static String currency(String code) {
        return "EUR".equals(code) ? "€" : code;
    }

    /** A price as it was made: at least two decimals, at most four. */
    public static String price(BigDecimal price) {
        return format("#,##0.00##", price);
    }

    /** A price; the currency is named only when it is not the euro. */
    public static String price(BigDecimal price, String currency) {
        return currency == null || currency.isBlank() || currency.equals("EUR") ? price(price) : price(price) + " " + currency;
    }

    /** How many decimals a list of prices needs so that all of them can stand below each other: two at least, four at most. */
    public static int decimals(Collection<BigDecimal> prices) {
        return Math.min(4, prices.stream().mapToInt(price -> price.stripTrailingZeros().scale()).reduce(2, Math::max));
    }

    /** A price with exactly this many decimals, for a column of prices. */
    public static String price(BigDecimal price, int decimals) {
        return format("#,##0." + "0".repeat(decimals), price);
    }

    public static String pieces(BigDecimal pieces) {
        return format("#,##0.####", pieces);
    }

    /** Large numbers of pieces, short enough for a table: "845", "12.400", "3,2 Mio." */
    public static String volume(BigDecimal pieces) {
        if (pieces.compareTo(BigDecimal.valueOf(1_000_000)) < 0) return format("#,##0", pieces);
        boolean billions = pieces.compareTo(BigDecimal.valueOf(1_000_000_000)) >= 0;
        return format("#,##0.0", pieces.movePointLeft(billions ? 9 : 6)) + (billions ? " Mrd." : " Mio.");
    }

    public static String percent(BigDecimal percent) {
        return format("0.00", percent) + " %";
    }

    /** A factor from two on as a word before "so viel": "doppelt", "dreimal", "zehnmal", "25-mal". */
    public static String times(double factor) {
        long times = Math.max(2, Math.round(factor));
        return times < TIMES.length ? TIMES[(int) times] : times + "-mal";
    }

    /** With a sign in front, for a change. */
    public static String signedPercent(BigDecimal percent) {
        int sign = percent.setScale(2, RoundingMode.HALF_UP).signum();
        return (sign > 0 ? "+" : sign < 0 ? "−" : "") + format("0.00", percent.abs()) + " %";
    }

    /** The gap between bid and ask as people say it: in cents below one euro, e.g. "3 Cent", "0,5 Cent", "1,20 €", "0,05 USD". */
    public static String gap(BigDecimal gap, String currency) {
        if (currency != null && !currency.isBlank() && !currency.equals("EUR")) return price(gap) + " " + currency;
        return gap.compareTo(BigDecimal.ONE) < 0 ? format("0.##", gap.movePointRight(2)) + " Cent" : price(gap) + " €";
    }

    /** How long ago something was, or its time when that says more: "jetzt", "vor 20 s", "vor 4 min", "17:29", "29.12. 22:03". */
    public static String age(Instant time, Instant now, ZoneId zone) {
        long seconds = Math.max(0, Duration.between(time, now).toSeconds());
        if (seconds < 10) return "jetzt";
        if (seconds < 60) return "vor " + seconds / 10 * 10 + " s";
        if (seconds < 3600) return "vor " + seconds / 60 + " min";
        return moment(time, now, zone);
    }

    /** The same as part of a sentence, for less than an hour: "gerade eben", "vor 20 Sekunden", "vor 1 Minute", "vor 12 Minuten". */
    public static String ago(Instant time, Instant now) {
        long seconds = Math.max(0, Duration.between(time, now).toSeconds());
        if (seconds < 10) return "gerade eben";
        return seconds < 60 ? "vor " + seconds / 10 * 10 + " Sekunden" : seconds < 120 ? "vor 1 Minute" : "vor " + seconds / 60 + " Minuten";
    }

    /** A time of today, or with its day. */
    public static String moment(Instant time, Instant now, ZoneId zone) {
        return (LocalDate.ofInstant(time, zone).equals(LocalDate.ofInstant(now, zone)) ? TIME : DAY_TIME).format(time.atZone(zone));
    }

    /** When something will be, as part of a sentence: "um 15:30", "morgen um 07:30", "am Montag um 09:00", "am 02.01. um 08:00". */
    public static String when(Instant time, Instant now, ZoneId zone) {
        long days = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.ofInstant(now, zone), LocalDate.ofInstant(time, zone));
        String day = days == 0 ? "" : days == 1 ? "morgen " : (days > 0 && days < 7 ? WEEKDAY : DAY).format(time.atZone(zone)) + " ";
        return day + "um " + TIME.format(time.atZone(zone));
    }

    /** Until when a venue trades or from when on, e.g. "bis 22:00", "ab 15:30", "ab Mo. 09:00"; empty when that is not known. */
    public static String session(VenueSession session, Instant now, ZoneId zone) {
        if (session.changes().isEmpty()) return session.closed() ? "geschlossen" : "";
        Instant changes = session.changes().get();
        if (!session.closed()) return "bis " + TIME.format(changes.atZone(zone));
        long days = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.ofInstant(now, zone), LocalDate.ofInstant(changes, zone));
        return "ab " + (days == 0 ? TIME : days < 7 ? WEEKDAY_TIME : DAY_TIME).format(changes.atZone(zone));
    }

    private static String format(String pattern, BigDecimal value) {
        DecimalFormat format = new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(Locale.GERMANY));
        format.setRoundingMode(RoundingMode.HALF_UP);
        return format.format(value);
    }
}
