package com.aresstack.aitrader.application.practice;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** German wording of amounts, pieces and times in the messages of a practice account. */
final class PracticeText {
    private static final DecimalFormatSymbols SYMBOLS = DecimalFormatSymbols.getInstance(Locale.GERMANY);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY);
    static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMANY);

    private PracticeText() {
    }

    static String euros(BigDecimal amount) {
        return new DecimalFormat("#,##0.00", SYMBOLS).format(amount.setScale(2, RoundingMode.HALF_UP)) + " €";
    }

    static String price(BigDecimal price) {
        return new DecimalFormat("#,##0.00##", SYMBOLS).format(price);
    }

    static String pieces(BigDecimal quantity) {
        return new DecimalFormat("#,##0.####", SYMBOLS).format(quantity) + " Stück";
    }

    /** The time of day, with the day in front when it is not the present one. */
    static String moment(Instant instant, Instant now, ZoneId zone) {
        LocalDate day = instant.atZone(zone).toLocalDate();
        String time = TIME.format(instant.atZone(zone)) + " Uhr";
        return day.equals(now.atZone(zone).toLocalDate()) ? time : DAY.format(day) + ", " + time;
    }
}
