package com.aresstack.aitrader.application.school;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rules for a text a voice reads aloud: signs and abbreviations that look fine on paper are read letter by letter or
 * left out, and nobody follows three sentences while watching something else.
 */
public final class SpokenText {
    /** Signs a voice stumbles over, with what to write instead. */
    private static final List<String[]> SIGNS = List.of(new String[] {"(", "Klammer"}, new String[] {")", "Klammer"},
            new String[] {"%", "„%“ statt „Prozent“"}, new String[] {"€", "„€“ statt „Euro“"}, new String[] {"$", "„$“ statt „Dollar“"},
            new String[] {"&", "„&“ statt „und“"}, new String[] {"→", "ein Pfeil"}, new String[] {"…", "Auslassungspunkte"});
    private static final Pattern SHORT = Pattern.compile("(?<![\\p{L}])(z\\.\\s?B\\.|d\\.\\s?h\\.|u\\.\\s?a\\.|i\\.\\s?d\\.\\s?R\\.|ca\\.|bzw\\.|usw\\."
            + "|etc\\.|evtl\\.|ggf\\.|inkl\\.|Mio\\.|Mrd\\.|Nr\\.|vs\\.|sog\\.|mind\\.|max\\.|min\\.)");
    /** The end of a sentence; a dot behind a digit belongs to a number or a date. */
    private static final Pattern END = Pattern.compile("(?<!\\d)[.!?]+(?=\\s|$)|(?<=\\d)[.!?]+(?=$)");

    private SpokenText() {
    }

    /** What a voice would stumble over in this text, in words; empty when it can be read aloud. */
    public static List<String> stumbles(String text) {
        List<String> found = new ArrayList<>();
        String spoken = text == null ? "" : text;
        for (String[] sign : SIGNS) if (spoken.contains(sign[0]) && !found.contains(sign[1])) found.add(sign[1]);
        Matcher shortened = SHORT.matcher(spoken);
        while (shortened.find()) found.add("die Abkürzung „" + shortened.group(1) + "“");
        return found;
    }

    public static int sentences(String text) {
        String spoken = text == null ? "" : text.strip();
        if (spoken.isEmpty()) return 0;
        int count = 0, reached = 0;
        Matcher ends = END.matcher(spoken);
        while (ends.find()) {
            count++;
            reached = ends.end();
        }
        return spoken.substring(reached).isBlank() ? count : count + 1;
    }
}
