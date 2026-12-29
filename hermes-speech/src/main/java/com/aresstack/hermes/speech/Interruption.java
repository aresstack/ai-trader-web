package com.aresstack.hermes.speech;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Decides from the words understood while Hermes itself is speaking whether the user is saying something that
 * should stop it. Sound alone decides nothing: a door, a cough or a keyboard are loud too, and over loudspeakers
 * the microphone hears Hermes's own voice all the time. So it takes words, and words that are not Hermes's own.
 *
 * <ul>
 *   <li>Words the voice is saying itself (heard back through the loudspeakers) do not count. Through loudspeaker,
 *       room and recognition they come back garbled ("Für Anlein heißt das, die Räder bleiben" for "Für Anleihen
 *       heißt das: Die Renditen bleiben"), so what was understood is laid letter by letter along what the voice
 *       said, and a word counts as the voice's own when half of its letters are found there in order.</li>
 *   <li>Sounds of listening along ("mhm", "ja", "okay", "genau") do not count: who says them wants the voice to
 *       go on.</li>
 *   <li>Sentences Whisper is known to invent for noise do not count.</li>
 *   <li>A word that asks to stop ("stopp", "warte", "moment") is enough by itself; otherwise it takes two
 *       words. While the voice sounds, they also have to stay: the recording is read again and again, a
 *       misheard word of the voice changes from one reading to the next, what a person says stands and grows
 *       ({@link Readings}).</li>
 * </ul>
 *
 * <p>Tried on a simulated room (the voice over loudspeakers with reverberation, a second voice or coughing and
 * typing on top, recognised by a small Whisper in windows of four seconds as here): see the tests.</p>
 */
final class Interruption {
    /** @param words the words that count as the user's, as understood */
    record Verdict(boolean interrupts, List<String> words) {
    }

    /** Listening along: the speaker should go on. */
    private static final Set<String> ALONG = Set.of("äh", "ähm", "öh", "öhm", "eh", "hm", "hmm", "mhm", "mh", "mmh",
            "mm", "aha", "ah", "ach", "oh", "ja", "jaja", "jo", "ok", "okay", "oke", "genau", "klar", "gut", "richtig",
            "stimmt", "so", "na", "tja", "soso", "achso", "verstehe", "interessant", "schön", "super", "und", "also");
    /** Asking for the word: one of these is enough. */
    private static final Set<String> STOP = Set.of("stopp", "stop", "halt", "warte", "wart", "moment", "sekunde",
            "entschuldigung", "nein", "nee", "falsch", "quatsch", "ruhe", "pause", "hallo", "frage", "stoppe", "stoppen",
            "aufhören", "schluss", "reicht", "still", "psst");
    /** The shortest of them, which the recognition gets a letter wrong of when the voice sounds over them. */
    private static final List<String> SHORT_STOP = List.of("stopp", "stop", "halt");

    /** A word that may be a misheard "stopp" or "halt": "top", "stob", "hald". */
    static boolean nearStop(String word) {
        if (word.length() < 3 || STOP.contains(word)) return false;
        for (String stop : SHORT_STOP) if (distance(word, stop) <= 1) return true;
        return false;
    }
    /** What Whisper writes for sound without speech; German models were trained on a lot of subtitles. */
    private static final Pattern INVENTED = Pattern.compile("(?i)untertitel(ung)?\\b.*|copyright\\b.*|vielen dank fürs zu(schauen|hören)|danke fürs zu(schauen|hören)"
            + "|bis zum nächsten mal|das war's für heute|tschüss?[.!]?$|\\[[^\\]]*(\\]|$)|\\([^)]*(\\)|$)|\\*[^*]*(\\*|$)");
    private static final Pattern NOT_A_WORD = Pattern.compile("[^\\p{L}\\p{Nd}]+");

    private Interruption() {
    }

    /** Small words that every sentence has: they say nothing about who is speaking. */
    private static final Set<String> SMALL = Set.of("der", "die", "das", "den", "dem", "des", "ein", "eine", "einen",
            "einem", "einer", "in", "im", "an", "am", "zu", "zum", "zur", "oder", "ist", "sind", "war", "wir", "ihr",
            "sie", "er", "es", "ich", "du", "nur", "wo", "wenn", "wie", "was", "für", "mit", "auf", "aus", "bei", "von",
            "vom", "nicht", "auch", "noch", "da", "hin", "mal", "denn", "doch", "aber", "dass", "sich", "man");

    /**
     * One reading, judged by itself: for what was understood when the voice's sound cannot be in it, or once.
     *
     * @param heard what was understood from the microphone in the last seconds
     * @param own   what Hermes was saying during those seconds; empty when its voice cannot reach the microphone
     */
    static Verdict of(String heard, String own) {
        List<String> counted = new ArrayList<>();
        boolean stop = false;
        for (String word : foreign(heard, own)) {
            if (STOP.contains(word)) {
                stop = true;
                counted.add(word);
            } else if (!ALONG.contains(word) && word.length() > 1) {
                counted.add(word);
            }
        }
        // A single word that is one letter away from "stopp": said alone and for Hermes, that is what it was.
        boolean almost = counted.size() == 1 && nearStop(counted.get(0));
        return new Verdict(stop || almost || counted.size() >= 2, counted);
    }

    /**
     * Reading after reading of a recording in which the voice's own sound may be: what interrupts has to be
     * more than a word or two that the recognition made of the voice's echo, and those change with every
     * reading. So besides a word that asks to stop, it takes words of substance that were there in the reading
     * before as well: two that stayed, or one that stayed among three.
     */
    static final class Readings {
        private List<String> before = List.of();
        private List<String> almostBefore = List.of();

        Verdict next(String heard, String own) {
            List<String> substance = new ArrayList<>();
            boolean stop = false;
            List<String> foreign = foreign(heard, own);
            // Nothing of the voice in it at all, as with headphones or a user who is louder than the
            // loudspeakers: then it is the user, and there is nothing to wait for.
            List<String> all = words(heard);
            all.removeIf(word -> word.length() < 4 || SMALL.contains(word) || foreign.contains(word));
            boolean onlyTheUser = all.isEmpty();
            List<String> almost = new ArrayList<>();
            for (String word : foreign) {
                if (STOP.contains(word)) stop = true;
                // A lone "stopp" over the voice often arrives a letter off; it counts once it is heard again.
                if (nearStop(word)) {
                    if (almostBefore.contains(word) || almostBefore.stream().anyMatch(Interruption::nearStop)) stop = true;
                    almost.add(word);
                }
                // Said five times it is still one word, and so is its beginning where the recording ends in it.
                if (resembles(word, substance)) continue;
                if (STOP.contains(word) || !ALONG.contains(word) && !SMALL.contains(word) && word.length() > 2) {
                    substance.add(word);
                }
            }
            int stayed = 0;
            for (String word : substance) if (resembles(word, before)) stayed++;
            before = substance;
            almostBefore = almost;
            return new Verdict(stop || substance.size() >= 2 && stayed >= (onlyTheUser ? 1 : 2), substance);
        }
    }

    /** The words of what was understood that are not the voice's own, numbers left out. */
    static List<String> foreign(String heard, String own) {
        List<String> words = words(heard);
        int[] ownLetters = ownLetters(String.join(" ", words), String.join(" ", words(own)));
        List<String> foreign = new ArrayList<>();
        int at = 0;
        for (String word : words) {
            // Single letters are found by chance in any long text. What counts is letters in a row: three or
            // more, as a garbled word still shares them with the original; a short word has to be there whole.
            int found = 0, run = 0;
            for (int i = 0; i <= word.length(); i++) {
                if (i < word.length() && ownLetters[at + i] != 0 && (run == 0 || ownLetters[at + i] == ownLetters[at + i - 1])) {
                    run++;
                } else if (i < word.length() && ownLetters[at + i] != 0) {
                    if (run >= Math.min(3, word.length())) found += run;
                    run = 1;
                } else {
                    if (run >= Math.min(3, word.length())) found += run;
                    run = 0;
                }
            }
            at += word.length() + 1;
            if (word.length() < 4 ? found == word.length() : found * 2 >= word.length()) continue;
            if (word.chars().anyMatch(Character::isDigit)) continue; // a number is written in too many ways
            foreign.add(word);
        }
        return foreign;
    }

    /**
     * Lays what was heard along the passage of the voice's text that it fits best, with as few letters changed,
     * left out or added as possible, and says for every letter heard whether it is found there: 0 when not,
     * otherwise a number that letters share which follow each other in both. The passage may begin and end
     * anywhere: the recording holds only the last seconds of what the voice said.
     */
    static int[] ownLetters(String heard, String own) {
        int n = heard.length(), m = own.length();
        int[] found = new int[n];
        if (n == 0 || m == 0) return found;
        // A changed letter costs a little less than one left out and one added, so that a garbled word still
        // lies on its original, but words that have no place in the text are not pushed onto letters of it.
        final int change = 3, gap = 2;
        int[][] cost = new int[n + 1][m + 1];
        for (int i = 1; i <= n; i++) {
            cost[i][0] = i * gap;
            for (int j = 1; j <= m; j++) {
                int along = cost[i - 1][j - 1] + (heard.charAt(i - 1) == own.charAt(j - 1) ? 0 : change);
                cost[i][j] = Math.min(along, Math.min(cost[i - 1][j], cost[i][j - 1]) + gap);
            }
        }
        int j = 0;
        for (int k = 1; k <= m; k++) if (cost[n][k] < cost[n][j]) j = k;
        int i = n, row = 1;
        while (i > 0) {
            boolean same = j > 0 && heard.charAt(i - 1) == own.charAt(j - 1);
            // Where it costs the same, a late letter is the one left out: the voice's words come first in a
            // recording, the user's after them, and so the voice's stay together.
            if (j == 0 || cost[i][j] == cost[i - 1][j] + gap) {
                row++;
                i--;
            } else if (cost[i][j] == cost[i - 1][j - 1] + (same ? 0 : change)) {
                if (same && heard.charAt(i - 1) != ' ') found[i - 1] = row;
                else row++;
                i--;
                j--;
            } else {
                row++;
                j--;
            }
        }
        return found;
    }

    /**
     * What the user said without the words of Hermes's own voice that were recorded before them: a recording
     * that begins while the voice was still speaking starts with its last words.
     */
    static String withoutOwn(String heard, String own) {
        if (heard == null || heard.isBlank()) return "";
        String text = INVENTED.matcher(heard).replaceAll(" ").replaceAll("\\s+", " ").strip();
        if (words(own).isEmpty() || text.isEmpty()) return text;
        String[] spoken = text.split(" ");
        Set<String> foreign = new HashSet<>(foreign(text, own));
        // The beginning that is the voice's: as far as its words outweigh the others, and at least three of them.
        int best = 0, balance = 0, most = 0, ownWords = 0, ownAtBest = 0;
        for (int i = 0; i < spoken.length; i++) {
            String word = word(spoken[i]);
            if (word.isEmpty()) continue;
            if (foreign.contains(word) || word.chars().anyMatch(Character::isDigit)) {
                balance--;
            } else {
                balance++;
                ownWords++;
            }
            if (balance > most) {
                most = balance;
                best = i + 1;
                ownAtBest = ownWords;
            }
        }
        if (ownAtBest < 3) return text;
        StringBuilder rest = new StringBuilder();
        for (int i = best; i < spoken.length; i++) rest.append(spoken[i]).append(' ');
        return rest.toString().strip();
    }

    /**
     * Whether a whole turn is nothing but the voice's own words coming back: a sentence or more of which no word
     * of substance is the user's. A short turn is never taken for one, since "ja" and "nein" are in every text.
     */
    static boolean echo(String heard, String own) {
        List<String> words = words(heard);
        if (words.size() < 4 || words(own).isEmpty()) return false;
        int substance = 0;
        for (String word : foreign(heard, own)) {
            if (STOP.contains(word)) return false;
            if (!ALONG.contains(word) && !SMALL.contains(word) && word.length() > 2) substance++;
        }
        // One word in ten may be misheard beyond recognition.
        return substance * 10 <= words.size();
    }

    static List<String> words(String text) {
        List<String> words = new ArrayList<>();
        if (text == null) return words;
        String clean = INVENTED.matcher(text).replaceAll(" ");
        for (String piece : NOT_A_WORD.split(clean.toLowerCase(Locale.GERMAN))) {
            if (!piece.isEmpty()) words.add(piece);
        }
        return words;
    }

    private static String word(String written) {
        return NOT_A_WORD.matcher(written.toLowerCase(Locale.GERMAN)).replaceAll("");
    }

    private static boolean resembles(String word, List<String> own) {
        for (String other : own) if (same(word, other)) return true;
        return false;
    }

    /**
     * The same word as it may come back through loudspeaker, room and recognition: a letter off, an ending
     * missing because the recording began or ended inside the word, or a compound heard as its parts.
     */
    static boolean same(String heard, String said) {
        if (heard.equals(said)) return true;
        int shorter = Math.min(heard.length(), said.length());
        if (shorter < 4) return false;
        if (said.startsWith(heard) || said.endsWith(heard) || heard.startsWith(said) || heard.endsWith(said)) return true;
        return distance(heard, said) <= (shorter >= 8 ? 2 : 1);
    }

    private static int distance(String a, String b) {
        if (Math.abs(a.length() - b.length()) > 2) return 3;
        int[] before = new int[b.length() + 1], row = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) before[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            row[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                row[j] = Math.min(Math.min(row[j - 1], before[j]) + 1,
                        before[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            }
            int[] swap = before;
            before = row;
            row = swap;
        }
        return before[b.length()];
    }
}
