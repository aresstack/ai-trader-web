package com.aresstack.aitrader.application.search;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * German words as people type them who do not know the right one: compared without case, umlauts written out, endings
 * cut off, and with room for a slip of the keyboard. So "Basispreise", "basispreis" and "Basipreis" find the same
 * entry. For the names of securities, where a legal form matters more than an ending, see {@link SearchText}.
 */
public final class Words {
    /** Words of a typed question that say nothing about what is meant. */
    private static final Set<String> FILLING = Set.of("wie", "was", "wo", "wann", "warum", "wieso", "wer", "wen", "wem", "ich", "man",
            "mir", "mich", "mein", "meine", "meinen", "meinem", "meiner", "meines", "du", "dir", "der", "die", "das", "den", "dem", "des",
            "ein", "eine", "einen", "einem", "einer", "eines", "welche", "welchen", "welcher", "welches", "ist", "sind", "war", "wird",
            "werden", "kann", "koennen", "muss", "soll", "will", "mache", "machen", "macht", "mach", "tun", "geht", "gehe", "gehen", "es",
            "hier", "da", "und", "oder", "zu", "zum", "zur", "in", "im", "am", "an", "auf", "aus", "bei", "mit", "von", "vom", "fuer",
            "ueber", "unter", "nach", "um", "denn", "eigentlich", "bitte", "programm", "bedeutet", "heisst", "sich", "etwas", "wenn", "dass",
            "habe", "hat", "gibt", "finde", "finden", "sehe", "sehen", "erkenne", "erkennen", "bekomme", "bekommen", "kriege", "kriegen", "komme", "kommen", "bringe",
            "bringen", "nehme", "nehmen", "viel", "gut", "gute", "guten", "guter", "gutes", "richtig", "richtige", "richtigen", "andere", "anderen",
            "haben", "gerade", "jetzt");

    /** Parts of a verb that stand at the end: "Wie gebe ich eine Order auf?". */
    private static final Set<String> PARTS = Set.of("ab", "an", "auf", "aus", "durch", "ein", "fest", "heraus", "hinzu", "hoch", "mit", "nach", "um", "vor",
            "weg", "zu", "zurueck", "zusammen");
    private static final Set<String> ASKING = Set.of("ich", "man", "du", "wir");
    private static final Set<String> QUESTION = Set.of("wie", "wo", "wann", "warum", "wieso", "was");

    /** Words for the same thing: somebody who closes a window says "zumachen", and the program says "schließen". */
    private static final List<Set<String>> SYNONYMS = List.of(
            Set.of("oeffnen", "aufmachen", "aufrufen", "ansehen", "anschauen", "angucken", "anzeigen"), Set.of("schliessen", "zumachen"),
            Set.of("loeschen", "entfernen", "streichen", "stornieren", "abbrechen", "wegmachen"),
            Set.of("setzen", "einstellen", "einrichten", "festlegen", "anlegen", "eingeben", "eintragen"),
            Set.of("ausschalten", "abschalten", "abstellen", "ausstellen", "ausmachen"),
            Set.of("einschalten", "anschalten", "einblenden", "hinzufuegen", "anmachen"),
            Set.of("umstellen", "umschalten", "wechseln", "aendern"),
            Set.of("vergroessern", "groesser"), Set.of("bildschirm", "monitor"), Set.of("firma", "unternehmen"),
            Set.of("kosten", "gebuehren"), Set.of("billig", "guenstig"), Set.of("bescheid", "alarm"),
            Set.of("gewinn", "gewonnen"), Set.of("stopp", "stop"), Set.of("verlust", "verlieren", "verloren"));
    private static final Map<String, Integer> MEANING = new HashMap<>();

    static {
        for (int i = 0; i < SYNONYMS.size(); i++) for (String word : SYNONYMS.get(i)) MEANING.put(stem(word), i);
    }

    /** The {@link #likeness} of two words that mean the same. */
    public static final double SYNONYM = 0.8;
    /** The {@link #likeness} of two words that only differ by a slip of the keyboard. */
    public static final double SLIP = 0.5;
    /** The {@link #likeness} from which on two words are the same but for their endings. */
    public static final double SAME = 0.95;

    private Words() {
    }

    /** Lower case, umlauts written out, everything that is no letter or digit as a space. */
    public static String plain(String text) {
        if (text == null) return "";
        String lower = text.toLowerCase(Locale.GERMAN).replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
                .replace("é", "e").replace("è", "e").replace("á", "a");
        return lower.replaceAll("[^a-z0-9]+", " ").strip();
    }

    public static List<String> all(String text) {
        String plain = plain(text);
        return plain.isEmpty() ? List.of() : List.of(plain.split(" "));
    }

    /**
     * The words that carry the meaning; all of them when nothing but filling words were typed. A verb in two parts is one
     * word: "Wie gebe ich eine Order auf?" is about "aufgebe" and "order".
     */
    public static List<String> telling(String text) {
        List<String> telling = new ArrayList<>();
        for (String clause : text == null ? new String[0] : text.split("[,;:.!?()]")) {
            for (String word : joined(all(clause))) if (!FILLING.contains(word)) telling.add(word);
        }
        return telling.isEmpty() ? all(text) : telling;
    }

    /** Puts the part of a verb at the end of a question, or both of "ein oder aus", back in front of the verb. */
    private static List<String> joined(List<String> clause) {
        int verb = verb(clause), end = clause.size();
        if (verb < 0) return clause;
        List<String> verbs = new ArrayList<>();
        while (end - 1 > verb && PARTS.contains(clause.get(end - 1))) {
            verbs.add(clause.get(end - 1) + clause.get(verb));
            end--;
            if (end - 2 <= verb || !clause.get(end - 1).equals("oder") && !clause.get(end - 1).equals("und") || !PARTS.contains(clause.get(end - 2))) break;
            end--;
        }
        if (verbs.isEmpty()) return clause;
        List<String> joined = new ArrayList<>(clause.subList(0, end));
        joined.remove(verb);
        joined.addAll(verb, verbs);
        return joined;
    }

    /** Where the verb of a question stands: before "ich" or "man", otherwise behind the question word; -1 in "Ton aus". */
    private static int verb(List<String> clause) {
        for (int i = 1; i < clause.size(); i++) if (ASKING.contains(clause.get(i))) return i - 1;
        return !clause.isEmpty() && QUESTION.contains(clause.getFirst()) ? 1 : -1;
    }

    /** A word without its usual German endings; short words stay as they are. */
    public static String stem(String word) {
        String stem = word;
        for (int round = 0; round < 2; round++) {
            for (String ending : List.of("ern", "em", "en", "er", "es", "e", "n", "s")) {
                if (stem.length() - ending.length() >= 4 && stem.endsWith(ending)) {
                    stem = stem.substring(0, stem.length() - ending.length());
                    break;
                }
            }
        }
        return stem;
    }

    /**
     * How well a typed word fits a word of an entry: 1 for the same word, less for a beginning, a part of a compound
     * or a slip of the keyboard, 0 for no relation.
     */
    public static double likeness(String typed, String word) {
        if (typed.equals(word)) return 1;
        String a = stem(typed), b = stem(word);
        if (a.equals(b)) return SAME;
        if (MEANING.containsKey(a) && MEANING.get(a).equals(MEANING.get(b))) return SYNONYM;
        // "Stopp" and "Stop", "Optionsschein" and "Schein": beginnings count more than parts further in.
        if (typed.length() >= 2 && word.startsWith(typed)) return 0.6 + 0.3 * typed.length() / word.length();
        if (a.length() >= 4 && b.startsWith(a)) return 0.6 + 0.25 * a.length() / b.length();
        if (b.length() >= 4 && a.startsWith(b)) return 0.55 + 0.2 * b.length() / a.length();
        if (a.length() >= 4 && b.contains(a)) return 0.45 + 0.2 * a.length() / b.length();
        // A "Kursziel" is a "Ziel", but a "Verkauf" is no "Kauf".
        if (b.length() >= 5 && a.contains(b) || b.length() == 4 && a.length() >= 8 && a.endsWith(b)) return 0.4 + 0.2 * b.length() / a.length();
        int room = a.length() >= 9 ? 2 : a.length() >= 5 ? 1 : 0;
        if (room > 0 && Math.abs(a.length() - b.length()) <= room && distance(a, b, room) <= room) return SLIP;
        return 0;
    }

    /** Edit distance with swapped neighbours as one slip; gives up beyond the limit. */
    static int distance(String a, String b, int limit) {
        int[] older = new int[b.length() + 1], before = new int[b.length() + 1], now = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) before[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            now[0] = i;
            int best = now[0];
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                int value = Math.min(Math.min(now[j - 1] + 1, before[j] + 1), before[j - 1] + cost);
                if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
                    value = Math.min(value, older[j - 2] + 1);
                }
                now[j] = value;
                best = Math.min(best, value);
            }
            if (best > limit) return limit + 1;
            int[] spare = older;
            older = before;
            before = now;
            now = spare;
        }
        return before[b.length()];
    }
}
