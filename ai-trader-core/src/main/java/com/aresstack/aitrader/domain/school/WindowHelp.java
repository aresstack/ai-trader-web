package com.aresstack.aitrader.domain.school;

import java.util.List;
import java.util.Objects;

/**
 * The help for one kind of window.
 *
 * @param window  the kind of window as the program identifies it, e.g. {@code warrants}
 * @param purpose one sentence: what is it there for?
 * @param howTos  ids of the most frequent things to do in it
 * @param lesson  id of the lesson that fits, or empty
 * @param terms   the most important terms in it
 */
public record WindowHelp(String window, String purpose, List<String> howTos, String lesson, List<String> terms) {
    public WindowHelp {
        Objects.requireNonNull(window, "window");
        purpose = Objects.requireNonNullElse(purpose, "");
        howTos = List.copyOf(howTos);
        lesson = Objects.requireNonNullElse(lesson, "");
        terms = List.copyOf(terms);
    }
}
