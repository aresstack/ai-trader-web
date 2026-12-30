package com.aresstack.aitrader.domain.school;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * A technical term, explained.
 *
 * @param also    other names of it, among them the way it stands in the program's tables and fields
 * @param brief   one or two sentences; also the tooltip in the program
 * @param example an example with numbers
 * @param watch   what to look out for, or empty
 * @param show    where the program shows it, or null
 * @param showWith what that window is set to first, for one with several views of which only one shows it; null for no need
 * @param showFor what the window shows for it, where not every security has it; null for whatever is there
 * @param evidence ids of the signals it stands for, as the measured hit rates know them; how often they were right is shown with it
 * @param related names of terms that belong to it
 * @param lesson  id of the lesson that explains it, or empty
 * @param asOf    the day a fact that changes was checked, or null
 */
public record GlossaryTerm(String term, List<String> also, String brief, String example, String watch, Act.Point show, Act.Put showWith,
                           Act.Example showFor, List<String> evidence, List<String> related, String lesson, List<Source> sources, LocalDate asOf) {
    public GlossaryTerm(String term, List<String> also, String brief, String example, String watch, Act.Point show, Act.Example showFor,
                        List<String> evidence, List<String> related, String lesson, List<Source> sources, LocalDate asOf) {
        this(term, also, brief, example, watch, show, null, showFor, evidence, related, lesson, sources, asOf);
    }

    public GlossaryTerm(String term, List<String> also, String brief, String example, String watch, Act.Point show,
                        List<String> related, String lesson, List<Source> sources, LocalDate asOf) {
        this(term, also, brief, example, watch, show, null, List.of(), related, lesson, sources, asOf);
    }

    public GlossaryTerm {
        Objects.requireNonNull(term, "term");
        also = List.copyOf(also);
        brief = Objects.requireNonNullElse(brief, "");
        example = Objects.requireNonNullElse(example, "");
        watch = Objects.requireNonNullElse(watch, "");
        evidence = List.copyOf(evidence);
        related = List.copyOf(related);
        lesson = Objects.requireNonNullElse(lesson, "");
        sources = List.copyOf(sources);
    }
}
