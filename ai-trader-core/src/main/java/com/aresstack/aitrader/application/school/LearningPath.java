package com.aresstack.aitrader.application.school;

import com.aresstack.aitrader.domain.school.Course;
import com.aresstack.aitrader.domain.school.Lesson;
import com.aresstack.aitrader.domain.school.PathQuestion;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The order in which this user best takes the courses, from the answers at the first visit. */
final class LearningPath {
    /** What the user wants to be able to do counts more than what they are and trade. */
    private static final int GOAL_COUNTS = 3;

    private LearningPath() {
    }

    /**
     * An answer moves the courses it names forward, the first one most. Courses no answer names follow in teaching
     * order, and without answers all of them do.
     *
     * @param answers index of the chosen answer per question, -1 for none
     */
    static List<Course> order(List<Course> courses, List<PathQuestion> questions, List<Integer> answers) {
        Map<String, Integer> weight = new HashMap<>();
        for (int index = 0; index < Math.min(questions.size(), answers.size()); index++) {
            List<PathQuestion.Choice> choices = questions.get(index).choices();
            int chosen = answers.get(index);
            if (chosen < 0 || chosen >= choices.size()) continue;
            List<String> named = choices.get(chosen).courses();
            int counts = questions.get(index).about() == PathQuestion.About.GOAL ? GOAL_COUNTS : 1;
            for (int place = 0; place < named.size(); place++) weight.merge(named.get(place), counts * (named.size() - place), Integer::sum);
        }
        List<Course> ordered = new ArrayList<>(courses);
        ordered.sort(Comparator.comparingInt((Course course) -> -weight.getOrDefault(course.id(), 0)));
        return ordered;
    }

    /** Every lesson once, course by course; what a lesson needs goes before it. */
    static List<Lesson> lessons(SchoolLibrary library, List<Course> courses) {
        Set<Lesson> ordered = new LinkedHashSet<>();
        for (Course course : courses) {
            for (Lesson lesson : library.lessons(course)) add(library, lesson, ordered, new LinkedHashSet<>());
        }
        return List.copyOf(ordered);
    }

    private static void add(SchoolLibrary library, Lesson lesson, Set<Lesson> ordered, Set<String> waiting) {
        // Two lessons that need each other must not go round in circles.
        if (ordered.contains(lesson) || !waiting.add(lesson.id())) return;
        for (String need : lesson.needs()) library.lesson(need).ifPresent(before -> add(library, before, ordered, waiting));
        ordered.add(lesson);
    }
}
