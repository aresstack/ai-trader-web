package com.aresstack.aitrader.adapter.sec;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds a company of the SEC's list by the name a broker writes, e.g. "ALLOGENE THERAP. DL-,001" for "Allogene
 * Therapeutics, Inc.": legal forms, par values and share descriptions are left out, the words may stand in another
 * order, and a shortened word counts when it begins the right one. Only a name that fits exactly one company counts.
 */
final class SecNames {
    private static final Set<String> NOISE = Set.of("inc", "incorporated", "corp", "corporation", "co", "cos", "company", "companies",
            "ltd", "limited", "plc", "the", "holdings", "holding", "hldg", "hldgs", "hld", "group", "grp", "sa", "nv", "ag", "se", "lp",
            "llc", "llp", "aktiengesellschaft", "trust", "new", "de", "registered", "reg", "shares", "shs", "sh", "class", "cl", "common",
            "stock", "com", "dl", "eo", "ls", "yn", "on", "o", "n", "adr", "ads", "sp", "spadr", "spon", "sponsored", "depositary",
            "receipts", "cdi", "vtg", "non", "a", "b", "c", "z", "i", "ii", "and", "spa", "ab", "asa", "oyj", "kgaa", "sarl");
    /** "AMERICAN TOWER CORP /MA/", "Arm Holdings plc /UK". */
    private static final Pattern PLACE = Pattern.compile("\\s*[/\\\\](?:[a-z]{2,4})[/\\\\]?\\s*$");
    /** "DL-,001", "EO 1,50". */
    private static final Pattern PAR_VALUE = Pattern.compile("\\b(?:dl|eo|ls|hd|cd|sf|yc|rc)\\s*-?\\s*[,.]?\\d[\\d,.]*");
    private static final Pattern FRACTION = Pattern.compile("(?<=\\s)-?,\\d+");
    /** "N.V." and "NV", "U.S." and "US" are the same. */
    private static final Pattern INITIALS = Pattern.compile("\\b(\\p{L})\\.(?=\\p{L}\\b)");
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{Nd}]+");
    /** A shortened name needs some substance before it may stand for a longer one. */
    private static final int LETTERS_FOR_SHORTENED = 6;

    /** Several companies fit, one fits, or none does. */
    record Hit(List<String> ciks, boolean shortened) {
        boolean unique() {
            return ciks.size() == 1;
        }
    }

    private record Named(String cik, List<String> words) {
    }

    private final Map<String, Set<String>> exact = new LinkedHashMap<>();
    private final Map<String, Set<String>> anyOrder = new LinkedHashMap<>();
    private final Map<Character, List<Named>> byFirstLetter = new LinkedHashMap<>();

    SecNames(List<SecDirectory.Company> companies) {
        Set<String> seen = new LinkedHashSet<>();
        for (SecDirectory.Company company : companies) {
            if (!seen.add(company.cik())) continue;
            List<String> words = words(company.title(), true);
            if (words.isEmpty()) continue;
            // Written together or apart, "ExxonMobil" and "Exxon Mobil" are one name.
            exact.computeIfAbsent(String.join("", words), key -> new LinkedHashSet<>()).add(company.cik());
            anyOrder.computeIfAbsent(sorted(words), key -> new LinkedHashSet<>()).add(company.cik());
            byFirstLetter.computeIfAbsent(words.get(0).charAt(0), key -> new ArrayList<>()).add(new Named(company.cik(), words));
        }
    }

    Hit find(String name) {
        List<String> words = words(name, false);
        if (words.isEmpty()) return new Hit(List.of(), false);
        Set<String> same = exact.get(String.join("", words));
        if (same == null) same = anyOrder.get(sorted(words));
        if (same != null) return new Hit(List.copyOf(same), false);
        if (words.stream().mapToInt(String::length).sum() < LETTERS_FOR_SHORTENED) return new Hit(List.of(), false);
        List<Named> beginning = byFirstLetter.getOrDefault(words.get(0).charAt(0), List.of()).stream()
                .filter(company -> begins(words, company.words())).toList();
        if (beginning.size() > 1) {
            List<Named> asLong = beginning.stream().filter(company -> company.words().size() == words.size()).toList();
            if (asLong.size() == 1) beginning = asLong;
        }
        return new Hit(beginning.stream().map(Named::cik).toList(), true);
    }

    /** Every word of the short name begins the word at the same place; the full name may go on. */
    private static boolean begins(List<String> shortened, List<String> full) {
        if (shortened.size() > full.size()) return false;
        for (int index = 0; index < shortened.size(); index++) {
            if (!full.get(index).startsWith(shortened.get(index))) return false;
        }
        return true;
    }

    private static String sorted(List<String> words) {
        String[] copy = words.toArray(String[]::new);
        Arrays.sort(copy);
        return String.join(" ", copy);
    }

    /** The words that tell a company from others, in lower case. */
    static List<String> words(String name, boolean fromSec) {
        if (name == null) return List.of();
        String text = name.toLowerCase(Locale.ROOT).replace("'", "").replace("’", "");
        if (fromSec) text = PLACE.matcher(PLACE.matcher(text).replaceFirst("")).replaceFirst("");
        text = text.replace("&", " and ").replace("+", " and ");
        text = INITIALS.matcher(FRACTION.matcher(PAR_VALUE.matcher(text).replaceAll(" ")).replaceAll(" ")).replaceAll("$1");
        List<String> words = new ArrayList<>();
        Matcher matcher = WORD.matcher(text);
        while (matcher.find()) {
            String word = matcher.group();
            if (!NOISE.contains(word) && !word.chars().allMatch(Character::isDigit)) words.add(word);
        }
        return words;
    }
}
