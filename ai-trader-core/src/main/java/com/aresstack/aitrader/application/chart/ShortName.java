package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.domain.Instrument;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The name of a security as short as it stays recognisable, for a legend or a small box: without the legal
 * form, the kind of share and its nominal value, which a provider writes behind every name.
 */
public final class ShortName {
    public static final int LONGEST = 18;
    private static final Set<String> NOISE = Set.of("ag", "se", "inc", "corp", "corporation", "co", "company", "plc", "ltd", "limited", "nv", "sa", "spa", "asa", "ab",
            "oyj", "kgaa", "kg", "gmbh", "llc", "lp", "holding", "holdings", "group", "adr", "gdr", "reg", "registered", "namens", "namensaktien", "inh", "inhaber", "inhaberaktien", "vz", "vzo",
            "vna", "na", "st", "stammaktien", "vorzugsaktien", "class", "cl", "shs", "shares", "common", "stock", "index", "rth", "drm", "performance", "kurs");
    /** A nominal value such as "DL-,001", "-,00001", "EO 1" or "o.N."; nothing after it belongs to the name. */
    private static final Pattern NOMINAL = Pattern.compile("(?i)\\s((dl|eo|sf|ls|yn|dk|sk|nk|cd|hd)\\s?-?\\s?[,.]?\\d|-[,.]\\d|o\\.\\s?n\\.?(\\s|$)|on$).*");

    private ShortName() {
    }

    public static String of(Instrument instrument) {
        if (instrument == null) return "";
        String name = of(instrument.name());
        if (!name.isEmpty()) return name;
        return !instrument.symbol().isBlank() ? instrument.symbol().strip() : !instrument.wkn().isBlank() ? instrument.wkn().strip() : instrument.isin();
    }

    public static String of(String name) {
        String text = whole(name);
        if (text.length() <= LONGEST) return text;
        // Whole words first; a single long one is cut.
        StringBuilder shorter = new StringBuilder();
        for (String word : text.split(" ")) {
            if (!shorter.isEmpty() && shorter.length() + 1 + word.length() > LONGEST) break;
            if (!shorter.isEmpty()) shorter.append(' ');
            shorter.append(word);
        }
        return shorter.length() <= LONGEST ? shorter.toString() : shorter.substring(0, LONGEST - 1) + "…";
    }

    /** The same however long it is: what to search for, because every source writes the legal form in its own way. */
    public static String whole(String name) {
        if (name == null || name.isBlank()) return "";
        List<String> kept = new ArrayList<>();
        for (String word : NOMINAL.matcher(name.strip()).replaceFirst("").split("[\\s,()]+")) {
            if (word.isEmpty()) continue;
            if (!kept.isEmpty()) {
                String plain = word.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{Nd}&]", "");
                if (NOISE.contains(plain) || plain.equals("performanceindex") || plain.length() == 1 && Character.isLetter(plain.charAt(0))) continue;
            }
            kept.add(word);
        }
        while (kept.size() > 1 && kept.getLast().equals("&")) kept.removeLast();
        return String.join(" ", kept);
    }
}
