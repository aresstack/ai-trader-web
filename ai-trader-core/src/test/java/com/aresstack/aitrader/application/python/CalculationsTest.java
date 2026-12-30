package com.aresstack.aitrader.application.python;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CalculationsTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-30T08:15:00Z"), ZoneId.of("Europe/Berlin"));

    private final FakeRoom room = new FakeRoom();
    private final Memory store = new Memory();
    private final Calculations calculations = new Calculations(room, store, CLOCK, () -> PythonLook.LIGHT);

    private static final class Memory implements CalculationStore {
        final TreeMap<Integer, Calculation> kept = new TreeMap<>();

        @Override public List<Calculation> load() {
            return List.copyOf(kept.values());
        }

        @Override public void save(Calculation calculation) {
            kept.put(calculation.number(), calculation);
        }

        @Override public void delete(int number) {
            kept.remove(number);
        }
    }

    @Test void keepsWhatWasCalculatedAndNumbersOnAfterARestart() {
        assertEquals(1, calculations.run("Eins", "1", "").number());
        assertEquals(2, calculations.run("", "2", "Berater").number());
        assertEquals("Auswertung 2", calculations.list().get(0).title(), "newest first, never without a title");
        assertEquals(LocalDateTime.of(2026, 12, 30, 9, 15), room.last.now(), "the user's clock");
        assertEquals(PythonLook.LIGHT, room.last.look());
        Calculations restarted = new Calculations(room, store, CLOCK, () -> PythonLook.DARK);
        assertEquals(2, restarted.list().size());
        assertEquals(3, restarted.run("Drei", "3", "").number());
    }

    @Test void aFailedAttemptMakesRoomForTheNextOneOfItsAuthor() {
        room.answers.add(FakeRoom.failed("NameError: x"));
        assertEquals(1, calculations.run("Versuch", "x", "Berater").number());
        room.answers.add(FakeRoom.failed("NameError: y"));
        assertEquals(1, calculations.run("Versuch", "y", "Berater").number());
        assertEquals(1, calculations.run("Versuch", "1", "Berater").number());
        assertEquals(2, calculations.run("Weiter", "2", "Berater").number(), "what worked stays");
        room.answers.add(FakeRoom.failed("NameError: z"));
        assertEquals(3, calculations.run("Nutzer", "z", "").number());
        assertEquals(4, calculations.run("Berater", "3", "Berater").number(), "nobody overwrites the other's attempt");
    }

    @Test void runsAKeptScriptAgainInItsPlace() {
        calculations.run("Eins", "eins", "Berater");
        calculations.run("Zwei", "zwei", "");
        room.answers.add(FakeRoom.ok(new PythonReport.Text("neu")));
        Calculation again = calculations.again(1).orElseThrow();
        assertEquals("eins", room.last.code());
        assertEquals("Berater", again.by());
        assertEquals(1, again.report().parts().size());
        assertEquals(again, store.kept.get(1));
        assertEquals(List.of(2, 1), calculations.list().stream().map(Calculation::number).toList());
        assertTrue(calculations.again(7).isEmpty());
    }

    @Test void aReadyQuestionAskedAgainReplacesItsAnswer() {
        assertTrue(calculations.answered(ReadyQuestion.SETBACKS, "DE0007164600", "SAP SE").isEmpty());
        Calculation first = calculations.answer(ReadyQuestion.SETBACKS, "DE0007164600", "SAP SE", "");
        assertEquals("SAP SE: Wie tief fällt der Kurs, bevor er dreht?", first.title());
        assertEquals(ReadyQuestion.SETBACKS.script("DE0007164600", "SAP SE"), room.last.code());
        assertEquals(2, calculations.answer(ReadyQuestion.MOVES, "DE0007164600", "SAP SE", "").number());
        assertEquals(3, calculations.answer(ReadyQuestion.SETBACKS, "DE0008404005", "Allianz SE", "").number());
        room.answers.add(FakeRoom.ok(new PythonReport.Text("neu")));
        assertEquals(1, calculations.answer(ReadyQuestion.SETBACKS, "DE0007164600", "SAP SE", "Berater").number());
        assertEquals(3, calculations.list().size());
        assertEquals(1, calculations.answered(ReadyQuestion.SETBACKS, "DE0007164600", "SAP SE").orElseThrow().report().parts().size());
    }

    /** The user and an advisor ask at the same time: both results stay, and one question asked twice is answered in one place. */
    @Test void whoeverAsksAtTheSameTimeGetsANumberOfTheirOwn() throws Exception {
        List<Thread> askers = new ArrayList<>();
        for (int asker = 0; asker < 8; asker++) {
            String name = "Frager " + asker;
            askers.add(Thread.ofPlatform().start(() -> {
                for (int number = 0; number < 10; number++) calculations.run(name + ", " + number, "1", name);
                calculations.answer(ReadyQuestion.MOVES, "DE0007164600", "SAP SE", name);
            }));
        }
        for (Thread asker : askers) asker.join();
        assertEquals(81, calculations.list().size());
        assertEquals(calculations.list(), store.kept.descendingMap().values().stream().toList(), "on the disk as on the screen");
    }

    /** Whoever looks when the calculation has ended finds its result; in between there is no moment with neither. */
    @Test void theEndIsToldWithTheResult() {
        List<String> seen = new ArrayList<>();
        calculations.listen(() -> seen.add(calculations.running().isPresent() ? "läuft" : "fertig, " + calculations.list().size()));
        calculations.run("Eins", "1", "");
        assertEquals(List.of("läuft", "fertig, 1"), seen);
        room.during = () -> {
            throw new IllegalStateException("the room broke down");
        };
        assertThrows(IllegalStateException.class, () -> calculations.run("Zwei", "2", ""));
        assertEquals("fertig, 1", seen.getLast(), "also without a result nobody waits any longer");
    }

    @Test void saysWhatIsRunningAndTellsWhoListens() {
        List<String> seen = new ArrayList<>();
        Runnable listener = () -> seen.add(calculations.running().map(Calculations.Running::title).orElse("ruht"));
        calculations.listen(listener);
        room.during = calculations::stop;
        calculations.run("Lange Rechnung", "1", "");
        assertEquals(1, room.stopped);
        assertEquals("Lange Rechnung", seen.get(0));
        assertEquals("ruht", seen.get(seen.size() - 1));
        calculations.unlisten(listener);
        int before = seen.size();
        calculations.delete(1);
        assertEquals(before, seen.size());
        assertTrue(calculations.list().isEmpty());
        assertTrue(store.kept.isEmpty());
    }

    @Test void keepsTheLastHundredAndLivesWithAFailingStore() {
        for (int number = 1; number <= Calculations.KEPT + 3; number++) calculations.run("Nr. " + number, "1", "");
        assertEquals(Calculations.KEPT, calculations.list().size());
        assertEquals(4, store.kept.firstKey());

        CalculationStore broken = new CalculationStore() {
            @Override public List<Calculation> load() {
                throw new IllegalStateException("disk");
            }

            @Override public void save(Calculation calculation) {
                throw new IllegalStateException("disk");
            }

            @Override public void delete(int number) {
                throw new IllegalStateException("disk");
            }
        };
        Calculations unlucky = new Calculations(room, broken, CLOCK, () -> PythonLook.DARK);
        assertEquals(1, unlucky.run("Eins", "1", "").number());
        assertEquals(1, unlucky.list().size());
        assertFalse(room.closed);
        unlucky.close();
        assertTrue(room.closed);
    }
}
