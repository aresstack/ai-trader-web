package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.EventSubject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Company names as people say them: "NVIDIA Corp" is "NVIDIA", "SAP SE ADR" is "SAP", "International Business Machines Corp" is "IBM". */
public final class CompanyNames {
    /** Legal forms and share descriptions at the end of a name. */
    private static final Set<String> TAIL = Set.of("inc", "incorporated", "corp", "corporation", "co", "company", "companies", "plc", "ltd",
            "limited", "llc", "lp", "ag", "se", "sa", "nv", "ab", "asa", "oyj", "spa", "kgaa", "kg", "gmbh", "group", "holding", "holdings",
            "adr", "ads", "adrs", "aktie", "aktien", "namensaktien", "inhaberaktien", "vorzugsaktien", "stammaktien", "vorzüge", "namens",
            "inhaber", "aktiengesellschaft", "vz", "vzo", "st", "na", "on", "o", "n", "reg", "class", "cl", "a", "b", "c", "common", "stock",
            "shares", "ordinary", "sponsored", "and", "&", "und", "the", "new", "del", "cos", "sab", "de", "cv", "sa/nv", "coltd", "l", "p");

    /** Words that name half the list, not one company. */
    private static final Set<String> COMMON = Set.of("deutsche", "american", "united", "general", "first", "the", "demo", "bank",
            "international", "global", "royal", "national", "european", "new", "swiss", "west", "north", "south");

    private static final Set<String> AMERICAN = Set.of("inc", "incorporated", "corp", "corporation");
    private static final Set<String> EUROPEAN = Set.of("ag", "aktiengesellschaft", "se", "sa", "nv", "ab", "asa", "oyj", "spa", "kgaa", "kg", "gmbh");

    /** Where a bank is registered, which tells it from another one of the same name: "Eagle Bancorp Inc (MD)", "Peoples Bancorp Inc (Marietta, OH)". */
    private static final Pattern PLACE = Pattern.compile("\\s*\\((?:[^()]*,\\s*)?[A-Z]{2}\\)\\z");
    /** A preferred share, with a price and dividends of its own: "Strategy Inc - VR PRF PERPETUAL USD 100 - Ser A". */
    private static final Pattern PREFERRED = Pattern.compile("(.+?) - .*?\\bPRF\\b.*?(?: - Ser (\\w+))?");
    /** A source that gives every word a capital letter does so to these as well: "Bank Of America". */
    private static final Pattern SMALL_WORD = Pattern.compile("(?<=\\S )(?:Of|And|The|For)(?= \\S)");
    /** What people call a company, by the letters of the name a source writes; from {@code company-names.txt}. */
    private static final Map<String, String> KNOWN = known();

    /** Where a company is at home as far as its legal form tells. */
    enum Home {
        AMERICA, EUROPE, UNKNOWN
    }

    private CompanyNames() {
    }

    /** The name without what lawyers and exchanges add to its end; a name that consists of nothing else stays. */
    public static String shortName(String name) {
        if (name == null) return "";
        List<String> words = new ArrayList<>(Arrays.asList(PLACE.matcher(name.strip()).replaceFirst("").split("\\s+")));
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

    /** Whether the name is that of a preferred share, which is another paper than the share of the company. */
    static boolean preferred(String name) {
        return name != null && PREFERRED.matcher(name.strip()).matches();
    }

    /** The name to show: the one everybody knows, else the short name with its small words in small letters. */
    public static String spoken(String name) {
        Matcher preferred = PREFERRED.matcher(name == null ? "" : name.strip());
        if (preferred.matches()) return spoken(preferred.group(1)) + " Vorzugsaktie" + (preferred.group(2) == null ? "" : " " + preferred.group(2));
        String known = KNOWN.get(letters(name));
        if (known != null) return known;
        String brief = shortName(name);
        known = KNOWN.get(letters(brief));
        return known != null ? known : SMALL_WORD.matcher(brief).replaceAll(word -> word.group().toLowerCase(Locale.ROOT));
    }

    /** What to call the company of an event: its name as people say it, else its ticker or ISIN. */
    static String of(EventSubject subject) {
        String name = spoken(subject.name());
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
        return letters(spoken(name));
    }

    private static String letters(String name) {
        return name == null ? "" : name.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{Nd}]", "");
    }

    private static Map<String, String> known() {
        try (InputStream stream = Objects.requireNonNull(CompanyNames.class.getResourceAsStream("company-names.txt"), "company-names.txt");
             BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            Map<String, String> names = new HashMap<>();
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                if (line.isBlank() || line.startsWith("#")) continue;
                int arrow = line.indexOf('>');
                names.put(letters(arrow < 0 ? line : line.substring(0, arrow)), line.substring(arrow + 1).strip());
            }
            return Map.copyOf(names);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static String plain(String word) {
        String text = word.toLowerCase(Locale.ROOT).replace(".", "").replace(",", "").replace("(", "").replace(")", "").replace("-", "");
        return text.isEmpty() ? "&" : text;
    }
}
