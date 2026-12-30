package com.aresstack.aitrader.application.daily;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a voice is given for a written sentence: signs and abbreviations become the words a reader would say, a
 * date gets its ordinal number. The screen keeps the short written form, which is faster to read.
 */
public final class SpokenGerman {
    private static final String[] ORDINALS = {"", "ersten", "zweiten", "dritten", "vierten", "fünften", "sechsten", "siebten",
            "achten", "neunten", "zehnten", "elften", "zwölften", "dreizehnten", "vierzehnten", "fünfzehnten", "sechzehnten",
            "siebzehnten", "achtzehnten", "neunzehnten", "zwanzigsten", "einundzwanzigsten", "zweiundzwanzigsten",
            "dreiundzwanzigsten", "vierundzwanzigsten", "fünfundzwanzigsten", "sechsundzwanzigsten", "siebenundzwanzigsten",
            "achtundzwanzigsten", "neunundzwanzigsten", "dreißigsten", "einunddreißigsten"};
    private static final Pattern DATE = Pattern.compile("(\\b[Dd]er |^)?\\b([1-9]|[12]\\d|3[01])\\.\\s*(?=(?:Januar|Februar|März|April|Mai|Juni|Juli|August"
            + "|September|Oktober|November|Dezember|Quartal|Halbjahr)\\b)");
    private static final Pattern CLOCK = Pattern.compile("\\b(\\d{1,2})[:.](\\d{2})\\s*Uhr\\b");
    private static final Pattern MINUS = Pattern.compile("(?<![\\p{L}\\d])[−–-](?=\\d)");
    private static final Pattern PLUS = Pattern.compile("(?<![\\p{L}\\d])\\+(?=\\d)");
    /** Written forms with what is said instead; longer ones first. */
    private static final List<String[]> WORDS = List.of(
            new String[] {"S&P", "S und P"}, new String[] {"z\\. ?B\\.", "zum Beispiel"}, new String[] {"d\\. ?h\\.", "das heißt"},
            new String[] {"u\\. ?a\\.", "unter anderem"}, new String[] {"i\\. ?d\\. ?R\\.", "in der Regel"}, new String[] {"bzw\\.", "beziehungsweise"},
            new String[] {"ca\\.", "etwa"}, new String[] {"ggf\\.", "gegebenenfalls"}, new String[] {"inkl\\.", "inklusive"},
            new String[] {"Mio\\.", "Millionen"}, new String[] {"Mrd\\.", "Milliarden"}, new String[] {"Bio\\.", "Billionen"},
            new String[] {"Tsd\\.", "Tausend"}, new String[] {"vs\\.", "gegen"}, new String[] {"Nr\\.", "Nummer"});

    private SpokenGerman() {
    }

    /** @param sentence one written sentence */
    public static String of(String sentence) {
        String text = DailyText.plain(sentence);
        Matcher dates = DATE.matcher(text);
        text = dates.replaceAll(found -> {
            String ordinal = ORDINALS[Integer.parseInt(found.group(2))];
            // "Der 14. Januar" stands alone, "am 14. Januar" follows a word that bends it.
            boolean first = found.group(1) != null && found.group(1).toLowerCase().startsWith("der");
            return Matcher.quoteReplacement((found.group(1) == null ? "" : found.group(1)) + (first ? ordinal.substring(0, ordinal.length() - 1) : ordinal) + " ");
        });
        text = CLOCK.matcher(text).replaceAll(found -> found.group(2).equals("00") ? found.group(1) + " Uhr"
                : found.group(1) + " Uhr " + Integer.parseInt(found.group(2)));
        text = MINUS.matcher(text).replaceAll("minus ");
        text = PLUS.matcher(text).replaceAll("plus ");
        for (String[] word : WORDS) text = text.replaceAll("(?<![\\p{L}])" + word[0], word[1]);
        text = text.replace("%", " Prozent").replace("€", " Euro").replace("$", " Dollar").replace("&", " und ")
                .replaceAll("[„“”«»\"]", "").replaceAll("\\s*\\(", ", ").replaceAll("\\)(?=[.,;:!?])", "").replace(")", ",")
                .replaceAll("\\s+[–—-]\\s+", ", ").replace("/", " ").replace("…", ".");
        return text.replaceAll("\\s+", " ").replaceAll(" (?=[.,;:!?])", "").replaceAll(",{2,}", ",").strip();
    }
}
