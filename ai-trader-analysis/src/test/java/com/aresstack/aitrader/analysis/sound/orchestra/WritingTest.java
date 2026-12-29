package com.aresstack.aitrader.analysis.sound.orchestra;

import com.aresstack.aitrader.analysis.sound.Tonality;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WritingTest {
    private static List<Integer> pitches(Sentence sentence, Track track, int at) {
        return sentence.tones().stream().filter(tone -> tone.track() == track && tone.at() == at).map(Tone::pitch).sorted().toList();
    }

    @Test void theLevelsWalkFromLongToShortFromLowToHighWithTheThirdOfEachDirection() {
        Levels levels = new Levels(List.of(new Levels.Level(Levels.Span.YEARS, Direction.UP),
                new Levels.Level(Levels.Span.MONTHS, Direction.UP), new Levels.Level(Levels.Span.WEEKS, Direction.DOWN),
                new Levels.Level(Levels.Span.NOW, Direction.NONE)), null);
        Sentence sentence = Writing.levels(levels);
        assertEquals(List.of(36, 43, 52), pitches(sentence, Track.LEVELS, 0), "years rise: major, low");
        assertEquals(List.of(48, 55, 64), pitches(sentence, Track.LEVELS, 950));
        assertEquals(List.of(55, 60, 63), pitches(sentence, Track.LEVELS, 1900), "weeks fall: minor");
        assertEquals(List.of(60, 67, 72), pitches(sentence, Track.LEVELS, 2850), "now has no direction: no third");
        assertFalse(sentence.uses(Track.WITNESS));
        assertEquals(Writing.levels(levels), sentence, "the same situation is the same sentence");
    }

    @Test void indicatorsAgainstALevelAnswerOnceAtTheEndInTheirOwnDirection() {
        Levels levels = new Levels(List.of(new Levels.Level(Levels.Span.YEARS, Direction.UP),
                new Levels.Level(Levels.Span.NOW, Direction.UP)), new Levels.Contradiction(Levels.Span.YEARS, Direction.DOWN));
        List<Tone> answer = Writing.levels(levels).tones().stream().filter(tone -> tone.track() == Track.WITNESS).toList();
        assertEquals(2, answer.size());
        assertTrue(answer.get(0).at() >= 2 * 950, "after the last member");
        assertTrue(answer.get(1).pitch() < answer.get(0).pitch(), "the witness points down");
    }

    @Test void theEndingSaysWhereThePriceStands() {
        Sentence home = Writing.ending(Home.State.HOME, Tonality.MAJOR, 72);
        assertEquals(List.of(48, 64, 67), pitches(home, Track.HOME, 0), "the home chord under the last note");
        assertEquals(List.of(48, 63, 67), pitches(Writing.ending(Home.State.HOME, Tonality.MINOR, 72), Track.HOME, 0));
        assertEquals(List.of(43, 50), pitches(Writing.ending(Home.State.AWAY, Tonality.MAJOR, 72), Track.HOME, 0), "an open fifth that does not rest");
        assertEquals(Writing.ending(Home.State.AWAY, Tonality.MAJOR, 72).tones(), Writing.ending(Home.State.OLD_GROUND, Tonality.MAJOR, 72).tones());
        assertTrue(Writing.ending(Home.State.FLOATING, Tonality.MAJOR, 72).tones().stream().allMatch(tone -> tone.pitch() > 72), "no bass");
        assertTrue(Writing.ending(Home.State.UNKNOWN, Tonality.MAJOR, 72).isEmpty());
        assertTrue(home.tones().stream().allMatch(tone -> tone.length() <= Voicing.LONGEST), "no sound stands");
    }

    @Test void theOvertureIsTheLongCourseInTimeLapse() {
        double[] rising = Courses.closes(Courses.candles(2000, 86_400, 0, Courses.rising(40, 0.0005)));
        Sentence overture = Writing.overture(rising, Tonality.MAJOR, 200);
        List<Tone> lead = overture.tones().stream().filter(tone -> tone.track() == Track.LEAD).toList();
        assertEquals(60, lead.getFirst().pitch(), "the first price is the reference");
        // A factor of e, 1.44 doublings: seven steps of the five-note scale, an octave and a third.
        assertEquals(76, lead.getLast().pitch());
        for (int i = 1; i < lead.size(); i++) assertTrue(lead.get(i).pitch() >= lead.get(i - 1).pitch(), "a steady rise only rises");
        assertTrue(lead.size() <= Writing.OVERTURE_POINTS + 1);
        Tone held = overture.tones().stream().filter(tone -> tone.track() == Track.HOME).findFirst().orElseThrow();
        assertEquals(Voicing.LONGEST, held.length(), "the rise has lasted for years: the last note is held longest");
        assertEquals(lead.getLast().pitch() - 12, held.pitch());

        // The same course, but turned down by a fifth two weeks ago: a young leg, a short last note.
        double[] turned = rising.clone();
        for (int i = 0; i < 10; i++) turned[1990 + i] = rising[1989] * Math.exp(-0.02 * (i + 1));
        assertTrue(Writing.legDays(turned) >= 10 && Writing.legDays(turned) < 21, "counted from the last high: " + Writing.legDays(turned));
        assertEquals(1000, Writing.overture(turned, Tonality.MAJOR, 200).tones().stream()
                .filter(tone -> tone.track() == Track.HOME).findFirst().orElseThrow().length());
        assertTrue(Writing.overture(new double[20], Tonality.MAJOR, 200).isEmpty(), "too short a history has no overture");
    }
}
