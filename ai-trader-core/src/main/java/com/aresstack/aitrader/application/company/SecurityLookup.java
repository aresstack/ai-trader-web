package com.aresstack.aitrader.application.company;

import com.aresstack.aitrader.application.search.InstrumentDirectory;
import com.aresstack.aitrader.application.search.KnownInstrument;
import com.aresstack.aitrader.domain.Isin;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the security somebody names in words: by ISIN, WKN, US ticker symbol or company name. First in what the
 * application already knows (watchlists, collected index members, the companies of the SEC), which needs no
 * connection, and only then with the broker's search. A name that fits several companies is answered with the list of
 * them instead of a guess, and one that everybody uses for an index, a commodity or a fund is no company at all.
 */
public final class SecurityLookup {
    private static final System.Logger LOG = System.getLogger("com.aresstack.aitrader.application.company");
    private static final long KEEP_MILLIS = 600_000;
    private static final int OTHERS = 8;
    /** From this rank on an index or a commodity goes before a share with the same symbol: WTI is the oil, but DJT is Trump Media. */
    private static final int BETTER_KNOWN = 70;
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{Nd}]+");
    /** Legal forms and share descriptions say nothing about which company is meant. */
    private static final Set<String> NOISE = Set.of("ag", "se", "sa", "nv", "ab", "asa", "oyj", "spa", "plc", "inc", "incorporated", "corp",
            "corporation", "co", "company", "ltd", "limited", "llc", "lp", "kgaa", "kg", "gmbh", "group", "holding", "holdings", "the", "and",
            "und", "aktie", "aktien", "aktiengesellschaft", "namens", "inhaber", "na", "st", "vz", "vzo", "sto", "o", "n", "on", "a", "b", "c",
            "cl", "class", "adr", "ads", "com", "new", "reg", "de", "dl", "eo", "trust");
    /** Names everybody uses although the company is called otherwise. */
    private static final Map<String, String> COMMON = Map.ofEntries(Map.entry("vw", "Volkswagen"), Map.entry("google", "Alphabet"),
            Map.entry("meta", "Meta Platforms"), Map.entry("facebook", "Meta Platforms"), Map.entry("munich re", "Münchener Rück"),
            Map.entry("telekom", "Deutsche Telekom"), Map.entry("lufthansa", "Deutsche Lufthansa"), Map.entry("post", "DHL"),
            Map.entry("deutsche post", "DHL"), Map.entry("eon", "E.ON"), Map.entry("general electric", "GE Aerospace"),
            Map.entry("tsmc", "Taiwan Semiconductor"), Map.entry("toyota", "Toyota Motor"), Map.entry("novo", "Novo Nordisk"));

    /**
     * @param isin   empty when only a US symbol is known
     * @param symbol the ticker symbol in the US; empty when unknown
     */
    public record Security(String isin, String wkn, String symbol, String name) {
        public Security {
            isin = clean(isin).toUpperCase(Locale.ROOT);
            wkn = clean(wkn).toUpperCase(Locale.ROOT);
            // A German ISIN carries the WKN inside.
            if (wkn.isEmpty() && isin.startsWith("DE000") && isin.length() == 12) wkn = isin.substring(5, 11);
            symbol = clean(symbol).toUpperCase(Locale.ROOT);
            name = clean(name);
        }

        /** "NVIDIA Corp. (ISIN US67066G1040, Symbol NVDA)". */
        public String described() {
            List<String> ids = new ArrayList<>();
            if (!isin.isEmpty()) ids.add("ISIN " + isin);
            if (!wkn.isEmpty()) ids.add("WKN " + wkn);
            if (!symbol.isEmpty()) ids.add("US-Symbol " + symbol);
            String title = name.isEmpty() || name.equals(isin) ? "Wertpapier" : name;
            return ids.isEmpty() ? title : title + " (" + String.join(", ", ids) + ")";
        }

        private Security with(Security other) {
            return new Security(or(isin, other.isin), or(wkn, other.wkn), or(symbol, other.symbol), or(name, other.name));
        }

        private static String or(String one, String two) {
            return one.isEmpty() ? two : one;
        }

        private static String clean(String text) {
            return text == null ? "" : text.strip();
        }
    }

    /**
     * @param security the one meant; null when none or several fit
     * @param others   further ones the words could mean, best first
     * @param noShare  what the words name instead of a company, e.g. the index DAX; null otherwise
     */
    public record Answer(Security security, List<Security> others, KnownInstrument noShare) {
        public Answer {
            others = List.copyOf(others);
        }

        public Answer(Security security, List<Security> others) {
            this(security, others, null);
        }

        public boolean found() {
            return security != null;
        }
    }

    private final List<Supplier<List<Security>>> sources;
    private final Function<String, List<Security>> search;
    private List<Security> known = List.of();
    private long knownAt;

    /**
     * @param sources what the application knows without asking anybody, the most telling names first
     * @param search  the broker's search; may be slow, fail or answer nothing
     */
    public SecurityLookup(List<Supplier<List<Security>>> sources, Function<String, List<Security>> search) {
        this.sources = List.copyOf(sources);
        this.search = search == null ? text -> List.of() : search;
    }

    public Answer find(String text) {
        String asked = text == null ? "" : text.strip();
        if (asked.isEmpty()) return new Answer(null, List.of());
        List<Security> all = known();
        String symbol = asked.toUpperCase(Locale.ROOT).replace('.', '-');
        Predicate<Security> hasSymbol = security -> !security.symbol().isEmpty() && security.symbol().replace('.', '-').equals(symbol);
        // Written in capitals it may be a symbol; "Ford" is the car maker and not whoever trades as FORD.
        List<Security> bySymbol = asked.equals(asked.toUpperCase(Locale.ROOT)) ? all.stream().filter(hasSymbol).toList() : List.of();
        // Before any guess by a name: "DAX" also begins Daxor, and "Gold" is what remains of New Gold.
        Optional<KnownInstrument> noShare = InstrumentDirectory.bundled().noShare(asked).filter(known -> bySymbol.isEmpty() || known.rank() >= BETTER_KNOWN);
        if (noShare.isPresent()) return new Answer(null, limited(distinct(bySymbol)), noShare.get());
        if (Isin.valid(asked)) {
            Security named = new Security(asked, "", "", "");
            return new Answer(all.stream().filter(security -> security.isin().equals(named.isin())).findFirst().orElse(named), List.of());
        }
        List<Security> byWkn = all.stream().filter(security -> security.wkn().equalsIgnoreCase(asked)).toList();
        if (!byWkn.isEmpty()) return chosen(byWkn, List.of());

        List<String> words = words(COMMON.getOrDefault(asked.toLowerCase(Locale.ROOT), asked));
        if (words.isEmpty()) return bySymbol.isEmpty() ? searched(asked, words) : chosen(bySymbol, List.of());
        String joined = String.join("", words);
        List<Security> exact = all.stream().filter(security -> String.join("", words(security.name())).equals(joined)).toList();
        // "SAP" is the symbol and the name of the same company; its home share comes first then.
        if (!bySymbol.isEmpty() && !exact.containsAll(bySymbol)) return chosen(bySymbol, exact);
        if (!exact.isEmpty()) return chosen(exact, List.of());
        List<Security> close = all.stream().filter(security -> beginsWhole(joined, words(security.name()))).toList();
        if (close.isEmpty()) close = all.stream().filter(security -> begins(words, words(security.name()))).toList();
        if (close.isEmpty()) close = all.stream().filter(security -> contains(words, words(security.name()))).toList();
        if (!close.isEmpty()) return oneName(close);
        List<Security> anyCase = all.stream().filter(hasSymbol).toList();
        return anyCase.isEmpty() ? searched(asked, words) : chosen(anyCase, List.of());
    }

    /** What the broker finds; its first answer counts only when it bears the name asked for or is the only one. */
    private Answer searched(String asked, List<String> words) {
        List<Security> found;
        try {
            found = search.apply(asked);
        } catch (RuntimeException unavailable) {
            LOG.log(System.Logger.Level.DEBUG, "Suche nach {0} beim Broker: {1}", asked, unavailable.getMessage());
            return new Answer(null, List.of());
        }
        List<Security> usable = distinct(found.stream().filter(security -> !security.isin().isEmpty()).toList());
        if (usable.isEmpty()) return new Answer(null, List.of());
        List<Security> fitting = usable.stream().filter(security -> security.wkn().equalsIgnoreCase(asked) || begins(words, words(security.name()))).toList();
        if (!fitting.isEmpty()) return chosen(fitting, usable);
        return usable.size() == 1 ? new Answer(usable.get(0), List.of()) : new Answer(null, limited(usable));
    }

    /** All of one name, e.g. two share classes: the first stands for the company. Several names: the asker has to choose. */
    private static Answer oneName(List<Security> close) {
        List<Security> distinct = distinct(close);
        List<List<String>> names = distinct.stream().map(security -> words(security.name())).distinct()
                .sorted(Comparator.comparingInt((List<String> name) -> name.size()).thenComparingInt(name -> String.join("", name).length())).toList();
        // "Taiwan Semiconductor Man.." is the same name cut off.
        boolean one = names.stream().allMatch(name -> begins(names.get(0), name)) && (names.size() == 1 || names.get(0).size() > 1);
        return one ? chosen(distinct, List.of()) : new Answer(null, limited(distinct));
    }

    private static Answer chosen(List<Security> best, List<Security> further) {
        List<Security> all = new ArrayList<>(distinct(best));
        Security first = all.get(0);
        for (Security other : distinct(further)) if (!all.contains(other)) all.add(other);
        List<String> name = words(first.name());
        // The same company once more without an ISIN is no alternative.
        List<Security> others = all.stream().filter(security -> security != first && !(security.isin().isEmpty() && words(security.name()).equals(name))).toList();
        return new Answer(first, limited(others));
    }

    /** The first whole words of the name, written together or apart: "JP Morgan" begins "JPMorgan Chase". */
    private static boolean beginsWhole(String asked, List<String> name) {
        StringBuilder beginning = new StringBuilder();
        for (String word : name) if (beginning.append(word).toString().equals(asked)) return true;
        return false;
    }

    /** Each security once: with an ISIN before those without, the share itself before a certificate on it, German ones first, then American ones. */
    private static List<Security> distinct(List<Security> securities) {
        Map<String, Security> once = new LinkedHashMap<>();
        for (Security security : securities) once.putIfAbsent(security.isin().isEmpty() ? "symbol:" + security.symbol() : security.isin(), security);
        List<Security> result = new ArrayList<>(once.values());
        result.sort(Comparator.comparingInt(SecurityLookup::distance));
        return result;
    }

    private static int distance(Security security) {
        if (security.isin().isEmpty()) return 4;
        if (security.name().matches("(?i).*\\b(ADR|ADS|SP\\.ADS|GDR)\\b.*")) return 3;
        return security.isin().startsWith("DE") ? 0 : security.isin().startsWith("US") ? 1 : 2;
    }

    private static List<Security> limited(List<Security> securities) {
        return securities.size() > OTHERS ? securities.subList(0, OTHERS) : securities;
    }

    /** Every word of the shorter name begins the word at the same place. */
    private static boolean begins(List<String> asked, List<String> name) {
        if (asked.isEmpty() || asked.size() > name.size()) return false;
        for (int index = 0; index < asked.size(); index++) if (!name.get(index).startsWith(asked.get(index))) return false;
        return true;
    }

    private static boolean contains(List<String> asked, List<String> name) {
        return asked.stream().allMatch(word -> word.length() > 2 && name.stream().anyMatch(part -> part.startsWith(word)));
    }

    /** The telling words of a company name in small letters without accents: "Münchener Rück AG" and "Muenchener Rueck" are [munchener, ruck]. */
    static List<String> words(String name) {
        String plain = Normalizer.normalize(name == null ? "" : name.replace("ß", "ss").replace("&", " and "), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT).replaceAll("(?<=\\b\\p{L})\\.(?=\\p{L}\\b)", "")
                // The broker writes some names without umlauts: "Hannover Rueck", "Deutsche Boerse".
                .replace("ae", "a").replace("oe", "o").replace("ue", "u");
        List<String> all = new ArrayList<>();
        Matcher matcher = WORD.matcher(plain);
        while (matcher.find()) all.add(matcher.group());
        List<String> telling = all.stream().filter(word -> !NOISE.contains(word)).toList();
        return telling.isEmpty() ? all : telling;
    }

    private synchronized List<Security> known() {
        if (knownAt != 0 && System.currentTimeMillis() - knownAt < KEEP_MILLIS) return known;
        Map<String, Security> byIsin = new LinkedHashMap<>();
        Set<Security> without = new LinkedHashSet<>();
        for (Supplier<List<Security>> source : sources) {
            List<Security> read;
            try {
                read = source.get();
            } catch (RuntimeException unreadable) {
                LOG.log(System.Logger.Level.DEBUG, "Wertpapierliste nicht gelesen: {0}", unreadable.getMessage());
                continue;
            }
            for (Security security : read) {
                if (security.isin().isEmpty()) without.add(security);
                else byIsin.merge(security.isin(), security, Security::with);
            }
        }
        List<Security> all = new ArrayList<>(byIsin.values());
        all.addAll(without);
        known = List.copyOf(all);
        knownAt = System.currentTimeMillis();
        return known;
    }
}
