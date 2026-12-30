package com.aresstack.aitrader.application.replay;

import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.domain.replay.Courses;
import com.aresstack.aitrader.domain.replay.ReplayChoice;
import com.aresstack.aitrader.domain.replay.ReplayCosts;
import com.aresstack.aitrader.domain.replay.ReplayExercise;
import com.aresstack.aitrader.domain.replay.ReplayRecord;
import com.aresstack.aitrader.domain.replay.ReplaySnapshot;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplayDeskTest {
    private static final class Memory implements ReplayLog {
        private List<ReplayRecord> kept = List.of();

        @Override public List<ReplayRecord> load() {
            return kept;
        }

        @Override public void save(List<ReplayRecord> records) {
            kept = records;
        }
    }

    private final Memory memory = new Memory();
    private final InventedCourses invented = new InventedCourses(Courses.cast(20));

    private ReplayDesk desk() {
        return desk(Runnable::run);
    }

    private ReplayDesk desk(java.util.concurrent.Executor worker) {
        RoundMaker maker = new RoundMaker(invented, invented, CaseFinder.basic(), new Random(11));
        return new ReplayDesk(maker, memory, () -> ReplayCosts.USUAL, Clock.systemUTC(), worker, Runnable::run);
    }

    @Test void dealsTenCasesAndThenBeginsTheNextRound() {
        ReplayDesk desk = desk();
        AtomicInteger changes = new AtomicInteger();
        desk.listen(changes::incrementAndGet);
        desk.open(ReplayExercise.FALLING_KNIFE);
        for (int number = 1; number <= 10; number++) {
            assertEquals(number, desk.table().number());
            assertEquals(1, desk.table().round());
            desk.skip();
            assertTrue(desk.table().snapshot().over());
            assertEquals(number, desk.table().number());
            assertEquals(number, desk.table().played().size());
            if (number < 10) desk.next();
        }
        assertTrue(desk.table().roundOver());
        assertEquals(10, desk.latestRound(ReplayExercise.FALLING_KNIFE).size());
        desk.next();
        assertEquals(2, desk.table().round());
        assertEquals(1, desk.table().number());
        assertFalse(desk.table().roundOver());
        assertEquals(memory.kept, desk.table().before(), "the round before, to compare with");
        assertEquals(memory.kept, desk.latestRound(ReplayExercise.FALLING_KNIFE), "and still the latest with a result");
        assertEquals(10, memory.kept.size());
        assertEquals(10, memory.kept.stream().map(ReplayRecord::key).distinct().count());
        assertTrue(changes.get() > 20);
    }

    @Test void aCaseLeftInTheMiddleIsStillThere() {
        ReplayDesk desk = desk();
        desk.open(ReplayExercise.FALLING_KNIFE);
        desk.day();
        desk.day();
        ReplaySnapshot left = desk.table().snapshot();
        desk.next();
        assertEquals(left.bars(), desk.table().snapshot().bars(), "the next case only comes once this one is over");
        desk.open(null);
        assertNull(desk.table().exercise());
        assertTrue(desk.interrupted(ReplayExercise.FALLING_KNIFE));
        desk.open(ReplayExercise.STOP);
        assertFalse(desk.interrupted(ReplayExercise.BREAKOUT));
        desk.open(ReplayExercise.FALLING_KNIFE);
        assertEquals(left.bars(), desk.table().snapshot().bars());
    }

    @Test void whoComesBackAfterAResultGetsTheNextCase() {
        ReplayDesk desk = desk();
        desk.open(ReplayExercise.FALLING_KNIFE);
        desk.skip();
        ReplaySnapshot through = desk.table().snapshot();
        desk.open(null);
        desk.open(ReplayExercise.FALLING_KNIFE);
        assertFalse(desk.table().snapshot().over());
        assertNotEquals(through.bars(), desk.table().snapshot().bars());
        assertEquals(2, desk.table().number());
    }

    @Test void theResultsSurviveARestartAndTheRoundGoesOn() {
        ReplayDesk first = desk();
        first.open(ReplayExercise.BREAKOUT);
        for (int i = 0; i < 4; i++) {
            first.buy();
            first.sell();
            first.next();
        }
        first.close();
        ReplayDesk second = desk();
        second.open(ReplayExercise.BREAKOUT);
        assertEquals(4, second.table().played().size());
        assertEquals(5, second.table().number());
        assertEquals(4, second.balance().cases());
        second.forget();
        assertEquals(0, second.balance().cases());
        assertEquals(List.of(), memory.kept);
    }

    @Test void whileTheWorkerSearchesTheTableIsEmptyAndFillsByItself() {
        Deque<Runnable> waiting = new ArrayDeque<>();
        ReplayDesk desk = desk(waiting::add);
        desk.open(ReplayExercise.TREND);
        assertNull(desk.table().snapshot());
        assertFalse(desk.loaded());
        while (desk.table().snapshot() == null) waiting.remove().run();
        assertNotNull(desk.table().snapshot());
        assertEquals("", desk.table().problem());
    }

    @Test void withoutAnyCourseTheUserIsToldWhy() {
        ReplayLibrary nothing = new ReplayLibrary() {
            @Override public List<Entry> entries() {
                return List.of();
            }

            @Override public java.util.Optional<com.aresstack.aitrader.domain.replay.ReplayCourse> course(Entry entry) {
                return java.util.Optional.empty();
            }
        };
        ReplayDesk desk = new ReplayDesk(new RoundMaker(nothing, nothing, CaseFinder.basic(), new Random(1)), memory, () -> ReplayCosts.USUAL,
                Clock.systemUTC(), Runnable::run, Runnable::run);
        desk.open(ReplayExercise.STOP);
        assertNull(desk.table().snapshot());
        assertFalse(desk.table().problem().isEmpty());
    }

    @Test void anAdvisorSeesWhatTheUserSeesAndNothingElse() throws Exception {
        ReplayDesk desk = desk();
        DeskToolbox toolbox = new DeskToolbox();
        List<String> shown = new ArrayList<>();
        ReplayTools.register(toolbox, desk, Runnable::run, id -> {
            shown.add(id);
            desk.open(id == null ? null : ReplayExercise.of(id).orElseThrow());
        });
        String begun = call(toolbox, "replay_start", Map.of("exercise", "fallendes-messer"));
        assertEquals(List.of("fallendes-messer"), shown);
        assertTrue(begun.contains("noch nicht entschieden"), begun);
        for (int day = 0; day < 5; day++) {
            String seen = call(toolbox, "replay_state", Map.of());
            assertFalse(seen.contains("Erfundene Firma"), "the name");
            assertFalse(seen.matches("(?s).*\\b20(1\\d|2\\d)\\b.*"), "a date: " + seen);
            assertFalse(seen.contains("\n" + (day + 1) + ": "), "a candle that is still to come");
            assertTrue(seen.contains("\n" + day + ": "), "the candle of today");
            assertTrue(seen.contains("auch für dich"));
            desk.day();
        }
        desk.buy();
        desk.sell();
        String after = call(toolbox, "replay_state", Map.of());
        assertTrue(after.contains("Erfundene Firma") && after.contains("Ergebnis nach Gebühren") && after.contains("Bilanz über 1 Fall"), after);
        assertTrue(after.contains("ähnlichen Fällen stand der Kurs 40 Tage später"), after);
        assertTrue(call(toolbox, "replay_start", Map.of()).contains("Letzte Runde: "));
        assertThrows(Exception.class, () -> call(toolbox, "replay_start", Map.of("exercise", "gibt-es-nicht")));
        assertSame(null, desk.table().exercise());
    }

    @Test void anAdvisorReadsTheWarrantsButNotWhichOneFits() throws Exception {
        ReplayDesk desk = desk();
        DeskToolbox toolbox = new DeskToolbox();
        ReplayTools.register(toolbox, desk, Runnable::run, id -> desk.open(ReplayExercise.of(id).orElseThrow()));
        String asked = call(toolbox, "replay_start", Map.of("exercise", "schein-waehlen"));
        assertTrue(asked.contains("Welcher Schein passt?") && asked.contains("\nA: Basispreis ") && asked.contains("\nC: Basispreis "), asked);
        assertTrue(asked.contains("Mindestens dreimal so lang wie die geplante Haltedauer"), "the rules, to explain them: " + asked);
        assertFalse(asked.contains("gepasst hätte") || asked.contains("Stopp"), asked);
        assertFalse(asked.contains("NaN"), asked);
        desk.answer("a");
        String after = call(toolbox, "replay_state", Map.of());
        assertTrue(after.contains("Gewählt hat der Nutzer A, gepasst hätte ") && after.contains("hält alle Regeln ein"), after);
        assertTrue(after.contains("Gewählte Optionsscheine: ") && after.contains("stand der passende Schein am Ende besser da"), after);
        assertFalse(after.contains("NaN"), after);
        desk.open(ReplayExercise.FALLING_KNIFE);
        String trading = call(toolbox, "replay_state", Map.of());
        assertTrue(trading.contains("Dasselbe Geld in einem üblichen Optionsschein (Modellwert, Basispreis 100,0, 24 Wochen Restlaufzeit"), trading);
    }

    @Test void anAdvisorHearsWhatToPractiseAndWhichLessonFits() throws Exception {
        ReplayDesk desk = desk();
        DeskToolbox toolbox = new DeskToolbox();
        ReplayTools.register(toolbox, desk, Runnable::run, exercise -> { });
        desk.open(ReplayExercise.TREND);
        for (int i = 0; i < 10; i++) {
            desk.answer(ReplayChoice.UP.id());
            desk.next();
        }
        for (ReplayRecord record : memory.kept) {
            assertEquals(ReplayChoice.UP.id(), record.answer().given());
            assertEquals(record.result().right(), record.answer().correct());
            assertFalse(record.answer().label().isBlank());
        }
        String state = call(toolbox, "replay_state", Map.of());
        assertTrue(state.contains("\nSchwäche: "), state);
        assertTrue(state.contains(" Dazu passen die Übung „Trend oder Seitwärts?“ (replay_start mit trend-oder-seitwaerts) und die Lektion chart/trend (school_start)."), state);
    }

    private static String call(DeskToolbox toolbox, String name, Map<String, Object> arguments) throws Exception {
        return ((DeskToolResult.Text) toolbox.find(name).orElseThrow().handler().call(arguments)).text();
    }
}
