package com.aresstack.aitrader.adapter.avatar;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Turns German text into the mouth shapes of its sounds, in the order and roughly at the pace they are spoken.
 * Spelling is read by rules, as a reader would; no dictionary, no network, no model. The times are an estimate
 * of a calm speaking voice, not a measurement of the voice that is heard.
 */
public final class LipSync {
    /**
     * One mouth shape held for a while.
     *
     * @param start  seconds after the start of the text
     * @param end    seconds after the start of the text
     * @param mouth  the shape, or {@code null} for a closed, resting mouth (a pause)
     * @param weight how far the shape is taken, 0 to 1
     */
    public record Cue(double start, double end, Mouth mouth, float weight) { }

    private static final double VOWEL = 0.085;
    private static final double LONG_VOWEL = 0.13;
    private static final double CONSONANT = 0.06;
    private static final double BETWEEN_WORDS = 0.035;
    private static final double SHORT_PAUSE = 0.22;
    private static final double LONG_PAUSE = 0.4;

    private LipSync() {
    }

    /** The mouth shapes of a text; empty for text without anything to say. */
    public static List<Cue> of(String text) {
        List<Cue> cues = new ArrayList<>();
        if (text == null) return cues;
        String plain = text.toLowerCase(Locale.GERMAN);
        double[] at = {0};
        int i = 0;
        while (i < plain.length()) {
            char c = plain.charAt(i);
            if (Character.isLetter(c)) {
                i = sound(plain, i, cues, at);
            } else if (Character.isDigit(c)) {
                // A digit is spoken as a word of about two syllables.
                add(cues, at, Mouth.AA, 0.7f, VOWEL);
                add(cues, at, Mouth.UH, 0.5f, CONSONANT);
                add(cues, at, Mouth.EE, 0.6f, VOWEL);
                add(cues, at, Mouth.UH, 0.5f, CONSONANT);
                i++;
            } else {
                if (!cues.isEmpty()) {
                    double pause = switch (c) {
                        case '.', '!', '?', ':', '\n' -> LONG_PAUSE;
                        case ',', ';', '–', '—', '(', ')' -> SHORT_PAUSE;
                        case ' ', '-', '/' -> BETWEEN_WORDS;
                        default -> 0;
                    };
                    Cue last = cues.get(cues.size() - 1);
                    if (pause > 0 && last.mouth() == null) {
                        // Several signs in a row are one pause, as long as its longest.
                        double length = Math.max(pause, last.end() - last.start());
                        cues.set(cues.size() - 1, new Cue(last.start(), last.start() + length, null, 0));
                        at[0] = last.start() + length;
                    } else if (pause > 0) {
                        add(cues, at, null, 0, pause);
                    }
                }
                i++;
            }
        }
        return cues;
    }

    /** How long a text takes to say, in seconds. */
    public static double seconds(String text) {
        List<Cue> cues = of(text);
        return cues.isEmpty() ? 0 : cues.get(cues.size() - 1).end();
    }

    /** Reads the sound at a position and returns the position after it. */
    private static int sound(String text, int i, List<Cue> cues, double[] at) {
        String rest = text.substring(i, Math.min(text.length(), i + 4));
        boolean wordEnds2 = wordEndsAt(text, i + 2);
        boolean wordEnds1 = wordEndsAt(text, i + 1);
        boolean wordStarts = i == 0 || !Character.isLetter(text.charAt(i - 1));
        // Longest spellings first.
        if (rest.startsWith("sch")) return consonant(cues, at, Mouth.OO, 0.45f, i + 3);
        if (rest.startsWith("eu") || rest.startsWith("äu")) return glide(cues, at, Mouth.OO, Mouth.EE, i + 2);
        if (rest.startsWith("ei") || rest.startsWith("ai")) return glide(cues, at, Mouth.AA, Mouth.EE, i + 2);
        if (rest.startsWith("au")) return glide(cues, at, Mouth.AA, Mouth.OO, i + 2);
        if (rest.startsWith("ie") || rest.startsWith("ih")) return vowel(cues, at, Mouth.EE, 0.9f, LONG_VOWEL, i + 2);
        if (rest.startsWith("aa") || rest.startsWith("ah")) return vowel(cues, at, Mouth.AA, 1f, LONG_VOWEL, i + 2);
        if (rest.startsWith("ee") || rest.startsWith("eh") || rest.startsWith("äh")) {
            return vowel(cues, at, Mouth.EE, 0.8f, LONG_VOWEL, i + 2);
        }
        if (rest.startsWith("oo") || rest.startsWith("oh") || rest.startsWith("öh")) {
            return vowel(cues, at, Mouth.OO, 0.85f, LONG_VOWEL, i + 2);
        }
        if (rest.startsWith("uh") || rest.startsWith("üh")) return vowel(cues, at, Mouth.OO, 1f, LONG_VOWEL, i + 2);
        if (rest.startsWith("pf")) return consonant(cues, at, Mouth.FV, 0.9f, i + 2);
        if (rest.startsWith("ph")) return consonant(cues, at, Mouth.FV, 0.9f, i + 2);
        if (rest.startsWith("qu")) return consonant(cues, at, Mouth.OO, 0.6f, i + 2);
        if (rest.startsWith("ch") || rest.startsWith("ck") || rest.startsWith("ng")) {
            return consonant(cues, at, Mouth.UH, 0.45f, i + 2);
        }
        // The unstressed endings of German words: "bitte", "Wasser", "haben", "Handel".
        if (!wordStarts && (rest.startsWith("er") || rest.startsWith("en") || rest.startsWith("el")) && wordEnds2) {
            add(cues, at, Mouth.UH, 0.55f, VOWEL);
            return i + 2;
        }
        if (!wordStarts && rest.startsWith("e") && wordEnds1) return vowel(cues, at, Mouth.UH, 0.55f, VOWEL, i + 1);
        char c = text.charAt(i);
        boolean doubled = i + 1 < text.length() && text.charAt(i + 1) == c;
        switch (c) {
            case 'a': return vowel(cues, at, Mouth.AA, 0.95f, VOWEL, i + 1);
            case 'e': case 'ä': return vowel(cues, at, Mouth.EE, 0.7f, VOWEL, i + 1);
            case 'i': case 'y': case 'j': return vowel(cues, at, Mouth.EE, 0.9f, VOWEL, i + 1);
            case 'o': case 'ö': return vowel(cues, at, Mouth.OO, 0.8f, VOWEL, i + 1);
            case 'u': case 'ü': return vowel(cues, at, Mouth.OO, 1f, VOWEL, i + 1);
            case 'f': case 'v': case 'w': return consonant(cues, at, Mouth.FV, 0.9f, doubled ? i + 2 : i + 1);
            case 'm': case 'b': case 'p': return consonant(cues, at, Mouth.MBP, 1f, doubled ? i + 2 : i + 1);
            default:
                // Sounds made behind the lips: the mouth stays a little open and passes on.
                return consonant(cues, at, Mouth.UH, 0.4f, doubled ? i + 2 : i + 1);
        }
    }

    private static boolean wordEndsAt(String text, int position) {
        return position >= text.length() || !Character.isLetter(text.charAt(position));
    }

    private static int vowel(List<Cue> cues, double[] at, Mouth mouth, float weight, double seconds, int next) {
        add(cues, at, mouth, weight, seconds);
        return next;
    }

    private static int consonant(List<Cue> cues, double[] at, Mouth mouth, float weight, int next) {
        add(cues, at, mouth, weight, CONSONANT);
        return next;
    }

    /** A sound that moves from one shape into another, as "ei" and "au". */
    private static int glide(List<Cue> cues, double[] at, Mouth from, Mouth to, int next) {
        add(cues, at, from, 0.9f, VOWEL * 0.8);
        add(cues, at, to, 0.7f, VOWEL * 0.7);
        return next;
    }

    private static void add(List<Cue> cues, double[] at, Mouth mouth, float weight, double seconds) {
        cues.add(new Cue(at[0], at[0] + seconds, mouth, weight));
        at[0] += seconds;
    }
}
