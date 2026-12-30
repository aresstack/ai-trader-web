package com.aresstack.aitrader.application.replay;

import com.aresstack.aitrader.domain.replay.Courses;
import com.aresstack.aitrader.domain.replay.ReplayBar;
import com.aresstack.aitrader.domain.replay.ReplayCosts;
import com.aresstack.aitrader.domain.replay.ReplayCourse;
import com.aresstack.aitrader.domain.replay.ReplayExercise;
import com.aresstack.aitrader.domain.replay.ReplaySession;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoundMakerTest {
    private static final ReplayLibrary EMPTY = new ReplayLibrary() {
        @Override public List<Entry> entries() {
            return List.of();
        }

        @Override public Optional<ReplayCourse> course(Entry entry) {
            return Optional.empty();
        }
    };

    private final InventedCourses invented = new InventedCourses(Courses.cast(30));

    private RoundMaker maker(ReplayLibrary stored, long seed) {
        return new RoundMaker(stored, invented, CaseFinder.basic(), new Random(seed));
    }

    @Test void everyExerciseGetsTenCasesOfTenCompanies() {
        RoundMaker maker = maker(EMPTY, 1);
        for (ReplayExercise exercise : maker.exercises()) {
            RoundMaker.Round round = maker.draw(exercise, 10, Set.of());
            assertEquals(10, round.cases().size(), exercise.id());
            assertEquals(10, round.cases().stream().map(drawn -> drawn.given().course().id()).distinct().count(), exercise.id());
            assertTrue(round.experience().invented());
            assertTrue(round.experience().found() > 60, exercise.id() + " " + round.experience());
            assertTrue(round.experience().share() > 0.35 && round.experience().share() < 0.75, exercise.id() + " " + round.experience());
        }
    }

    @Test void goodAndBadEndingsAreAsFrequentAsTheyReallyWere() {
        double share = 0, rounds = 0, drawn = 0;
        for (int seed = 0; seed < 12; seed++) {
            RoundMaker.Round round = maker(EMPTY, seed).draw(ReplayExercise.FALLING_KNIFE, 10, Set.of());
            share += round.experience().share();
            double well = round.cases().stream().filter(each -> each.given().wentWell()).count() / 10.0;
            assertEquals(round.experience().share(), well, 0.101);
            drawn += well;
            rounds++;
        }
        assertEquals(share / rounds, drawn / rounds, 0.05);
    }

    @Test void aCaseTheUserKnowsDoesNotComeAgain() {
        RoundMaker maker = maker(EMPTY, 3);
        Set<String> played = new HashSet<>();
        for (int round = 0; round < 6; round++) {
            for (RoundMaker.Drawn drawn : maker.draw(ReplayExercise.STOP, 10, played).cases()) assertTrue(played.add(drawn.given().key()));
        }
        assertEquals(60, played.size());
    }

    @Test void ownPricesComeFirstWhenThereAreEnoughOfThem() {
        InventedCourses other = new InventedCourses(Courses.cast(30));
        ReplayLibrary stored = new ReplayLibrary() {
            @Override public List<Entry> entries() {
                return other.entries();
            }

            @Override public Optional<ReplayCourse> course(Entry entry) {
                return other.course(entry).map(course -> new ReplayCourse(course.id(), course.name(), "Xetra", false, course.bars()));
            }
        };
        RoundMaker.Round round = maker(stored, 4).draw(ReplayExercise.BREAKOUT, 10, Set.of());
        assertFalse(round.experience().invented());
        assertTrue(round.cases().stream().noneMatch(drawn -> drawn.given().course().invented()));

        ReplayLibrary few = new ReplayLibrary() {
            @Override public List<Entry> entries() {
                return other.entries().subList(0, 5);
            }

            @Override public Optional<ReplayCourse> course(Entry entry) {
                return stored.course(entry);
            }
        };
        assertTrue(maker(few, 4).draw(ReplayExercise.BREAKOUT, 10, Set.of()).experience().invented());
    }

    @Test void theOtherSharesTellWhatTheMarketDid() {
        RoundMaker.Round round = maker(EMPTY, 5).draw(ReplayExercise.FALLING_KNIFE, 10, Set.of());
        assertTrue(round.cases().stream().allMatch(drawn -> drawn.market() != null && drawn.market().shares() == 29));
    }

    @Test void aSplitNobodyCorrectedIsNoFall() {
        List<ReplayBar> bars = new ArrayList<>();
        for (int i = 0; i < 260; i++) {
            double price = i < 180 ? 100 : 50.5;
            bars.add(new ReplayBar(Courses.FIRST.plusDays(i), price, price + 1, price - 1, price, 1_000));
        }
        ReplayCourse course = new ReplayCourse("DEMO", "Demo", "", false, bars);
        for (CaseFinder finder : CaseFinder.basic()) {
            for (int seed = 0; seed < 5; seed++) {
                assertTrue(finder.find(course, new Random(seed)).stream().noneMatch(found -> found.end() >= 180), finder.exercise().id());
            }
        }
    }

    @Test void theInventedCoursesAreAlwaysTheSameAndLookLikeShares() {
        InventedCourses again = new InventedCourses(Courses.cast(30));
        for (ReplayLibrary.Entry entry : invented.entries()) {
            ReplayCourse course = invented.course(entry).orElseThrow();
            assertEquals(course.bars(), again.course(entry).orElseThrow().bars());
            assertEquals(1_600, course.size());
            assertFalse(course.happenings().isEmpty());
            double squares = 0;
            for (int i = 1; i < course.size(); i++) {
                double move = Math.log(course.bar(i).close() / course.bar(i - 1).close());
                squares += move * move;
                assertTrue(Math.abs(move) < 0.45, entry.name() + " " + course.bar(i));
            }
            double usual = Math.sqrt(squares / course.size());
            assertTrue(usual > 0.012 && usual < 0.04, entry.name() + " " + usual);
        }
        assertEquals(30, invented.entries().stream().map(ReplayLibrary.Entry::id).collect(Collectors.toSet()).size());
    }

    @Test void everyCaseCanBePlayedAndEndsWithTwoSentences() {
        Random random = new Random(9);
        RoundMaker maker = maker(EMPTY, 9);
        for (ReplayExercise exercise : maker.exercises()) {
            for (int round = 0; round < 6; round++) {
                for (RoundMaker.Drawn drawn : maker.draw(exercise, 10, Set.of()).cases()) {
                    ReplaySession session = new ReplaySession(drawn.given(), ReplayCosts.USUAL, drawn.market());
                    while (!session.over()) {
                        switch (random.nextInt(12)) {
                            case 0 -> session.buy();
                            case 1 -> session.skip();
                            case 2 -> session.sell();
                            case 3 -> session.moveStop(90 + random.nextInt(15));
                            case 4 -> session.moveTarget(100 + random.nextInt(25));
                            case 5 -> {
                                if (!drawn.given().choices().isEmpty()) session.answer(drawn.given().choices().get(random.nextInt(3)).id());
                            }
                            default -> session.next();
                        }
                    }
                    List<String> remarks = session.reveal().remarks();
                    assertEquals(2, remarks.size());
                    for (String remark : remarks) {
                        assertTrue(remark.endsWith("."), remark);
                        assertFalse(remark.contains("NaN") || remark.contains("Infinity") || remark.contains("um 0,0 %") || remark.contains("nur 0,0 %"), exercise.id() + ": " + remark);
                    }
                    double chance = session.reveal().result().chanceRight();
                    assertTrue(chance >= 0 && chance <= 1);
                }
            }
        }
    }
}
