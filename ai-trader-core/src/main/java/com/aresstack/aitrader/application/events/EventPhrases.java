package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.domain.events.EventDetails;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

/** Dates and amounts of the calendar in whole German words, the same in every window and for the advisors. */
public final class EventPhrases {
    private EventPhrases() {
    }

    /** "heute", "morgen" or "am Donnerstag, 15. Januar". */
    public static String on(LocalDate day, LocalDate today) {
        long days = ChronoUnit.DAYS.between(today, day);
        return days == 0 ? "heute" : days == 1 ? "morgen" : days == -1 ? "gestern" : "am " + dayName(day, today);
    }

    /** "um den 28. Januar" for a day nobody has announced, "in diesen Tagen" once it is near. */
    public static String around(LocalDate day, LocalDate today) {
        return Math.abs(ChronoUnit.DAYS.between(today, day)) <= 3 ? "in diesen Tagen" : "um den " + BriefingText.day(day, today);
    }

    /** "Donnerstag, 15. Januar"; the year only when it is another one. */
    public static String dayName(LocalDate day, LocalDate today) {
        return weekday(day) + ", " + BriefingText.day(day, today);
    }

    public static String weekday(LocalDate day) {
        return day.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.GERMAN);
    }

    /** "am Donnerstag, 15. Januar, nach Börsenschluss (ab 22:00 Uhr)"; the time only as far as it is documented. */
    public static String on(GermanMoment moment, LocalDate today) {
        String day = on(moment.day(), today);
        String time = moment.phrase();
        if (time.isEmpty()) return day;
        return day.startsWith("am ") ? day + ", " + time : day + " " + time;
    }

    /** "Gewinn je Aktie 4,85 $, Umsatz 65 Mrd. $" as expected; empty when nobody states an expectation. */
    public static String expectation(EventDetails details) {
        if (!(details instanceof EventDetails.Earnings earnings)) return "";
        String profit = earnings.epsEstimate() == null ? "" : "Gewinn je Aktie " + BriefingText.price(earnings.epsEstimate(), earnings.currency());
        String revenue = earnings.revenueEstimate() == null ? "" : "Umsatz " + BriefingText.money(earnings.revenueEstimate(), earnings.currency());
        return profit.isEmpty() ? revenue : revenue.isEmpty() ? profit : profit + ", " + revenue;
    }

    /** "0,25 $ je Aktie"; empty when the amount is not known. */
    public static String dividend(EventDetails details) {
        return details instanceof EventDetails.Dividend dividend && dividend.amount() != null
                ? BriefingText.price(dividend.amount(), dividend.currency()) + " je Aktie" : "";
    }
}
