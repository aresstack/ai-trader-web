package com.aresstack.aitrader.application.insight.method;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.insight.Evidence;
import com.aresstack.aitrader.domain.insight.Finding.Signal;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Numbers, days and names the way every report writes them. */
final class Text {
    /** Where the reader lives; a report names days and times as they are there. */
    static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    /** The source of what a method computed itself. */
    static final String OWN = "eigene Berechnung";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm 'Uhr'", Locale.GERMAN);
    /** A move smaller than this, in percent, speaks neither for nor against anything. */
    private static final double SLIGHT = 1;

    private Text() {
    }

    /** With its sign, e.g. "−4,2 %". */
    static String percent(double value) {
        return BriefingText.signed(value);
    }

    /** Without a sign, e.g. "4,2 %"; the words beside it say the direction. */
    static String size(double value) {
        return BriefingText.percent(Math.abs(value));
    }

    static String number(BigDecimal value) {
        return BriefingText.number(value, 2);
    }

    static String number(double value, int digits) {
        return BriefingText.number(value, digits);
    }

    static String price(BigDecimal value, String currency) {
        return BriefingText.price(value, currency);
    }

    static String price(double value, String currency) {
        return price(BigDecimal.valueOf(value), currency);
    }

    static LocalDate today(Instant now) {
        return LocalDate.ofInstant(now, ZONE);
    }

    /** With the year only when it is not clear anyway, e.g. "24. Dezember". */
    static String day(LocalDate day, Instant now) {
        return BriefingText.day(day, today(now));
    }

    static String moment(Instant moment, Instant now) {
        return moment == null ? "ohne Zeitangabe" : day(LocalDate.ofInstant(moment, ZONE), now) + ", " + TIME.format(moment.atZone(ZONE));
    }

    static String sessions(long count) {
        return count == 1 ? "einem Handelstag" : count + " Handelstagen";
    }

    static String country(String code) {
        if ("EU".equals(code)) return "Euroraum";
        if ("US".equals(code)) return "USA";
        String name = Locale.of("", code).getDisplayCountry(Locale.GERMAN);
        return name.isBlank() || name.equals(code) ? code : name;
    }

    /** Where prices come from, for the reader. */
    static String source(Evidence.Prices prices) {
        return prices.venue().isBlank() ? "Tageskurse" : "Tageskurse, " + prices.venue();
    }

    /** What a change in percent says about where prices go; a slight one says nothing. */
    static Signal signal(double change) {
        return change >= SLIGHT ? Signal.UP : change <= -SLIGHT ? Signal.DOWN : Signal.NONE;
    }
}
