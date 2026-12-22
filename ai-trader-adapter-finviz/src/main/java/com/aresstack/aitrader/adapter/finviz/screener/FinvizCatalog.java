package com.aresstack.aitrader.adapter.finviz.screener;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * German labels for Finviz filter, view and order codes. Codes without a label are shown as
 * they are, so a profile with any Finviz filter stays usable; the filter itself is always passed
 * on unchanged.
 */
final class FinvizCatalog {
    private static final Map<String, String> INDEXES = Map.of("sp500", "S&P 500", "ndx", "Nasdaq 100", "dji", "Dow Jones",
            "rut", "Russell 2000");
    private static final Map<String, String> VIEWS = Map.of("111", "Overview", "121", "Valuation", "131", "Ownership",
            "141", "Performance", "151", "Custom", "161", "Financial", "171", "Technical");
    private static final Map<String, String> ORDERS = Map.ofEntries(Map.entry("earningsdate", "Earnings Date"),
            Map.entry("ticker", "Ticker"), Map.entry("company", "Unternehmen"), Map.entry("marketcap", "Marktkapitalisierung"),
            Map.entry("change", "Tagesveränderung"), Map.entry("price", "Kurs"), Map.entry("volume", "Volumen"),
            Map.entry("rsi", "RSI (14)"), Map.entry("dividendyield", "Dividendenrendite"), Map.entry("pe", "KGV"),
            Map.entry("sector", "Sektor"), Map.entry("industry", "Branche"));
    private static final Pattern RSI = Pattern.compile("ta_rsi_(os|ob)(\\d+)");
    private static final Pattern SMA = Pattern.compile("ta_sma(\\d+)_(pa|pb)(\\d*)");
    private static final Pattern CHANGE = Pattern.compile("ta_change_(u|d)(\\d*)");
    private static final Pattern VOLUME = Pattern.compile("sh_(avgvol|curvol)_(o|u)(\\d+)");
    private static final Pattern PRICE = Pattern.compile("sh_price_(o|u)(\\d+)");

    private FinvizCatalog() {
    }

    static String filter(String code) {
        String value = code.toLowerCase(Locale.ROOT);
        if (value.startsWith("idx_")) return INDEXES.getOrDefault(value.substring(4), "Index " + value.substring(4));
        Matcher rsi = RSI.matcher(value);
        if (rsi.matches()) return "RSI (14) " + (rsi.group(1).equals("os") ? "unter " : "über ") + rsi.group(2);
        Matcher sma = SMA.matcher(value);
        if (sma.matches()) {
            return "Kurs " + (sma.group(2).equals("pa") ? "über" : "unter") + " SMA " + sma.group(1)
                    + (sma.group(3).isEmpty() ? "" : " (mind. " + sma.group(3) + " %)");
        }
        Matcher change = CHANGE.matcher(value);
        if (change.matches()) {
            String side = change.group(1).equals("d") ? "Tagesverlust" : "Tagesgewinn";
            return change.group(2).isEmpty() ? side : side + " über " + change.group(2) + " %";
        }
        Matcher volume = VOLUME.matcher(value);
        if (volume.matches()) {
            String kind = volume.group(1).equals("avgvol") ? "Durchschnittliches Tagesvolumen" : "Tagesvolumen";
            return kind + (volume.group(2).equals("o") ? " über " : " unter ") + thousands(volume.group(3)) + " Aktien"
                    + (volume.group(1).equals("avgvol") ? " (3 Monate)" : "");
        }
        Matcher price = PRICE.matcher(value);
        if (price.matches()) return "Kurs " + (price.group(1).equals("o") ? "über " : "unter ") + price.group(2) + " $";
        return "Finviz-Filter " + code;
    }

    /** The index a profile is restricted to; empty when it has no index filter. */
    static String universe(Iterable<String> filters) {
        for (String code : filters) {
            String value = code.toLowerCase(Locale.ROOT);
            if (value.startsWith("idx_")) return INDEXES.getOrDefault(value.substring(4), "");
        }
        return "";
    }

    static String view(String code) {
        if (code.isEmpty()) return "";
        return VIEWS.getOrDefault(code, "Ansicht " + code);
    }

    static String order(String code) {
        if (code.isEmpty()) return "";
        boolean descending = code.startsWith("-");
        String key = descending ? code.substring(1) : code;
        return ORDERS.getOrDefault(key.toLowerCase(Locale.ROOT), key) + (descending ? " absteigend" : " aufsteigend");
    }

    /** Finviz states volumes in thousands: 2000 is 2 million shares. */
    private static String thousands(String digits) {
        long value = Long.parseLong(digits);
        if (value >= 1000 && value % 100 == 0) {
            String millions = value % 1000 == 0 ? String.valueOf(value / 1000) : (value / 1000) + "," + (value % 1000) / 100;
            return millions + " Mio.";
        }
        return value + " Tsd.";
    }
}
