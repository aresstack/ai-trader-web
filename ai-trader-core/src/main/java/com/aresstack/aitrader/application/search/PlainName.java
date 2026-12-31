package com.aresstack.aitrader.application.search;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The name of a company as one writes it, for those that are only known in the writing of an exchange: capitals throughout,
 * with the nominal value of the share behind it. "ALLOGENE THERAP. DL-,001" is "Allogene Therap.". A name with small letters
 * was written by somebody for a reader and stays as it is.
 */
public final class PlainName {
    /** What is printed on the share and says nothing about the company: "DL-,001", "EO 1", "-,0001", "O.N.", "SP.ADR/4". */
    private static final Pattern PAPER = Pattern.compile("(?:(?<=[\\s./])|(?<=CL\\.[A-C]))(?:(?:DL|EO|LS|SF|SK|DK|NK|YN|HD|CD|AD|IS|RC|YC|RP|SD|BP|LN)[\\s,.-]*\\d[\\d.,-]*"
            + "|-\\s?[,.]\\d+|O\\.\\s?N\\.?|NEW|VINK\\.?|NAM\\.)$|(?<=\\s)(?:ON|DL|EO)$|/\\d+$|/$");
    private static final Pattern RECEIPT = Pattern.compile("(?:\\bSP(?:ONS?)?\\.?\\s?)?\\bAD[RS]\\b.*$");
    /** A word shortened with a full stop often stands against the next one: "TECH.GROUP". */
    private static final Pattern CLOSE = Pattern.compile("(?<=\\p{L}{2}\\.)(?=\\p{L}{2})|(?<=\\p{L}\\.)(?=\\p{L}{3})");
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{Nd}]+(?:['’]\\p{L}+)?");
    private static final Map<String, String> KNOWN = Map.ofEntries(Map.entry("INC", "Inc"), Map.entry("CO", "Co"), Map.entry("LTD", "Ltd"), Map.entry("PLC", "plc"),
            Map.entry("CORP", "Corp"), Map.entry("HLDGS", "Holdings"), Map.entry("HLDG", "Holding"), Map.entry("GRP", "Group"), Map.entry("MFG", "Mfg"),
            Map.entry("SVCS", "Services"), Map.entry("INTL", "International"), Map.entry("FINL", "Financial"), Map.entry("NATL", "National"), Map.entry("GMBH", "GmbH"),
            Map.entry("KGAA", "KGaA"), Map.entry("BANCORP", "Bancorp"), Map.entry("ST", "St"), Map.entry("DR", "Dr"), Map.entry("MR", "Mr"),
            Map.entry("AND", "and"), Map.entry("OF", "of"), Map.entry("FOR", "for"), Map.entry("DE", "de"), Map.entry("UND", "und"), Map.entry("CL", "Cl"), Map.entry("MY", "My"),
            Map.entry("GO", "Go"), Map.entry("LA", "La"), Map.entry("LE", "Le"), Map.entry("EL", "El"));
    /** Longer than two letters and still no words. */
    private static final Set<String> SIGNS = Set.of("REIT", "SPAC");
    /** Of three letters most are initials, "MSA" and "CEZ"; these are words. */
    private static final Set<String> SHORT = Set.of("THE", "ACQ", "ACT", "AIR", "ALL", "ANT", "ARC", "ART", "BAN", "BAY", "BEE", "BEL", "BIG", "BIO", "BUR", "BUS", "CAN", "CAP", "CAR", "CAT",
            "DAY", "DEL", "DER", "DIE", "ECO", "FIN", "FIT", "FOX", "FUN", "GAS", "GEN", "GEO", "HOT", "HUB", "HUT", "ICE", "ION", "JET", "JOY", "KEY", "KID", "LAB", "LAS", "LEE", "LOS", "LOW",
            "MAN", "MAX", "MED", "MEN", "MER", "MID", "MIX", "NAT", "NET", "OAK", "OIL", "OLD", "ONE", "ORE", "OUT", "PAN", "PAR", "PET", "POP", "PRO", "RAW", "RAY", "RED", "RES", "RIO", "SAN", "SEA",
            "SIX", "SKY", "SOC", "SON", "SUN", "SYS", "TAX", "TEA", "TEC", "TEN", "TOP", "TOY", "TRI", "TWO", "VAL", "VAN", "VEE", "VIA", "VON", "WAR", "WAY", "WEB", "WIN", "ZOO");
    /** "1ST" is a number, "4D" a sign. */
    private static final Pattern COUNTED = Pattern.compile("\\d+(?:ST|ND|RD|TH)");
    private static final Pattern ROMAN = Pattern.compile("[IVX]+");
    /** Behind a full stop they belong to an address in the web. */
    private static final Set<String> ENDINGS = Set.of("COM", "NET", "ORG", "INFO");

    private PlainName() {
    }

    public static String of(String written) {
        String name = written == null ? "" : written.strip().replaceAll("\\s+", " ");
        if (name.isEmpty() || name.chars().anyMatch(Character::isLowerCase) || name.chars().filter(Character::isLetter).count() < 3) return name;
        String text = RECEIPT.matcher(name).replaceFirst("ADR");
        while (true) {
            Matcher paper = PAPER.matcher(text);
            String shorter = paper.find() ? text.substring(0, paper.start()).strip() : text;
            if (shorter.isEmpty() || shorter.equals(text)) break;
            text = shorter;
        }
        text = apart(text);
        StringBuilder plain = new StringBuilder();
        Matcher word = WORD.matcher(text);
        int from = 0;
        while (word.find()) {
            boolean shortened = word.end() < text.length() && text.charAt(word.end()) == '.';
            String one = word(word.group(), shortened);
            plain.append(text, from, word.start()).append(from == 0 && word.start() == 0 ? capital(one) : one);
            from = word.end();
            // What was shortened is written out and needs no full stop any more.
            if (shortened && one.length() > word.group().length()) from++;
        }
        return plain.append(text.substring(from)).toString();
    }

    private static String apart(String text) {
        StringBuilder apart = new StringBuilder();
        Matcher close = CLOSE.matcher(text);
        int from = 0;
        while (close.find()) {
            Matcher next = WORD.matcher(text);
            if (next.find(close.start()) && ENDINGS.contains(next.group())) continue;
            apart.append(text, from, close.start()).append(' ');
            from = close.start();
        }
        return apart.append(text.substring(from)).toString();
    }

    /** @param shortened whether a full stop follows it, so that it is the beginning of a longer one */
    private static String word(String word, boolean shortened) {
        String known = KNOWN.get(word);
        if (known != null) return known;
        if (COUNTED.matcher(word).matches()) return word.toLowerCase(Locale.ROOT);
        boolean initials = word.length() <= 2 || SIGNS.contains(word) || ROMAN.matcher(word).matches()
                || !shortened && word.length() == 3 && !SHORT.contains(word) && !ENDINGS.contains(word)
                || !shortened && word.length() == 4 && word.chars().noneMatch(letter -> "AEIOUYÄÖÜ".indexOf(letter) >= 0);
        return initials ? word : capital(word.toLowerCase(Locale.ROOT));
    }

    private static String capital(String word) {
        return word.isEmpty() ? word : word.substring(0, 1).toUpperCase(Locale.ROOT) + word.substring(1);
    }
}
