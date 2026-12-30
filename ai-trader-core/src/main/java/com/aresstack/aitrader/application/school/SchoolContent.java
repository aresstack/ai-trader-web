package com.aresstack.aitrader.application.school;

import com.aresstack.aitrader.domain.school.Course;
import com.aresstack.aitrader.domain.school.GlossaryTerm;
import com.aresstack.aitrader.domain.school.HowTo;
import com.aresstack.aitrader.domain.school.Lesson;
import com.aresstack.aitrader.domain.school.PathQuestion;
import com.aresstack.aitrader.domain.school.WindowHelp;

import java.util.List;
import java.util.Set;

/**
 * The school's files as they were read, before anything is left out or put in order: what {@link SchoolContentCheck}
 * looks at and {@link SchoolLibrary} is made of.
 *
 * @param pictures file names of the explaining pictures
 * @param path     the questions of the first visit
 */
public record SchoolContent(List<Course> courses, List<Lesson> lessons, List<GlossaryTerm> terms, List<HowTo> howTos,
                            List<WindowHelp> windows, Set<String> pictures, List<PathQuestion> path) {
    public SchoolContent {
        courses = List.copyOf(courses);
        lessons = List.copyOf(lessons);
        terms = List.copyOf(terms);
        howTos = List.copyOf(howTos);
        windows = List.copyOf(windows);
        pictures = Set.copyOf(pictures);
        path = List.copyOf(path);
    }

    /** Nothing to teach. */
    public static SchoolContent empty() {
        return new SchoolContent(List.of(), List.of(), List.of(), List.of(), List.of(), Set.of(), List.of());
    }

    public SchoolLibrary library() {
        return new SchoolLibrary(courses, lessons, terms, howTos, windows);
    }
}
