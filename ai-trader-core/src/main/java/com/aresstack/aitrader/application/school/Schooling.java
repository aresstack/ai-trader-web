package com.aresstack.aitrader.application.school;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.domain.school.Course;
import com.aresstack.aitrader.domain.school.Goal;
import com.aresstack.aitrader.domain.school.Lesson;
import com.aresstack.aitrader.domain.school.LessonStep;
import com.aresstack.aitrader.domain.school.PathQuestion;
import com.aresstack.aitrader.domain.trader.TraderProfile;

import java.time.Clock;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/**
 * One user's way through the school: which lesson comes next, what is done, what they can do already, which questions
 * are due again and what may be offered. There are no marks; whatever is remembered here only decides what is shown
 * first.
 *
 * <p>Thread-safe. Listeners are called on the thread that changed something.
 */
public final class Schooling {
    public enum Standing {
        /** Not taken yet. */
        OPEN,
        /** Not taken, but the user can do it: they said so, or have done it in the program. */
        KNOWN,
        DONE
    }

    private final SchoolLibrary library;
    private final SchoolSearch search;
    private final List<PathQuestion> pathQuestions;
    private final SchoolMemory memory;
    private final TraderProfiles profiles;
    private final Clock clock;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private SchoolProgress progress;

    /** @param profiles "Mein Handel": how much the user knows and what they trade */
    public Schooling(SchoolContent content, SchoolMemory memory, TraderProfiles profiles, Clock clock) {
        library = content.library();
        search = new SchoolSearch(library);
        pathQuestions = content.path();
        this.memory = memory;
        this.profiles = Objects.requireNonNull(profiles, "profiles");
        this.clock = Objects.requireNonNull(clock, "clock");
        progress = Objects.requireNonNullElse(memory.read(), SchoolProgress.NONE);
        // Another experience or other products lead another way.
        profiles.onChange(profile -> told());
    }

    public SchoolLibrary library() {
        return library;
    }

    public SchoolSearch search() {
        return search;
    }

    /** The program's time; in the demo it is not the time on the wall. */
    public Clock clock() {
        return clock;
    }

    public synchronized SchoolProgress progress() {
        return progress;
    }

    /** Called after every change, until closed. */
    public Subscription listen(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    // ── Lessons ────────────────────────────────────────────────

    public Standing standing(Lesson lesson) {
        SchoolProgress now = progress();
        if (now.done().containsKey(lesson.id())) return Standing.DONE;
        return now.known().contains(lesson.id()) || Skills.cover(lesson, now.skills()) ? Standing.KNOWN : Standing.OPEN;
    }

    /** The courses in the order that suits this user. */
    public List<Course> courses() {
        return LearningPath.order(library.courses(), pathQuestions, pathQuestions.stream().map(this::answer).toList());
    }

    /** The lesson to go on with: one that was left half way, otherwise the next open one on the user's way. */
    public Optional<Lesson> next() {
        Optional<Lesson> broken = library.lesson(progress().broken()).filter(lesson -> standing(lesson) == Standing.OPEN);
        return broken.isPresent() ? broken : open(LearningPath.lessons(library, courses()));
    }

    /** What fits after this lesson: what it recommends itself, otherwise the next one on the way. */
    public Optional<Lesson> after(Lesson lesson) {
        Optional<Lesson> recommended = open(lesson.next().stream().map(library::lesson).flatMap(Optional::stream).toList());
        if (recommended.isPresent()) return recommended;
        return open(LearningPath.lessons(library, courses()).stream().filter(other -> !other.id().equals(lesson.id())).toList());
    }

    private Optional<Lesson> open(List<Lesson> lessons) {
        return lessons.stream().filter(lesson -> standing(lesson) == Standing.OPEN).findFirst();
    }

    public void finished(Lesson lesson) {
        change(now -> now.finished(lesson.id(), clock.instant()));
    }

    /** Left before the end; {@link #next()} offers it again. */
    public void broken(Lesson lesson) {
        change(now -> now.done().containsKey(lesson.id()) ? now : now.broken(lesson.id()));
    }

    /** "I know this already", or not after all. */
    public void known(Lesson lesson, boolean yes) {
        change(now -> now.known(lesson.id(), yes));
    }

    /** The user has done this on their own, outside any lesson. */
    public void did(Goal goal) {
        Skills.name(goal).ifPresent(skill -> change(now -> now.skills().contains(skill) ? now : now.skill(skill)));
    }

    // ── Questions ──────────────────────────────────────────────

    /** Questions from earlier lessons that are due again; empty when there is nothing worth asking. */
    public List<Refresher.Card> refresher() {
        return Refresher.round(library, progress(), clock.instant());
    }

    public void answered(Lesson lesson, LessonStep.Question question, boolean right) {
        String key = new Refresher.Card(lesson, question).key();
        change(now -> now.answered(key, right, clock.instant()));
    }

    // ── The first visit ────────────────────────────────────────

    /** The short questions of the first visit: what the program does not know yet. Empty once they were put. */
    public List<PathQuestion> firstQuestions() {
        if (progress().asked()) return List.of();
        return pathQuestions.stream().filter(question -> answer(question) < 0).toList();
    }

    /** All questions that decide the way, for whoever wants to choose it anew. */
    public List<PathQuestion> pathQuestions() {
        return pathQuestions;
    }

    /** The answer that holds now: its index, -1 while nobody has given one. */
    public int answer(PathQuestion question) {
        if (question.about() == PathQuestion.About.GOAL) return Math.min(progress().goal(), question.choices().size() - 1);
        return profiles.chosen() ? closest(question, profiles.current()) : -1;
    }

    /**
     * What the user has answered. Experience and products go to "Mein Handel" and count everywhere in the program.
     * The questions are not put by themselves again, whether all of them were answered or none.
     */
    public void answered(Map<PathQuestion, Integer> answers) {
        int goal = progress().goal();
        for (Map.Entry<PathQuestion, Integer> each : answers.entrySet()) {
            PathQuestion.Choice choice = each.getKey().choices().get(each.getValue());
            switch (each.getKey().about()) {
                case GOAL -> goal = each.getValue();
                case EXPERIENCE -> profiles.change(profile -> profile.withExperience(TraderProfile.Experience.valueOf(choice.means().get(0))));
                case PRODUCTS -> profiles.change(profile -> profile.withProducts(choice.means().stream().map(TraderProfile.Product::valueOf).toList()));
            }
        }
        int chosen = goal;
        change(now -> now.asked(chosen));
    }

    /** The answer that comes closest to what "Mein Handel" says; it may name products in any combination. */
    private static int closest(PathQuestion question, TraderProfile profile) {
        Set<String> says = question.about() == PathQuestion.About.EXPERIENCE ? Set.of(profile.experience().name())
                : profile.products().stream().map(Enum::name).collect(Collectors.toSet());
        int best = -1, fewest = Integer.MAX_VALUE;
        for (int index = 0; index < question.choices().size(); index++) {
            Set<String> different = new HashSet<>(says);
            for (String one : question.choices().get(index).means()) if (!different.remove(one)) different.add(one);
            if (different.size() < fewest) {
                fewest = different.size();
                best = index;
            }
        }
        return best;
    }

    // ── Offers ─────────────────────────────────────────────────

    /**
     * Whether the school may offer something on this occasion now: true once per occasion, and never when the user has
     * switched offers off.
     */
    public boolean offer(String occasion) {
        boolean[] first = new boolean[1];
        change(now -> {
            first[0] = now.offers() && !now.offered().contains(occasion);
            return first[0] ? now.offered(occasion) : now;
        });
        return first[0];
    }

    public void allowOffers(boolean allowed) {
        change(now -> now.offers(allowed));
    }

    private void change(UnaryOperator<SchoolProgress> how) {
        synchronized (this) {
            SchoolProgress changed = how.apply(progress);
            if (changed.equals(progress)) return;
            progress = changed;
            memory.write(changed);
        }
        told();
    }

    private void told() {
        listeners.forEach(Runnable::run);
    }
}
