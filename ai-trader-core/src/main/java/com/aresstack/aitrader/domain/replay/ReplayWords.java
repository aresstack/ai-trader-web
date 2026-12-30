package com.aresstack.aitrader.domain.replay;

import java.util.Locale;

/** Figures the way the exercises write them: German, and no more digits than one reads. */
public final class ReplayWords {
    private ReplayWords() {
    }

    /** "+8,4 %", "−12 %". */
    public static String signed(double percent) {
        double rounded = rounded(percent);
        return (rounded > 0 ? "+" : rounded < 0 ? "−" : "") + percent(percent);
    }

    /** "8,4 %", "12 %": the size without a sign. */
    public static String percent(double percent) {
        return number(percent) + " %";
    }

    /** One decimal below ten, none from there on; no sign. */
    public static String number(double value) {
        double size = Math.abs(rounded(value));
        return String.format(Locale.GERMANY, size < 10 ? "%.1f" : "%.0f", size);
    }

    /** A converted price: "93,5". */
    public static String price(double price) {
        return String.format(Locale.GERMANY, "%.1f", price);
    }

    /** "2.000 €", "158 €": whole euros, the size without a sign. */
    public static String euros(double amount) {
        return String.format(Locale.GERMANY, "%,.0f €", Math.abs(amount));
    }

    /** "+168 €", "−158 €". */
    public static String signedEuros(double amount) {
        long rounded = Math.round(amount);
        return (rounded > 0 ? "+" : rounded < 0 ? "−" : "") + euros(rounded);
    }

    /** The result as a multiple of what was risked: "+1,3 R". */
    public static String risk(double multiple) {
        double rounded = Math.round(multiple * 10) / 10.0;
        return (rounded > 0 ? "+" : rounded < 0 ? "−" : "") + String.format(Locale.GERMANY, "%.1f R", Math.abs(rounded));
    }

    /** "einem Tag", "4 Tagen", as they follow "nach" and "in". */
    public static String days(int days) {
        return days == 1 ? "einem Tag" : days + " Tagen";
    }

    /** Trading days as whole weeks, at least one. */
    public static int weeks(int days) {
        return Math.max(1, Math.round(days / 5f));
    }

    /** "vier Wochen", the way one says how long something is to last. */
    public static String forWeeks(int days) {
        int weeks = weeks(days);
        String[] words = {"", "eine Woche", "zwei", "drei", "vier", "fünf", "sechs", "sieben", "acht", "neun", "zehn", "elf", "zwölf"};
        return weeks == 1 ? words[1] : (weeks < words.length ? words[weeks] : String.valueOf(weeks)) + " Wochen";
    }

    /** What one warrant costs: "0,82 €". */
    public static String piece(double euros) {
        return String.format(Locale.GERMANY, "%.2f €", euros);
    }

    private static double rounded(double value) {
        return Math.abs(value) < 9.95 ? Math.round(value * 10) / 10.0 : Math.round(value);
    }
}
