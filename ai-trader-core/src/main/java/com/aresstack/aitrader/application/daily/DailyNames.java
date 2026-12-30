package com.aresstack.aitrader.application.daily;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The ways a security can be called in a sentence. A master data name such as "Demo Industrie AG Inhaber-Aktien
 * o.N." is never spoken like that; the short name is what a reader knows.
 */
final class DailyNames {
    /** Legal forms and share classes at the end of a master data name. */
    private static final Pattern TAIL = Pattern.compile("[ ,]+(?:ag|se|sa|s\\.a\\.|nv|n\\.v\\.|plc|spa|s\\.p\\.a\\.|ab|asa|oyj|kgaa|gmbh|co\\.? kgaa|& co\\.?( kgaa)?|inc\\.?"
            + "|corp\\.?|corporation|co\\.?|company|ltd\\.?|limited|holdings?|group|vz\\.?|st\\.?|adr|adrs|class [a-c]|cl\\.? ?[a-c]|reg\\.?|registered shares.*"
            + "|(inhaber|namens|stamm|vorzugs)[- ]?aktien.*|(sponsored|unsponsored).*|o\\.? ?n\\.?|dl ?-?[,.\\d]+|eo ?-?[,.\\d]+)$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    /** Words that name half the list, not one company. */
    private static final Set<String> COMMON = Set.of("deutsche", "american", "united", "general", "first", "the", "demo", "bank",
            "international", "global", "royal", "national", "european", "new", "swiss", "west", "north", "south");

    private DailyNames() {
    }

    /** The name without legal form and share class, e.g. "Demo Industrie". */
    static String brief(String name) {
        String text = name == null ? "" : name.strip().replaceAll("\\s+", " ");
        for (int round = 0; round < 6; round++) {
            String cut = TAIL.matcher(text).replaceFirst("").strip();
            // A company called "Group AG" keeps something to be called by.
            if (cut.equals(text) || cut.length() < 2) break;
            text = cut;
        }
        return text;
    }

    /** Every way to call the security: the full name, the brief one, and its first word when it stands for the company alone. */
    static List<String> of(String name) {
        Set<String> names = new LinkedHashSet<>();
        String full = name == null ? "" : name.strip().replaceAll("\\s+", " ");
        if (full.isEmpty()) return List.of();
        String brief = brief(full);
        names.add(full);
        names.add(brief);
        String first = brief.split(" ")[0].replaceAll("[,.]+$", "");
        if (first.length() >= 4 && !first.equals(brief) && !COMMON.contains(first.toLowerCase(Locale.ROOT))) names.add(first);
        return List.copyOf(names);
    }

    /**
     * The names of several securities with every name removed that would fit more than one of them: "Siemens" is
     * neither Siemens AG nor Siemens Energy AG when both are on the list.
     */
    static <K> Map<K, List<String>> distinct(Map<K, String> securities) {
        Map<String, Integer> uses = new LinkedHashMap<>();
        Map<K, List<String>> all = new LinkedHashMap<>();
        securities.forEach((key, name) -> {
            List<String> names = of(name);
            all.put(key, names);
            names.forEach(each -> uses.merge(each.toLowerCase(Locale.GERMAN), 1, Integer::sum));
        });
        Map<K, List<String>> result = new LinkedHashMap<>();
        all.forEach((key, names) -> {
            List<String> own = new ArrayList<>();
            for (int i = 0; i < names.size(); i++) {
                if (i == 0 || uses.get(names.get(i).toLowerCase(Locale.GERMAN)) == 1) own.add(names.get(i));
            }
            result.put(key, List.copyOf(own));
        });
        return result;
    }

    /** The name a sentence uses: the brief one unless it stands for several of the listed securities. */
    static String spoken(List<String> names) {
        return names.size() > 1 ? names.get(1) : names.isEmpty() ? "" : names.getFirst();
    }

    /** Where any of the names stands in the text as a word of its own; -1 for nowhere. */
    static int find(String text, Collection<String> names) {
        int first = -1;
        for (String name : names) {
            int at = find(text, name);
            if (at >= 0 && (first < 0 || at < first)) first = at;
        }
        return first;
    }

    static int find(String text, String name) {
        if (name.isEmpty()) return -1;
        String in = text.toLowerCase(Locale.GERMAN);
        String wanted = name.toLowerCase(Locale.GERMAN);
        for (int at = in.indexOf(wanted); at >= 0; at = in.indexOf(wanted, at + 1)) {
            int end = at + wanted.length();
            boolean startsWord = at == 0 || !Character.isLetterOrDigit(in.charAt(at - 1));
            // "DAX" is meant by "DAX-Werte" and "des DAXes" is not a form anybody writes; "Demos" for "Demo" is.
            boolean endsWord = end == in.length() || !Character.isLetterOrDigit(in.charAt(end))
                    || in.charAt(end) == 's' && (end + 1 == in.length() || !Character.isLetterOrDigit(in.charAt(end + 1)));
            if (startsWord && endsWord) return at;
        }
        return -1;
    }
}
