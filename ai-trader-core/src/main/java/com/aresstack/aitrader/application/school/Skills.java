package com.aresstack.aitrader.application.school;

import com.aresstack.aitrader.domain.school.Goal;
import com.aresstack.aitrader.domain.school.Lesson;
import com.aresstack.aitrader.domain.school.LessonStep;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * What a user can do already, judged by what they have done in the program without being told. A lesson whose tasks are
 * all of that kind need not be taken.
 */
public final class Skills {
    private Skills() {
    }

    /**
     * The name under which reaching this goal is remembered; empty for a goal that says nothing about the user later
     * on, such as a filter that happens to stand on a certain value.
     */
    public static Optional<String> name(Goal goal) {
        return Optional.ofNullable(switch (goal) {
            case Goal.Opened opened -> "opened:" + opened.window();
            case Goal.IndicatorShown indicator -> "indicator:" + indicator.name().toLowerCase(Locale.ROOT);
            case Goal.Drawn drawn -> "drawn";
            case Goal.Watched watched -> "watched";
            case Goal.AlarmSet alarm -> "alarm";
            case Goal.PracticeOrder order -> "practice-order";
            case Goal.Setting setting -> null;
            case Goal.Selected selected -> null;
            case null -> null;
        });
    }

    /**
     * Whether someone with these skills knows what the lesson has them do. Having opened a window proves nothing about
     * working with it, so at least one task must ask for more than that, and a lesson without tasks is never known.
     */
    static boolean cover(Lesson lesson, Set<String> skills) {
        boolean proof = false;
        for (LessonStep step : lesson.steps()) {
            if (!(step instanceof LessonStep.Task task)) continue;
            Optional<String> name = name(task.goal());
            if (name.isEmpty() || !skills.contains(name.get())) return false;
            proof |= !(task.goal() instanceof Goal.Opened);
        }
        return proof;
    }
}
