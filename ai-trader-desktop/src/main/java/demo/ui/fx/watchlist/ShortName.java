package demo.ui.fx.watchlist;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.ToDoubleFunction;
import java.util.regex.Pattern;

/**
 * The name of a security for a place that is too narrow for all of it. What tells nothing about the company goes first: the
 * nominal value of its shares and the legal form. Then long words are abbreviated as one knows them, and at last the name is
 * abbreviated from its end. "Siemens Energy" never becomes "Siemens", which is another company, and no name ends in dots.
 */
public final class ShortName {
    /** "O.N.", "DL-,001", "EO 1", "NA", "INH." as they stand behind the names of a German broker. */
    private static final Pattern NOMINAL = Pattern.compile("(?i)\\s+((DL|EO|LS|YN|SF|DK|NK|SK|HD|RC|CD|AD)\\s?-?[,.]?\\d[\\d.,]*|o\\.?\\s?N\\.?|Na(mens-Aktien)?|Inh(aber-Aktien)?\\.?|Aktien?|Registered Shares?|Shares?)(?=\\s|$)");
    private static final Pattern FORM = Pattern.compile("(?i)[\\s,]+((& Co\\.?\\s*)?KGaA|SE & Co\\.?( KGaA)?|AG|SE|Inc\\.?|Incorporated|Corp\\.?|Corporation|Ltd\\.?|Limited|plc|N\\.?V\\.?|S\\.?A\\.?|S\\.?p\\.?A\\.?|A/S|ASA|AB|Oyj|Co\\.?|Company|Holdings?|Group|Cl\\.? [A-C]|Class [A-C]|ADR|Reg\\.?|& Co\\.?)\\s*$");
    /** Words that are long, stand in many names and are known short. */
    private static final Map<String, String> KNOWN = Map.ofEntries(Map.entry("deutsche", "Dt."), Map.entry("deutscher", "Dt."),
            Map.entry("international", "Int."), Map.entry("technologies", "Tech."), Map.entry("technology", "Tech."),
            Map.entry("industries", "Ind."), Map.entry("semiconductor", "Semi."), Map.entry("semiconductors", "Semi."),
            Map.entry("manufacturing", "Mfg."), Map.entry("communications", "Comm."), Map.entry("pharmaceuticals", "Pharma"),
            Map.entry("pharmaceutical", "Pharma"), Map.entry("rückversicherungs-gesellschaft", "Rück"), Map.entry("financial", "Fin."),
            Map.entry("entertainment", "Ent."), Map.entry("laboratories", "Labs"), Map.entry("resources", "Res."),
            Map.entry("systems", "Sys."), Map.entry("electronics", "Elec."), Map.entry("services", "Serv."));
    /** An abbreviated word keeps so many letters, else it tells nothing. */
    private static final int LETTERS = 3;

    private ShortName() {
    }

    /**
     * @param room  how wide the name may be
     * @param width measures a text in the font it is shown in
     */
    public static String of(String name, double room, ToDoubleFunction<String> width) {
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
        List<String> words = new ArrayList<>(List.of(text.split(" ")));
        // The longest names give up most: the last word first, the first one says who it is.
        for (int i = words.size() - 1; i >= 0; i--) {
            String known = KNOWN.get(words.get(i).toLowerCase(java.util.Locale.ROOT));
            if (known == null) continue;
            words.set(i, known);
            if (width.applyAsDouble(String.join(" ", words)) <= room) return String.join(" ", words);
        }
        while (!words.isEmpty()) {
            String last = words.removeLast();
            String before = trimmed(String.join(" ", words));
            for (int letters = last.length() - 2; letters >= LETTERS; letters--) {
                if (!Character.isLetterOrDigit(last.charAt(letters - 1))) continue;
                String shorter = (String.join(" ", words) + " " + last.substring(0, letters) + ".").strip();
                if (width.applyAsDouble(shorter) <= room) return shorter;
            }
            if (!before.isEmpty() && width.applyAsDouble(before) <= room) return before;
            if (words.isEmpty()) return last;
        }
        return text;
    }

    /** Without what only joined it to the next word. */
    private static String trimmed(String text) {
        return text.replaceFirst("(?i)[\\s,;:&+/-]+(und|and|of|the|der|des|die)?$", "").replaceFirst("(?i)\\s+(und|and|of|the|der|des|die)$", "");
    }
}
