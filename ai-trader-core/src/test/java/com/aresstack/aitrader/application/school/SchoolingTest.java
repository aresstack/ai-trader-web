package com.aresstack.aitrader.application.school;

import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.domain.school.Course;
import com.aresstack.aitrader.domain.school.Goal;
import com.aresstack.aitrader.domain.school.Lesson;
import com.aresstack.aitrader.domain.school.LessonStep;
import com.aresstack.aitrader.domain.school.PathQuestion;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SchoolingTest {
    private static final Goal CHART_OPEN = new Goal.Opened("chart");
    private final Lesson first = lesson("programm/erste-schritte", List.of(), List.of(), task(CHART_OPEN), task(new Goal.Watched()));
    private final Lesson candles = lesson("chart/kerzen", List.of(), List.of("chart/trend"), question("Was zeigt der Docht?"), question("Was heißt grün?"));
    private final Lesson trend = lesson("chart/trend", List.of("chart/kerzen"), List.of(), question("Wann gilt ein Trend?"));
    private final Lesson warrant = lesson("derivate/schein", List.of("chart/trend"), List.of(), question("Was ist Omega?"), task(CHART_OPEN));
    private final Time time = new Time(Instant.parse("2026-12-30T18:00:00Z"));
    private final SchoolMemory memory = SchoolMemory.passing();
    private final PathQuestion experience = new PathQuestion(PathQuestion.About.EXPERIENCE, "Wie gut kennst du dich aus?",
            List.of(new PathQuestion.Choice("Gar nicht", List.of("BEGINNER"), List.of("programm")), new PathQuestion.Choice("Gut", List.of("EXPERT"), List.of("chart")),
                    new PathQuestion.Choice("Etwas", List.of("SOME"), List.of())));
    private final PathQuestion products = new PathQuestion(PathQuestion.About.PRODUCTS, "Womit handelst du?",
            List.of(new PathQuestion.Choice("Aktien", List.of("SHARE"), List.of("chart")),
                    new PathQuestion.Choice("Scheine", List.of("WARRANT", "KNOCK_OUT"), List.of("derivate"))));
    private final PathQuestion goal = new PathQuestion(PathQuestion.About.GOAL, "Was willst du zuerst können?",
            List.of(new PathQuestion.Choice("Bedienen", List.of(), List.of("programm")), new PathQuestion.Choice("Auswählen", List.of(), List.of("derivate"))));
    private final TraderProfiles profiles = new TraderProfiles(new TraderProfiles.Store() {
        @Override public Optional<TraderProfile> load() {
            return Optional.empty();
        }

        @Override public void save(TraderProfile profile) {
        }
    }, Runnable::run);

    @Test void leadsThroughTheCoursesInTeachingOrder() {
        Schooling school = school();
        assertEquals(first, school.next().orElseThrow());
        school.finished(first);
        assertEquals(Schooling.Standing.DONE, school.standing(first));
        assertEquals(candles, school.next().orElseThrow());
    }

    @Test void theAnswersOfTheFirstVisitChangeTheOrderAndWhatALessonNeedsStillGoesFirst() {
        Schooling school = school();
        assertEquals(List.of(experience, products, goal), school.firstQuestions());
        school.answered(Map.of(experience, 0, goal, 1));
        assertEquals(List.of("derivate", "programm", "chart"), school.courses().stream().map(Course::id).toList());
        // The warrant needs the trend, and the trend needs the candles.
        assertEquals(candles, school.next().orElseThrow());
        assertEquals(List.of(), school.firstQuestions(), "The questions come once, answered or not.");
        assertEquals(TraderProfile.Experience.BEGINNER, profiles.current().experience(), "Said once, known everywhere.");
    }

    @Test void whatTheProgramKnowsIsNotAsked() {
        profiles.change(profile -> profile.withProducts(Set.of(TraderProfile.Product.WARRANT, TraderProfile.Product.CERTIFICATE)));
        Schooling school = school();
        assertEquals(List.of(goal), school.firstQuestions());
        assertEquals(1, school.answer(products), "The closest answer counts.");
        assertEquals("derivate", school.courses().get(0).id());
        AtomicInteger told = new AtomicInteger();
        school.listen(told::incrementAndGet);
        profiles.change(profile -> profile.withProducts(Set.of(TraderProfile.Product.SHARE)).withExperience(TraderProfile.Experience.EXPERT));
        assertEquals("chart", school.courses().get(0).id(), "The way follows what the user says elsewhere.");
        assertEquals(1, told.get());
    }

    @Test void passingOverTheQuestionsKeepsTheTeachingOrder() {
        Schooling school = school();
        school.answered(Map.of());
        assertEquals(List.of(), school.firstQuestions());
        assertEquals(first, school.next().orElseThrow());
    }

    @Test void aLessonLeftHalfWayComesFirstUntilItIsFinished() {
        Schooling school = school();
        school.broken(trend);
        assertEquals(trend, school.next().orElseThrow());
        school.finished(trend);
        assertEquals(first, school.next().orElseThrow());
        school.broken(trend);
        assertEquals(first, school.next().orElseThrow(), "Leaving a repeated lesson does not make it unfinished.");
    }

    @Test void afterALessonItsOwnRecommendationGoesFirst() {
        Schooling school = school();
        assertEquals(trend, school.after(candles).orElseThrow());
        school.known(trend, true);
        assertEquals(first, school.after(candles).orElseThrow());
    }

    @Test void whatTheUserHasDoneAloneIsKnown() {
        Schooling school = school();
        school.did(CHART_OPEN);
        assertEquals(Schooling.Standing.OPEN, school.standing(first), "An open window proves nothing.");
        school.did(new Goal.Watched());
        assertEquals(Schooling.Standing.KNOWN, school.standing(first));
        assertEquals(Schooling.Standing.OPEN, school.standing(warrant), "Its only task is to open a window.");
        assertEquals(candles, school.next().orElseThrow());
    }

    @Test void questionsComeBackAfterAFewDays() {
        Schooling school = school();
        for (Lesson lesson : List.of(candles, trend)) {
            lesson.questions().forEach(question -> school.answered(lesson, question, true));
            school.finished(lesson);
        }
        assertEquals(List.of(), school.refresher());
        time.pass(Duration.ofDays(3));
        List<Refresher.Card> round = school.refresher();
        assertEquals(3, round.size());
        assertEquals(Set.of("chart/kerzen", "chart/trend"), Set.of(round.get(0).lesson().id(), round.get(1).lesson().id()),
                "Different lessons go first.");
        for (Refresher.Card card : round) school.answered(card.lesson(), card.question(), !card.question().ask().equals("Was heißt grün?"));
        assertEquals(List.of(), school.refresher());
        time.pass(Duration.ofDays(3));
        assertEquals(List.of(), school.refresher(), "One due question waits for others.");
        time.pass(Duration.ofDays(2));
        assertEquals(List.of("Was heißt grün?"), school.refresher().stream().map(card -> card.question().ask()).limit(1).toList());
    }

    @Test void anOfferIsMadeOnceAndOnlyWhenWanted() {
        Schooling school = school();
        assertTrue(school.offer("warrants"));
        assertFalse(school.offer("warrants"));
        school.allowOffers(false);
        assertFalse(school.offer("first-loss"));
        school.allowOffers(true);
        assertTrue(school.offer("first-loss"), "Switched off is not the same as made.");
    }

    @Test void everythingIsKeptAndTold() {
        Schooling school = school();
        AtomicInteger told = new AtomicInteger();
        school.listen(told::incrementAndGet);
        school.finished(first);
        school.known(trend, true);
        school.known(trend, true);
        assertEquals(2, told.get(), "Nothing new, nothing told.");
        Schooling later = school();
        assertEquals(Schooling.Standing.DONE, later.standing(first));
        assertEquals(Schooling.Standing.KNOWN, later.standing(trend));
    }

    private Schooling school() {
        SchoolContent content = new SchoolContent(List.of(new Course("programm", "Programm", "Für alle.", List.of(first.id())),
                new Course("chart", "Chart", "Für alle.", List.of(candles.id(), trend.id())),
                new Course("derivate", "Derivate", "Für alle.", List.of(warrant.id()))),
                List.of(first, candles, trend, warrant), List.of(), List.of(), List.of(), Set.of(),
                List.of(experience, products, goal));
        return new Schooling(content, memory, profiles, time);
    }

    private static Lesson lesson(String id, List<String> needs, List<String> next, LessonStep... steps) {
        return new Lesson(id, id, 3, "handel", needs, "Es geht los.", List.of(steps), "Merk es dir.", next, List.of(), List.of(), LocalDate.of(2026, 12, 30));
    }

    private static LessonStep question(String ask) {
        return new LessonStep.Question(ask, List.of("Dies", "Das"), 0, List.of("Darum."));
    }

    private static LessonStep task(Goal goal) {
        return new LessonStep.Task("Mach es selbst.", goal, "So geht es.", List.of());
    }

    private static final class Time extends Clock {
        private Instant now;

        private Time(Instant now) {
            this.now = now;
        }

        private void pass(Duration duration) {
            now = now.plus(duration);
        }

        @Override public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override public Instant instant() {
            return now;
        }
    }
}
