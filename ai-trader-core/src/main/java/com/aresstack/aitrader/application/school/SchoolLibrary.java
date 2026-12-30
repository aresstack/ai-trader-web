package com.aresstack.aitrader.application.school;

import com.aresstack.aitrader.domain.school.Course;
import com.aresstack.aitrader.domain.school.GlossaryTerm;
import com.aresstack.aitrader.domain.school.HowTo;
import com.aresstack.aitrader.domain.school.Lesson;
import com.aresstack.aitrader.domain.school.WindowHelp;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Everything the school teaches: courses with their lessons, the glossary, the instructions and the help for each
 * window. Read once at start and never changed afterwards.
 */
public final class SchoolLibrary {
    private final List<Course> courses;
    private final Map<String, Lesson> lessons = new LinkedHashMap<>();
    private final List<GlossaryTerm> terms;
    private final Map<String, GlossaryTerm> byName = new HashMap<>();
    private final Map<String, HowTo> howTos = new LinkedHashMap<>();
    private final Map<String, WindowHelp> windows = new LinkedHashMap<>();

    public SchoolLibrary(List<Course> courses, Collection<Lesson> lessons, Collection<GlossaryTerm> terms, Collection<HowTo> howTos,
                         Collection<WindowHelp> windows) {
        for (Lesson lesson : lessons) this.lessons.putIfAbsent(lesson.id(), lesson);
        // A course is shown with the lessons that are there; one without any is not shown at all.
        List<Course> filled = new ArrayList<>();
        for (Course course : courses) {
            List<String> there = course.lessons().stream().filter(this.lessons::containsKey).toList();
            if (!there.isEmpty()) filled.add(new Course(course.id(), course.title(), course.audience(), there));
        }
        this.courses = List.copyOf(filled);
        Collator german = Collator.getInstance(Locale.GERMAN);
        List<GlossaryTerm> sorted = new ArrayList<>(terms);
        sorted.sort(Comparator.comparing(GlossaryTerm::term, german));
        this.terms = List.copyOf(sorted);
        // A term's own name goes before another term's second name.
        for (GlossaryTerm term : sorted) byName.putIfAbsent(name(term.term()), term);
        for (GlossaryTerm term : sorted) for (String also : term.also()) byName.putIfAbsent(name(also), term);
        for (HowTo howTo : howTos) this.howTos.putIfAbsent(howTo.id(), howTo);
        for (WindowHelp help : windows) this.windows.putIfAbsent(help.window(), help);
    }

    public static SchoolLibrary empty() {
        return new SchoolLibrary(List.of(), List.of(), List.of(), List.of(), List.of());
    }

    /** The courses that have lessons, in the order they are taught. */
    public List<Course> courses() {
        return courses;
    }

    public Optional<Course> course(String id) {
        return courses.stream().filter(course -> course.id().equals(id)).findFirst();
    }

    public Optional<Course> courseOf(Lesson lesson) {
        return courses.stream().filter(course -> course.lessons().contains(lesson.id())).findFirst();
    }

    /** Every lesson in teaching order: course by course. */
    public List<Lesson> lessons() {
        List<Lesson> all = new ArrayList<>();
        for (Course course : courses) all.addAll(lessons(course));
        return all;
    }

    public List<Lesson> lessons(Course course) {
        return course.lessons().stream().map(lessons::get).toList();
    }

    public Optional<Lesson> lesson(String id) {
        return Optional.ofNullable(id == null ? null : lessons.get(id.strip()));
    }

    /** The glossary in German alphabetical order. */
    public List<GlossaryTerm> terms() {
        return terms;
    }

    /**
     * The term with this name, by its own or another name of it. A name as a column title writes it is understood
     * too: "Spread (%)", "Omega:", "Diff. %".
     */
    public Optional<GlossaryTerm> term(String text) {
        if (text == null || text.isBlank()) return Optional.empty();
        GlossaryTerm exact = byName.get(name(text));
        if (exact != null) return Optional.of(exact);
        String bare = text.strip().replaceFirst("\\s*[:…]+$", "").replaceFirst("\\s*\\([^)]*\\)$", "")
                .replaceFirst("\\s+(in\\s+)?(%|€|EUR|USD|\\$|Prozent|Stück|Mio\\.?|Mrd\\.?|Tage|Tagen)$", "");
        return Optional.ofNullable(byName.get(name(bare)));
    }

    public List<HowTo> howTos() {
        return List.copyOf(howTos.values());
    }

    public Optional<HowTo> howTo(String id) {
        return Optional.ofNullable(id == null ? null : howTos.get(id.strip()));
    }

    /** The instructions about one kind of window: first the ones its help names, then the others. */
    public List<HowTo> howTosFor(String window) {
        List<HowTo> found = new ArrayList<>();
        window(window).ifPresent(help -> help.howTos().forEach(id -> howTo(id).ifPresent(found::add)));
        for (HowTo howTo : howTos.values()) if (howTo.window().equals(window) && !found.contains(howTo)) found.add(howTo);
        return found;
    }

    public Collection<WindowHelp> windows() {
        return List.copyOf(windows.values());
    }

    /** The help for a kind of window, e.g. {@code warrants}. */
    public Optional<WindowHelp> window(String kind) {
        return Optional.ofNullable(kind == null ? null : windows.get(kind.strip()));
    }

    /** Nothing to teach: the files could not be read. */
    public boolean isEmpty() {
        return lessons.isEmpty() && terms.isEmpty() && howTos.isEmpty();
    }

    private static String name(String text) {
        return text.strip().replaceAll("\\s+", " ").toLowerCase(Locale.GERMAN);
    }
}
