package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.EventSubject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Company names as people say them: "NVIDIA Corp" is "NVIDIA", "SAP SE ADR" is "SAP". */
public final class CompanyNames {
    /** Legal forms and share descriptions at the end of a name. */
    private static final Set<String> TAIL = Set.of("inc", "incorporated", "corp", "corporation", "co", "company", "companies", "plc", "ltd",
            "limited", "llc", "lp", "ag", "se", "sa", "nv", "ab", "asa", "oyj", "spa", "kgaa", "kg", "gmbh", "group", "holding", "holdings",
            "adr", "ads", "adrs", "aktie", "aktien", "namensaktien", "inhaberaktien", "vorzugsaktien", "stammaktien", "vorzüge", "namens",
            "inhaber", "aktiengesellschaft", "vz", "vzo", "st", "na", "on", "o", "n", "reg", "class", "cl", "a", "b", "c", "common", "stock",
            "shares", "ordinary", "sponsored", "and", "&", "und", "the", "new", "del");

    /** Words that name half the list, not one company. */
    private static final Set<String> COMMON = Set.of("deutsche", "american", "united", "general", "first", "the", "demo", "bank",
            "international", "global", "royal", "national", "european", "new", "swiss", "west", "north", "south");

    private static final Set<String> AMERICAN = Set.of("inc", "incorporated", "corp", "corporation");
    private static final Set<String> EUROPEAN = Set.of("ag", "aktiengesellschaft", "se", "sa", "nv", "ab", "asa", "oyj", "spa", "kgaa", "kg", "gmbh");

    /** Where a company is at home as far as its legal form tells. */
    enum Home {
        AMERICA, EUROPE, UNKNOWN
    }

    private CompanyNames() {
    }

    /** The name without what lawyers and exchanges add to its end; a name that consists of nothing else stays. */
    public static String shortName(String name) {
        if (name == null) return "";
        List<String> words = new ArrayList<>(Arrays.asList(name.strip().split("\\s+")));
        while (words.size() > 1 && TAIL.contains(plain(words.get(words.size() - 1)))) words.remove(words.size() - 1);
        String text = String.join(" ", words);
        while (text.endsWith(",") || text.endsWith("-") || text.endsWith("&")) text = text.substring(0, text.length() - 1).strip();
        return text;
    }

    /** The first word of a short name where it stands for the company alone, e.g. "Siemens" of "Siemens Energy"; empty otherwise. */
    public static String firstWord(String shortName) {
        String first = shortName.split(" ")[0].replaceAll("[,.]+$", "");
        return first.length() >= 4 && !first.equals(shortName) && !COMMON.contains(first.toLowerCase(Locale.ROOT)) ? first : "";
    }

    /** What to call the company of an event: its short name, else its ticker or ISIN. */
    static String of(EventSubject subject) {
        String name = shortName(subject.name());
        return name.isEmpty() ? subject.display() : name;
    }

    /** Merck & Co. Inc. and Merck KGaA have the same short name and nothing else in common; their legal forms tell them apart. */
    static Home home(String name) {
        if (name == null) return Home.UNKNOWN;
        String[] words = name.strip().split("\\s+");
        for (int index = words.length - 1; index > 0; index--) {
            String word = plain(words[index]);
            if (AMERICAN.contains(word)) return Home.AMERICA;
            if (EUROPEAN.contains(word)) return Home.EUROPE;
            if (!TAIL.contains(word)) break;
        }
        return Home.UNKNOWN;
    }

    /** What two spellings of one company have in common, for comparing. */
    static String key(String name) {
        return shortName(name).toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{Nd}]", "");
    }

    private static String plain(String word) {
        String text = word.toLowerCase(Locale.ROOT).replace(".", "").replace(",", "").replace("(", "").replace(")", "").replace("-", "");
        return text.isEmpty() ? "&" : text;
    }
}
