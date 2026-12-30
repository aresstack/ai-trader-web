package com.aresstack.aitrader.application.school;

import com.aresstack.aitrader.domain.school.Lesson;
import com.aresstack.aitrader.domain.school.LessonStep;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Brings back questions from earlier lessons after a few days. A question that was answered right rests longer each
 * time, one that was answered wrong comes back soon.
 */
public final class Refresher {
    /** So many questions make a round. */
    public static final int ROUND = 3;
    /** How long a question rests after so many right answers in a row; the last one holds for all further ones. */
    private static final List<Duration> REST = List.of(Duration.ofDays(1), Duration.ofDays(3), Duration.ofDays(10), Duration.ofDays(30), Duration.ofDays(90));
    /** A single question does not wait for others for ever. */
    private static final Duration PATIENCE = Duration.ofDays(4);

    /** A question of a lesson. */
    public record Card(Lesson lesson, LessonStep.Question question) {
        /** Names the question for good: it stays the same when steps are added, and is a new one when its words change. */
        public String key() {
            return lesson.id() + "#" + Integer.toHexString(question.ask().hashCode());
        }
    }

    private Refresher() {
    }

    /** The next round, the longest overdue question first; empty as long as it is not worth asking. */
    static List<Card> round(SchoolLibrary library, SchoolProgress progress, Instant now) {
        record Due(Card card, Instant since) {
        }
        List<Due> due = new ArrayList<>();
        for (Lesson lesson : library.lessons()) {
            Instant done = progress.done().get(lesson.id());
            if (done == null) continue;
            for (LessonStep.Question question : lesson.questions()) {
                Card card = new Card(lesson, question);
                SchoolProgress.Answer last = progress.answers().get(card.key());
                Instant since = last == null ? done.plus(rest(1)) : last.at().plus(rest(last.streak()));
                if (!since.isAfter(now)) due.add(new Due(card, since));
            }
        }
        due.sort(Comparator.comparing(Due::since));
        if (due.isEmpty() || due.size() < ROUND && due.get(0).since().plus(PATIENCE).isAfter(now)) return List.of();
        // Different lessons first, so that a round is not one lesson all over again.
        List<Card> round = new ArrayList<>();
        Set<String> lessons = new HashSet<>();
        for (Due each : due) if (round.size() < ROUND && lessons.add(each.card().lesson().id())) round.add(each.card());
        for (Due each : due) if (round.size() < ROUND && !round.contains(each.card())) round.add(each.card());
        return List.copyOf(round);
    }

    private static Duration rest(int streak) {
        return REST.get(Math.min(streak, REST.size() - 1));
    }
}
