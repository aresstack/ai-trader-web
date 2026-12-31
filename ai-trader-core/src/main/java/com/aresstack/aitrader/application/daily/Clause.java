package com.aresstack.aitrader.application.daily;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A piece of a sentence between commas, colons and "und": what a figure means is told by the words of its own piece. */
record Clause(int begin, int end) {
    private static final Pattern CUT = Pattern.compile("[,;:–]|\\s(?:und|während|aber|doch|dagegen|jedoch|sondern|wohingegen)\\s");

    /** The pieces of a sentence; the comma of a number and the colon of a clock time cut nothing. */
    static List<Clause> of(String sentence, List<Figures.Figure> figures) {
        List<Clause> clauses = new ArrayList<>();
        int from = 0;
        Matcher cut = CUT.matcher(sentence);
        while (cut.find()) {
            int at = cut.start();
            if (figures.stream().anyMatch(figure -> at >= figure.begin() && at < figure.end())) continue;
            clauses.add(new Clause(from, at));
            from = cut.end();
        }
        clauses.add(new Clause(from, sentence.length()));
        return clauses;
    }

    /** The piece a figure stands in. */
    static Clause around(List<Clause> clauses, Figures.Figure figure) {
        return clauses.stream().filter(clause -> clause.holds(figure.begin())).findFirst().orElse(clauses.getLast());
    }

    boolean holds(int position) {
        return position >= begin && position < end;
    }

    String in(String sentence) {
        return sentence.substring(begin, end);
    }
}
