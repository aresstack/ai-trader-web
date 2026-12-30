package com.aresstack.aitrader.domain.journal;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Duration;
import java.util.Locale;

/** Amounts, shares and times of the journal in German. */
public final class JournalText {
    private JournalText() {
    }

    private static String number(Number value, String pattern) {
        return new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(value).replace('-', '−');
    }

    /** "1.240 €"; below a hundred with cents. */
    public static String euros(Number amount) {
        double value = Math.abs(amount.doubleValue());
        return number(amount, value >= 100 || value == 0 ? "#,##0" : "#,##0.00") + " €";
    }

    /** With a sign in front. */
    public static String signed(Number amount) {
        return amount == null ? "–" : (amount.doubleValue() >= 0.005 ? "+" : "") + euros(amount);
    }

    public static String percent(BigDecimal value) {
        return value == null ? "–" : (value.signum() > 0 ? "+" : "") + number(value, "#,##0.0") + " %";
    }

    /** "2,4-mal", without a decimal place from ten on. */
    public static String times(double value) {
        return number(value, value >= 10 ? "#,##0" : "0.#") + "-mal";
    }

    public static String decimal(Number value) {
        return value == null ? "–" : number(value, "0.0#");
    }

    /** "40 Minuten", "5 Stunden", "12 Tage", "3 Monate". */
    public static String span(double days) {
        long minutes = Math.round(days * 1440);
        if (minutes < 60) return one(Math.max(1, minutes), "Minute", "Minuten");
        if (minutes < 1440) return one(Math.round(minutes / 60.0), "Stunde", "Stunden");
        if (days < 60) return one(Math.round(days), "Tag", "Tage");
        return one(Math.round(days / 30.4), "Monat", "Monate");
    }

    public static String span(Duration time) {
        return span(time.toMinutes() / 1440.0);
    }

    private static String one(long number, String one, String many) {
        return number + " " + (number == 1 ? one : many);
    }

    public static String trades(int number) {
        return number == 1 ? "ein Geschäft" : number + " Geschäfte";
    }

    /** The same behind "aus", "von" and "bei". */
    public static String ofTrades(int number) {
        return number == 1 ? "einem Geschäft" : number + " Geschäften";
    }
}
