package com.aresstack.aitrader.analysis.research.sectors;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/** German number texts of the sector views: signs are always visible, missing values never read as zero. */
public final class SectorText {
    public static final String MISSING = "k. A.";
    private static final DecimalFormatSymbols SYMBOLS = DecimalFormatSymbols.getInstance(Locale.GERMANY);

    private SectorText() {
    }

    /** {@code -4.0} becomes "−4,00 %", {@code 0.5} "+0,50 %", zero "0,00 %", null "k. A.". */
    public static String percent(BigDecimal value) {
        return value == null ? MISSING : signed(value, "0.00") + " %";
    }

    /** Percentage points, e.g. "−3,5 PP". */
    public static String points(BigDecimal value) {
        return value == null ? MISSING : signed(value, "0.0#") + " PP";
    }

    /** A share without sign, e.g. "30 %". */
    public static String share(BigDecimal value) {
        return value == null ? MISSING : new DecimalFormat("0.#", SYMBOLS).format(value.setScale(1, RoundingMode.HALF_UP)) + " %";
    }

    /** Capitalisation in short form, e.g. "38,3 Mrd." or "950 Mio.". */
    public static String capital(BigDecimal value, String currency) {
        if (value == null) return MISSING;
        String unit = currency == null ? "" : " " + currency;
        DecimalFormat format = new DecimalFormat("#,##0.#", SYMBOLS);
        BigDecimal billion = BigDecimal.valueOf(1_000_000_000L);
        BigDecimal million = BigDecimal.valueOf(1_000_000L);
        if (value.abs().compareTo(billion) >= 0) return format.format(value.divide(billion, 1, RoundingMode.HALF_UP)) + " Mrd." + unit;
        if (value.abs().compareTo(million) >= 0) return format.format(value.divide(million, 0, RoundingMode.HALF_UP)) + " Mio." + unit;
        return format.format(value) + unit;
    }

    private static String signed(BigDecimal value, String pattern) {
        DecimalFormat format = new DecimalFormat(pattern, SYMBOLS);
        format.setRoundingMode(RoundingMode.HALF_UP);
        String text = format.format(value.abs());
        boolean zero = new BigDecimal(text.replace(',', '.')).signum() == 0;
        if (zero) return text;
        return (value.signum() < 0 ? "−" : "+") + text;
    }
}
