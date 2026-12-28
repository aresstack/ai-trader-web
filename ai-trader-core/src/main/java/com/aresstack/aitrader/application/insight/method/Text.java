package com.aresstack.aitrader.application.insight.method;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** How the methods write numbers and days: German notation, the same in every report. */
final class Text {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter MOMENT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    private Text() {
    }

    static String percent(double value) {
        DecimalFormat format = new DecimalFormat("+0.0;-0.0", DecimalFormatSymbols.getInstance(Locale.GERMANY));
        return format.format(value) + " %";
    }

    static String number(BigDecimal value) {
        if (value == null) return "-";
        int scale = value.abs().compareTo(BigDecimal.valueOf(100)) >= 0 ? 2 : Math.min(4, Math.max(2, value.scale()));
        DecimalFormat format = new DecimalFormat("#,##0." + "0".repeat(scale), DecimalFormatSymbols.getInstance(Locale.GERMANY));
        return format.format(value.setScale(scale, RoundingMode.HALF_UP));
    }

    static String number(double value, int digits) {
        return number(BigDecimal.valueOf(value).setScale(digits, RoundingMode.HALF_UP));
    }

    static String day(LocalDate day) {
        return day == null ? "-" : DAY.format(day);
    }

    static String moment(Instant instant, ZoneId zone) {
        return instant == null ? "ohne Zeitangabe" : MOMENT.format(instant.atZone(zone));
    }

    static String country(String code) {
        if ("EU".equals(code)) return "Euroraum";
        String name = Locale.of("", code).getDisplayCountry(Locale.GERMAN);
        return name.isBlank() || name.equals(code) ? code : name;
    }
}
