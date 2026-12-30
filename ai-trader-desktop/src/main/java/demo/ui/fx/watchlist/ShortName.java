package demo.ui.fx.watchlist;

import java.util.List;
import java.util.function.ToDoubleFunction;
import java.util.regex.Pattern;

/**
 * The name of a security for a place that is too narrow for all of it. What tells nothing about the company goes first, the
 * legal form and the nominal value of its shares; then whole words from the end. So a name is never cut in the middle of a
 * word and never ends in dots.
 */
final class ShortName {
    /** "O.N.", "DL-,001", "EO 1", "NA", "INH." as they stand behind the names of a German broker. */
    private static final Pattern NOMINAL = Pattern.compile("(?i)\\s+((DL|EO|LS|YN|SF|DK|NK|SK|HD|RC|CD|AD)\\s?-?[,.]?\\d[\\d.,]*|o\\.?\\s?N\\.?|Na(mens-Aktien)?|Inh(aber-Aktien)?\\.?|Aktien?|Registered Shares?|Shares?)(?=\\s|$)");
    private static final Pattern FORM = Pattern.compile("(?i)[\\s,]+((& Co\\.?\\s*)?KGaA|SE & Co\\.?( KGaA)?|AG|SE|Inc\\.?|Incorporated|Corp\\.?|Corporation|Ltd\\.?|Limited|plc|N\\.?V\\.?|S\\.?A\\.?|S\\.?p\\.?A\\.?|A/S|ASA|AB|Oyj|Co\\.?|Company|Holdings?|Group|Cl\\.? [A-C]|Class [A-C]|ADR|Reg\\.?|& Co\\.?)\\s*$");

    private ShortName() {
    }

    /**
     * @param room  how wide the name may be
     * @param width measures a text in the font it is shown in
     */
    static String of(String name, double room, ToDoubleFunction<String> width) {
        String whole = name.strip().replaceAll("\\s+", " ");
        if (width.applyAsDouble(whole) <= room) return whole;
        String text = NOMINAL.matcher(whole).replaceAll("").strip();
        if (text.isEmpty()) text = whole;
        while (width.applyAsDouble(text) > room) {
            String shorter = FORM.matcher(text).replaceFirst("").strip();
            if (shorter.isEmpty() || shorter.equals(text)) break;
            text = shorter;
        }
        if (width.applyAsDouble(text) <= room) return text;
        List<String> words = List.of(text.split(" "));
        for (int count = words.size() - 1; count > 0; count--) {
            String shorter = trimmed(String.join(" ", words.subList(0, count)));
            if (width.applyAsDouble(shorter) <= room) return shorter;
        }
        return trimmed(words.getFirst());
    }

    /** Without what only joined it to the next word. */
    private static String trimmed(String text) {
        return text.replaceFirst("(?i)[\\s,;:&+/-]+(und|and|of|the|der|des|die)?$", "").replaceFirst("(?i)\\s+(und|and|of|the|der|des|die)$", "");
    }
}
