package com.aresstack.aitrader.analysis.research.etf;

import com.aresstack.aitrader.domain.research.etf.EtfIndexIdentity;
import com.aresstack.aitrader.domain.research.etf.EtfProduct;
import com.aresstack.aitrader.domain.research.etf.EtfProduct.Distribution;
import com.aresstack.aitrader.domain.research.etf.EtfProduct.Hedging;
import com.aresstack.aitrader.domain.research.etf.EtfProduct.Leverage;
import com.aresstack.aitrader.domain.research.etf.EtfProduct.Replication;
import com.aresstack.aitrader.domain.research.etf.EtfProduct.Ucits;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads what a fund's name states: the index family with the additions that make it a different
 * index, and the share class (use of income, hedging, currency, UCITS, leverage). Only stated
 * facts are taken; every attribute read here carries the provenance "Name". Words between the
 * index family and the fund designation that are not known share-class words count as additions
 * to the index, so an unknown variant is never taken for the plain index.
 */
public final class EtfNames {
    /** Provenance of everything read from a name. */
    public static final String FROM_NAME = "Name";

    /**
     * One index family with the spellings it is recognised by.
     *
     * @param phrases spellings, matched on word boundaries and ignoring case
     */
    public record Family(String id, String label, List<String> phrases) {
        public Family {
            phrases = List.copyOf(phrases);
        }
    }

    private static final List<Family> DEFAULT_FAMILIES = List.of(
            new Family("MSCI_ACWI", "MSCI ACWI", List.of("MSCI ACWI", "MSCI All Country World", "MSCI AC World")),
            new Family("MSCI_WORLD", "MSCI World", List.of("MSCI World")),
            new Family("FTSE_ALL_WORLD", "FTSE All-World", List.of("FTSE All-World", "FTSE All World")),
            new Family("FTSE_DEVELOPED", "FTSE Developed", List.of("FTSE Developed World", "FTSE Developed")),
            new Family("MSCI_EM", "MSCI Emerging Markets", List.of("MSCI Emerging Markets", "MSCI EM")),
            new Family("MSCI_EUROPE", "MSCI Europe", List.of("MSCI Europe")),
            new Family("MSCI_USA", "MSCI USA", List.of("MSCI USA")),
            new Family("SP_500", "S&P 500", List.of("S&P 500", "S&P500")),
            new Family("NASDAQ_100", "Nasdaq-100", List.of("Nasdaq-100", "Nasdaq 100")),
            new Family("STOXX_EUROPE_600", "STOXX Europe 600", List.of("STOXX Europe 600")),
            new Family("EURO_STOXX_50", "EURO STOXX 50", List.of("EURO STOXX 50")));

    private static final List<String> PROVIDERS = List.of("iShares", "Xtrackers", "Vanguard", "Amundi", "Lyxor", "SPDR",
            "Invesco", "HSBC", "UBS", "Deka", "BNP Paribas", "WisdomTree", "VanEck", "Franklin", "Fidelity", "JPMorgan",
            "L&G", "Legal & General", "Scalable", "State Street", "Schwab", "ComStage", "Ossiam", "First Trust", "Global X");

    private static final Set<String> CURRENCIES = Set.of("USD", "EUR", "GBP", "CHF", "JPY", "SEK", "AUD", "CAD");
    /** Short codes of German security names: currency plus A (accumulating) or D (distributing). */
    private static final Map<String, String> SHORT_CURRENCY = Map.of("DL", "USD", "EO", "EUR", "LS", "GBP", "SF", "CHF", "YN", "JPY");
    private static final Pattern SHORT_CLASS = Pattern.compile("(DL|EO|LS|SF|YN)([AD])");
    private static final Pattern NUMBERED_CLASS = Pattern.compile("\\d{1,2}([CD])");
    /** Where the index name ends inside a fund name. */
    private static final Pattern EXCHANGE_TRADED = Pattern.compile("(?i)\\b(ETF|UCITS|ETC)\\b");
    private static final Pattern DESIGNATION = Pattern.compile("(?i)(\\bUCITS\\b|\\bU\\.?C?\\.?\\s?ETF\\b|\\bETF\\b|\\bETN\\b|\\bETC\\b|\\bIndex Fund\\b|\\bFund\\b|\\(| - |,)");
    private static final Pattern LEVERAGED = Pattern.compile("(?i)(\\bleveraged?\\b|\\bgehebelt\\b|(?<![\\w.])[+]?[2-9]x\\b|\\bx[2-9]\\b|\\bultra\\b|\\bdaily \\(?[2-9]x\\)?|\\blevdax\\b)");
    private static final Pattern INVERSE = Pattern.compile("(?i)(\\binverse\\b|\\binvers\\b|\\bshort\\b|\\bbear\\b|-[1-9]x\\b)");
    private static final Pattern SHORT_TERM = Pattern.compile("(?i)\\b(ultra[- ]?)?short[- ](term|duration|dated|maturity|treasury|bond)");

    private final List<Family> families;

    public EtfNames() {
        this(DEFAULT_FAMILIES);
    }

    /** With an own list of index families; longer spellings win over shorter ones. */
    public EtfNames(List<Family> families) {
        this.families = List.copyOf(families);
    }

    public static List<Family> defaultFamilies() {
        return DEFAULT_FAMILIES;
    }

    /** Label of a family id, or the id itself when unknown. */
    public String label(String familyId) {
        return families.stream().filter(family -> family.id().equals(familyId)).map(Family::label).findFirst().orElse(familyId);
    }

    public List<Family> families() {
        return families;
    }

    /** The index a fund name or an index name states; unknown when no family is recognised. */
    public EtfIndexIdentity index(String text) {
        if (text == null || text.isBlank()) return EtfIndexIdentity.unknown("");
        Family best = null;
        int bestStart = -1;
        int bestEnd = -1;
        for (Family family : families) {
            for (String phrase : family.phrases()) {
                Matcher matcher = Pattern.compile("(?i)(?<![\\p{L}\\p{N}])" + Pattern.quote(phrase).replace(" ", "\\E\\s+\\Q") + "(?![\\p{L}\\p{N}])").matcher(text);
                if (matcher.find() && (best == null || matcher.end() - matcher.start() > bestEnd - bestStart)) {
                    best = family;
                    bestStart = matcher.start();
                    bestEnd = matcher.end();
                }
            }
        }
        if (best == null) return EtfIndexIdentity.unknown(text.strip());
        String rest = text.substring(bestEnd);
        Matcher end = DESIGNATION.matcher(rest);
        if (end.find()) rest = rest.substring(0, end.start());
        return new EtfIndexIdentity(best.id(), best.label(), modifiers(rest), text.strip());
    }

    /** Words after the family that are no share-class words, grouped as they stand. */
    private static List<String> modifiers(String rest) {
        List<String> result = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String raw : rest.strip().split("\\s+")) {
            String word = raw.replaceAll("^[\\[{]+|[\\]}]+$", "");
            if (word.isEmpty()) continue;
            if (shareClassWord(word)) {
                if (!current.isEmpty()) result.add(current.toString());
                current.setLength(0);
                continue;
            }
            if (!current.isEmpty()) current.append(' ');
            current.append(normaliseModifier(word));
        }
        if (!current.isEmpty()) result.add(current.toString());
        return result;
    }

    private static String normaliseModifier(String word) {
        String upper = word.toUpperCase(Locale.ROOT);
        if (upper.equals("U.S.") || upper.equals("US") || upper.equals("U.S") || upper.equals("USA")) return "USA";
        if (upper.equals("EX") || upper.equals("EX-")) return "ex";
        return word;
    }

    private static boolean shareClassWord(String word) {
        String upper = word.toUpperCase(Locale.ROOT).replaceAll("[().]", "");
        if (upper.isEmpty()) return true;
        if (CURRENCIES.contains(upper)) return true;
        if (SHORT_CLASS.matcher(upper).matches() || NUMBERED_CLASS.matcher(upper).matches()) return true;
        return switch (upper) {
            case "ACC", "ACCUMULATING", "THESAURIEREND", "THES", "C", "DIST", "DISTRIBUTING", "AUSSCHÜTTEND", "AUSSCH", "D", "DIS",
                 "HEDGED", "HDG", "HEDGE", "CORE", "SWAP", "SYNTHETIC", "PHYSICAL", "DR", "II", "III", "IV", "V" -> true;
            default -> false;
        };
    }

    /**
     * A product from what its name states.
     *
     * @param source name of the source that delivered the row
     */
    public EtfProduct read(String isin, String wkn, String ticker, String name, String source) {
        String text = name == null ? "" : name;
        String upper = text.toUpperCase(Locale.ROOT);
        Map<String, String> provenance = new LinkedHashMap<>();
        EtfIndexIdentity index = index(text);
        if (index.known()) provenance.put("Index", FROM_NAME);

        Ucits ucits = Ucits.UNKNOWN;
        if (upper.contains("UCITS") || upper.matches(".*\\bU\\.?C?\\.?\\s?ETF\\b.*") && upper.matches(".*\\bUC?\\.\\s?ETF\\b.*")) {
            ucits = Ucits.YES;
            provenance.put("UCITS", FROM_NAME);
        } else if (isin != null && isin.strip().toUpperCase(Locale.ROOT).startsWith("US")) {
            ucits = Ucits.NO;
            provenance.put("UCITS", "ISIN (US-Fonds)");
        }

        Distribution distribution = Distribution.UNKNOWN;
        Hedging hedging = Hedging.UNHEDGED;
        String hedgeCurrency = "";
        String fundCurrency = "";
        Replication replication = Replication.UNKNOWN;
        String previous = "";
        for (String raw : text.split("[\\s/]+")) {
            String word = raw.toUpperCase(Locale.ROOT).replaceAll("[().,]", "");
            if (word.isEmpty()) continue;
            Matcher shortClass = SHORT_CLASS.matcher(word);
            Matcher numbered = NUMBERED_CLASS.matcher(word);
            if (shortClass.matches()) {
                fundCurrency = SHORT_CURRENCY.get(shortClass.group(1));
                distribution = shortClass.group(2).equals("A") ? Distribution.ACCUMULATING : Distribution.DISTRIBUTING;
            } else if (numbered.matches()) {
                distribution = numbered.group(1).equals("C") ? Distribution.ACCUMULATING : Distribution.DISTRIBUTING;
            } else if (word.equals("ACC") || word.equals("ACCUMULATING") || word.equals("THESAURIEREND") || word.equals("C") && raw.startsWith("(")) {
                distribution = Distribution.ACCUMULATING;
            } else if (word.equals("DIST") || word.equals("DISTRIBUTING") || word.equals("AUSSCHÜTTEND") || word.equals("DIS") || word.equals("D") && raw.startsWith("(")) {
                distribution = Distribution.DISTRIBUTING;
            } else if (word.equals("HEDGED") || word.equals("HDG") || word.endsWith("-HEDGED") || word.endsWith("-H") && CURRENCIES.contains(word.substring(0, word.length() - 2))) {
                hedging = Hedging.HEDGED;
                String attached = word.contains("-") ? word.substring(0, word.indexOf('-')) : previous;
                if (CURRENCIES.contains(attached)) {
                    hedgeCurrency = attached;
                    if (fundCurrency.equals(attached)) fundCurrency = "";
                }
            } else if (CURRENCIES.contains(word)) {
                fundCurrency = word;
            } else if (word.equals("SWAP") || word.equals("SYNTHETIC")) {
                replication = Replication.SYNTHETIC;
            } else if (word.equals("DR") || word.equals("PHYSICAL")) {
                replication = Replication.PHYSICAL;
            }
            previous = word;
        }
        if (hedging == Hedging.HEDGED && fundCurrency.isEmpty()) fundCurrency = hedgeCurrency;
        if (distribution != Distribution.UNKNOWN) provenance.put("Ausschüttung", FROM_NAME);
        provenance.put("Währungsabsicherung", hedging == Hedging.HEDGED ? FROM_NAME : FROM_NAME + " (kein Absicherungshinweis)");
        if (!fundCurrency.isEmpty()) provenance.put("Fondswährung", FROM_NAME);
        if (replication != Replication.UNKNOWN) provenance.put("Replikation", FROM_NAME);

        Leverage leverage = Leverage.NONE;
        if (INVERSE.matcher(text).find() && !SHORT_TERM.matcher(text).find()) leverage = Leverage.INVERSE;
        else if (LEVERAGED.matcher(text).find() && !SHORT_TERM.matcher(text).find()) leverage = Leverage.LEVERAGED;
        provenance.put("Hebel", leverage == Leverage.NONE ? FROM_NAME + " (kein Hebelhinweis)" : FROM_NAME);

        return new EtfProduct(isin, wkn, ticker, text, provider(text), index, ucits, distribution, hedging, hedgeCurrency,
                replication, leverage, fundCurrency, null, null, null, null, Set.of(source), provenance);
    }

    private static String provider(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        for (String provider : PROVIDERS) {
            if (lower.startsWith(provider.toLowerCase(Locale.ROOT))) return provider;
        }
        return "";
    }

    /** Whether a name designates an exchange-traded fund, or an ETC, its counterpart for gold and other commodities. */
    public static boolean looksLikeEtf(String name) {
        return name != null && EXCHANGE_TRADED.matcher(name).find();
    }
}
