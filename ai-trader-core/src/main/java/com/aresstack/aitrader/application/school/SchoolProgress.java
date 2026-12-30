package com.aresstack.aitrader.application.school;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * What the school remembers about its user. A value: every change gives a new one.
 *
 * @param done    lessons that were finished, with the last time
 * @param known   lessons the user has marked as known without taking them
 * @param broken  the lesson that was left before its end, to go on with; empty when there is none
 * @param answers the last answer to each question, by its key ({@link Refresher.Card#key()})
 * @param asked   whether the questions of the first visit were put, answered or not
 * @param goal    what the user wants to be able to do first: index of the answer, -1 while nothing was said
 * @param offers  whether the school may offer a lesson unasked
 * @param offered occasions at which it has done so; each comes once
 * @param skills  what the user has done in the program without being told ({@link Skills})
 */
public record SchoolProgress(Map<String, Instant> done, Set<String> known, String broken, Map<String, Answer> answers,
                             boolean asked, int goal, boolean offers, Set<String> offered, Set<String> skills) {
    /**
     * @param streak so many times in a row the question was answered right; 0 after a wrong answer
     * @param at     when it was answered last
     */
    public record Answer(int streak, Instant at) {
        public Answer {
            streak = Math.max(0, streak);
            Objects.requireNonNull(at, "at");
        }
    }

    public static final SchoolProgress NONE = new SchoolProgress(Map.of(), Set.of(), "", Map.of(), false, -1, true, Set.of(), Set.of());

    public SchoolProgress {
        done = Map.copyOf(done);
        known = Set.copyOf(known);
        broken = Objects.requireNonNullElse(broken, "");
        answers = Map.copyOf(answers);
        offered = Set.copyOf(offered);
        skills = Set.copyOf(skills);
    }

    SchoolProgress finished(String lesson, Instant at) {
        Map<String, Instant> more = new LinkedHashMap<>(done);
        more.put(lesson, at);
        return new SchoolProgress(more, known, broken.equals(lesson) ? "" : broken, answers, asked, goal, offers, offered, skills);
    }

    SchoolProgress broken(String lesson) {
        return new SchoolProgress(done, known, lesson, answers, asked, goal, offers, offered, skills);
    }

    SchoolProgress known(String lesson, boolean yes) {
        return new SchoolProgress(done, with(known, lesson, yes), broken, answers, asked, goal, offers, offered, skills);
    }

    SchoolProgress answered(String question, boolean right, Instant at) {
        Map<String, Answer> more = new LinkedHashMap<>(answers);
        Answer before = answers.get(question);
        more.put(question, new Answer(right ? (before == null ? 1 : before.streak() + 1) : 0, at));
        return new SchoolProgress(done, known, broken, more, asked, goal, offers, offered, skills);
    }

    SchoolProgress asked(int goal) {
        return new SchoolProgress(done, known, broken, answers, true, goal, offers, offered, skills);
    }

    SchoolProgress offers(boolean allowed) {
        return new SchoolProgress(done, known, broken, answers, asked, goal, allowed, offered, skills);
    }

    SchoolProgress offered(String occasion) {
        return new SchoolProgress(done, known, broken, answers, asked, goal, offers, with(offered, occasion, true), skills);
    }

    SchoolProgress skill(String skill) {
        return new SchoolProgress(done, known, broken, answers, asked, goal, offers, offered, with(skills, skill, true));
    }

    private static Set<String> with(Set<String> all, String one, boolean in) {
        Set<String> changed = new LinkedHashSet<>(all);
        if (in) changed.add(one);
        else changed.remove(one);
        return changed;
    }
}
