package com.aresstack.aitrader.domain.school;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * One lesson of three to five minutes: it answers one question from everyday trading, shows it in the running
 * program, lets the user do it and ends with a sentence to remember.
 *
 * @param id       course and name, e.g. {@code derivate/optionsschein-auswaehlen}
 * @param advisor  who gives it: {@code handel}, {@code politik} or {@code forschung}
 * @param needs    lessons one should know before
 * @param opening  one sentence that says what it is about
 * @param remember the sentence to remember
 * @param next     lessons that fit afterwards
 * @param terms    technical terms the lesson uses, as the glossary names them
 * @param sources  where facts come from that change over time
 * @param asOf     the day the lesson was checked last
 */
public record Lesson(String id, String title, int minutes, String advisor, List<String> needs, String opening,
                     List<LessonStep> steps, String remember, List<String> next, List<String> terms, List<Source> sources,
                     LocalDate asOf) {
    public Lesson {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(asOf, "asOf");
        needs = List.copyOf(needs);
        steps = List.copyOf(steps);
        next = List.copyOf(next);
        terms = List.copyOf(terms);
        sources = List.copyOf(sources);
    }

    /** The course the lesson belongs to: the part of its id before the slash. */
    public String course() {
        int slash = id.indexOf('/');
        return slash < 0 ? id : id.substring(0, slash);
    }

    public List<LessonStep.Question> questions() {
        return steps.stream().filter(LessonStep.Question.class::isInstance).map(LessonStep.Question.class::cast).toList();
    }
}
