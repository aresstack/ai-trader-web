package demo.ui.fx.assistant;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Where the sentences of a spoken text lie, divided as the speech service divides them: after a full stop,
 * question or exclamation mark, colon or semicolon that is followed by a space, and at every line break. So a
 * sentence the voice reports can be found in the text, and a place in the text leads to its sentence.
 */
public final class Sentences {
    private static final Pattern END = Pattern.compile("(?<=[.!?…:;])\\s+|\\R+");

    private Sentences() {
    }

    /** Where the sentence that contains this place begins. */
    public static int startOf(String text, int index) {
        int start = 0;
        Matcher ends = END.matcher(text);
        while (ends.find() && ends.end() <= index) start = ends.end();
        return Math.min(start, text.length());
    }

    /**
     * Finds a sentence the voice has begun: at or after the place the voice had reached, or else anywhere.
     *
     * @return begin and end in the text, or null when the text does not contain it
     */
    public static int[] find(String text, String sentence, int reached) {
        String wanted = sentence == null ? "" : sentence.strip();
        if (wanted.isEmpty()) return null;
        int at = text.indexOf(wanted, Math.max(0, Math.min(reached, text.length())));
        if (at < 0) at = text.indexOf(wanted);
        return at < 0 ? null : new int[] {at, at + wanted.length()};
    }
}
