package demo.ui.fx.research.events;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.ToDoubleFunction;

/**
 * Lines for a name in a narrow column. JavaFX cuts a word that is too wide wherever the column ends, and it does not
 * even use the hyphens a word has: "US-Verbrauchersti|mmung". Here a word stays whole as long as it fits into a line
 * of its own; a wider one is broken at its hyphen, at a joint of its parts or else between two syllables, with a
 * hyphen. Without JavaFX, so it can be tested with numbers.
 */
final class WordBreak {
    private static final int SHORTEST = 3;
    private static final String VOWELS = "aeiouyäöü";
    /** Letters that sound as one and stay together. */
    private static final List<String> TOGETHER = List.of("sch", "ch", "ck", "ph", "th", "sh", "qu");
    /** First parts of the long words a calendar of dates has; behind them the word may be broken. */
    private static final List<String> PARTS = List.of("verbraucher", "einzelhandels", "großhandels", "handels", "arbeitsmarkt", "arbeitslosen",
            "arbeits", "dienst", "erzeuger", "industrie", "konjunktur", "zins", "einkaufs", "manager", "wirtschafts", "auftrags", "geschäfts", "haupt",
            "schnell", "notenbank", "verfalls", "quartals", "halb", "semi", "micro", "inter", "tele", "bio");

    private WordBreak() {
    }

    /**
     * @param width   of a line
     * @param measure how wide a text is drawn
     * @return the text with a line break wherever a line ends; unchanged when it fits into one line
     */
    static String fit(String text, double width, ToDoubleFunction<String> measure) {
        if (text.isEmpty() || width <= 0 || measure.applyAsDouble(text) <= width) return text;
        List<String> lines = new ArrayList<>();
        String line = "";
        for (String word : text.split(" ")) {
            String longer = line.isEmpty() ? word : line + " " + word;
            if (measure.applyAsDouble(longer) <= width) {
                line = longer;
                continue;
            }
            // What stands in the line already decides how much of a word that has to be broken goes into it.
            String rest = word;
            if (measure.applyAsDouble(word) <= width) {
                if (!line.isEmpty()) lines.add(line);
                line = word;
                continue;
            }
            String before = line.isEmpty() ? "" : line + " ";
            while (measure.applyAsDouble(before + rest) > width) {
                int at = joint(before, rest, width, measure);
                if (at <= 0) {
                    if (before.isEmpty()) break;
                    lines.add(before.strip());
                } else {
                    String part = rest.substring(0, at);
                    lines.add(before + (part.endsWith("-") ? part : part + "-"));
                    rest = rest.substring(at);
                }
                before = "";
            }
            line = before + rest;
        }
        if (!line.isEmpty()) lines.add(line);
        return String.join("\n", lines);
    }

    /** Where a word is broken so that its first part still fits behind what the line has; 0 when no place is good. */
    private static int joint(String before, String word, double width, ToDoubleFunction<String> measure) {
        for (List<Integer> places : List.of(hyphens(word), parts(word), syllables(word))) {
            int best = 0;
            for (int at : places) {
                String part = word.substring(0, at);
                if (measure.applyAsDouble(before + (part.endsWith("-") ? part : part + "-")) <= width) best = Math.max(best, at);
            }
            if (best > 0) return best;
        }
        return 0;
    }

    private static List<Integer> hyphens(String word) {
        List<Integer> places = new ArrayList<>();
        for (int at = word.indexOf('-'); at >= 0; at = word.indexOf('-', at + 1)) {
            // Two letters alone in a line are no help: "US-" stays with the word unless the rest fits that way.
            if (at + 1 < word.length() && at >= SHORTEST) places.add(at + 1);
        }
        return places;
    }

    private static List<Integer> parts(String word) {
        String low = word.toLowerCase(Locale.GERMAN);
        List<Integer> places = new ArrayList<>();
        for (String part : PARTS) {
            int at = low.indexOf(part);
            if (at >= 0 && at + part.length() <= word.length() - SHORTEST) places.add(at + part.length());
        }
        return places;
    }

    /** Before the last consonant between two vowels: "Phar-ma-ceu-ti-cals", "Se-mi-con-duc-tor". */
    private static List<Integer> syllables(String word) {
        String low = word.toLowerCase(Locale.GERMAN);
        List<Integer> places = new ArrayList<>();
        for (int at = SHORTEST; at <= word.length() - SHORTEST; at++) {
            if (!Character.isLetter(low.charAt(at)) || !Character.isLetter(low.charAt(at - 1)) || !Character.isLetter(low.charAt(at - 2))) continue;
            int next = at + sound(low, at);
            if (vowel(low, at) || next >= word.length() || !vowel(low, next)) continue;
            // Inside "ch" or "sch" there is no joint.
            if (inside(low, at) || !vowelBefore(low, at)) continue;
            places.add(at);
        }
        return places;
    }

    private static int sound(String low, int at) {
        for (String letters : TOGETHER) if (low.startsWith(letters, at)) return letters.length();
        return 1;
    }

    private static boolean inside(String low, int at) {
        for (String letters : TOGETHER) {
            for (int back = 1; back < letters.length(); back++) if (at >= back && low.startsWith(letters, at - back)) return true;
        }
        return false;
    }

    private static boolean vowel(String low, int at) {
        return VOWELS.indexOf(low.charAt(at)) >= 0;
    }

    private static boolean vowelBefore(String low, int at) {
        for (int index = at - 1; index >= 0 && Character.isLetter(low.charAt(index)); index--) if (vowel(low, index)) return true;
        return false;
    }
}
