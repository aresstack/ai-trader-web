package demo.ui.fx.setup.report;

import com.aresstack.aitrader.application.chart.ShortName;
import com.aresstack.aitrader.application.events.CompanyNames;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentCode;
import com.aresstack.aitrader.domain.Isin;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Calls securities "Wertpapier 1", "Wertpapier 2" and so on, the same one by the same number wherever and however it
 * is written: by its name, ISIN, WKN, symbol or the number the broker gives it. Thread-safe.
 */
final class StandIns {
    static final String WORD = "Wertpapier ";
    private static final Pattern ISIN = Pattern.compile("(?<![\\p{L}\\p{N}])[A-Z]{2}[A-Z0-9]{9}[0-9](?![\\p{L}\\p{N}])");
    /** A WKN has no I and no O. One of figures alone looks like any other number and is only taken where it is called one. */
    private static final Pattern WKN = Pattern.compile("(?<![\\p{L}\\p{N}_#@/\\\\-])(?=[A-Z0-9]{0,5}[0-9])(?=[A-Z0-9]{0,5}[A-Z])[A-HJ-NP-Z0-9]{6}(?![\\p{L}\\p{N}_])");
    private static final Pattern CALLED = Pattern.compile("(?i)(?<=\\bWKN[ :=]{1,3})[A-Z0-9]{6}(?![\\p{L}\\p{N}])");
    /** Six capital letters and figures that are the name of something else. */
    private static final List<String> OTHERS = List.of("SHA256", "SHA384", "SHA512", "BASE64", "UTF16L", "UTF16B", "WGS84X");
    /** The names of funds and of what a bank issues begin with the word of the bank or of the kind. */
    private static final Pattern NO_COMPANY = Pattern.compile("(?i)\\d|\\b(?:etf|ucits|fonds?|funds?|index|call|put|turbo|discount|bonus|zertifikat|certificate)\\b");
    /** A shorter name also stands for a hundred other things. */
    private static final int SHORTEST = 3;

    /** How a name is recognised: "Block" is a company, a "block" is none, and only "NOW" in capital letters is a symbol. */
    private enum Spelling { EXACT, CAPITAL, ANY }

    private record Name(String text, Spelling spelling, Object security) {
        boolean at(String other, int start) {
            if (spelling == Spelling.CAPITAL && !Character.isUpperCase(other.charAt(start))) return false;
            return other.regionMatches(spelling != Spelling.EXACT, start, text, 0, text.length());
        }
    }

    /** Every name under its first word, the longest first. */
    private final Map<String, List<Name>> names = new HashMap<>();
    private final Map<Object, Integer> numbers = new LinkedHashMap<>();

    StandIns(Collection<Instrument> known) {
        for (Instrument instrument : known) {
            Object security = key(InstrumentCode.isin(instrument), InstrumentCode.wkn(instrument), instrument.id());
            String name = instrument.name() == null ? "" : instrument.name().strip();
            called(name, security);
            // Headlines and dates speak of "Demo Industrie", not of the "Demo Industrie AG" or, as the broker does, of "DEMO INDUSTRIE AG NA O.N.".
            called(CompanyNames.shortName(name), security);
            called(ShortName.whole(name), security);
            name(instrument.id(), Spelling.EXACT, security);
            name(instrument.isin(), Spelling.EXACT, security);
            name(InstrumentCode.wkn(instrument), Spelling.EXACT, security);
            name(instrument.symbol(), Spelling.EXACT, security);
        }
        // Reports and headlines go further and say "Siemens" for "Siemens Energy". After all others: whoever is called just that comes first.
        for (Instrument instrument : known) {
            if (!company(instrument)) continue;
            called(CompanyNames.firstWord(CompanyNames.shortName(instrument.name())), key(InstrumentCode.isin(instrument), InstrumentCode.wkn(instrument), instrument.id()));
        }
        names.values().forEach(list -> list.sort(Comparator.comparingInt((Name name) -> name.text().length()).reversed()));
    }

    private static boolean company(Instrument instrument) {
        String type = instrument.type().strip();
        return type.isEmpty() ? instrument.name() != null && !NO_COMPANY.matcher(instrument.name()).find() : type.equalsIgnoreCase("Aktie");
    }

    private void called(String name, Object security) {
        name(name, name.indexOf(' ') > 0 ? Spelling.ANY : name.length() < 5 ? Spelling.EXACT : Spelling.CAPITAL, security);
    }

    private void name(String text, Spelling spelling, Object security) {
        String name = text == null ? "" : text.strip();
        if (name.length() < SHORTEST) return;
        int end = wordEnd(name, 0);
        // A number of the broker's with few figures would be found in every price.
        if (end == 0 || end == name.length() && name.chars().allMatch(Character::isDigit) && name.length() < 6) return;
        names.computeIfAbsent(name.substring(0, end).toUpperCase(Locale.ROOT), start -> new ArrayList<>()).add(new Name(name, spelling, security));
    }

    /** What a security is told apart by: its WKN, which is in a German ISIN as well, else its ISIN, else the broker's number. */
    private static Object key(String isin, String wkn, String id) {
        String german = Isin.wkn(isin);
        if (!german.isEmpty()) return german;
        if (wkn != null && !wkn.isBlank()) return wkn.strip().toUpperCase(Locale.ROOT);
        return isin == null || isin.isBlank() ? id : isin;
    }

    String instead(String text) {
        String said = known(text);
        said = replace(ISIN, said, true);
        said = replace(CALLED, said, false);
        return replace(WKN, said, false);
    }

    /** The same without what only looks like the code of a security. */
    String known(String text) {
        if (names.isEmpty()) return text;
        StringBuilder said = null;
        int copied = 0;
        for (int at = 0; at < text.length(); at++) {
            if (!Character.isLetterOrDigit(text.charAt(at)) || at > 0 && Character.isLetterOrDigit(text.charAt(at - 1))) continue;
            Name found = at(text, at);
            if (found == null) continue;
            if (said == null) said = new StringBuilder(text.length());
            said.append(text, copied, at).append(WORD).append(number(found.security()));
            copied = at + found.text().length();
            at = copied - 1;
        }
        return said == null ? text : said.append(text, copied, text.length()).toString();
    }

    private Name at(String text, int start) {
        List<Name> candidates = names.get(text.substring(start, wordEnd(text, start)).toUpperCase(Locale.ROOT));
        if (candidates == null) return null;
        for (Name name : candidates) {
            int end = start + name.text().length();
            if (!name.at(text, start)) continue;
            if (end < text.length() && Character.isLetterOrDigit(text.charAt(end)) && Character.isLetterOrDigit(text.charAt(end - 1))) continue;
            return name;
        }
        return null;
    }

    private static int wordEnd(String text, int start) {
        int end = start;
        while (end < text.length() && Character.isLetterOrDigit(text.charAt(end))) end++;
        return end;
    }

    private String replace(Pattern pattern, String text, boolean isin) {
        Matcher matcher = pattern.matcher(text);
        if (!matcher.find()) return text;
        return matcher.replaceAll(found -> {
            String code = found.group().toUpperCase(Locale.ROOT);
            if (isin ? !Isin.valid(code) : OTHERS.contains(code)) return Matcher.quoteReplacement(found.group());
            return WORD + number(isin ? key(code, "", code) : code);
        });
    }

    private synchronized int number(Object security) {
        return numbers.computeIfAbsent(security, first -> numbers.size() + 1);
    }
}
