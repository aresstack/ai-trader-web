package com.aresstack.aitrader.analysis.sound.orchestra;

import com.aresstack.aitrader.analysis.sound.LongTermCharacter;
import com.aresstack.aitrader.analysis.sound.Tonality;
import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WitnessesAndMannerTest {
    @Test void everyGroupOfIndicatorsHasOneVoiceWithItsOwnDirection() {
        List<Candle> rising = Courses.candles(120, 60, 1000, i -> 100 + 0.2 * i);
        Witnesses up = Witnesses.of(rising, rising.size());
        assertEquals(new Witnesses(Direction.UP, Direction.UP, Direction.UP), up);
        List<Candle> falling = Courses.candles(120, 60, 1000, i -> 200 - 0.2 * i);
        assertEquals(new Witnesses(Direction.DOWN, Direction.DOWN, Direction.DOWN), Witnesses.of(falling, falling.size()));
        List<Candle> silent = Courses.candles(120, 60, 0, i -> 100 + 0.01 * Math.sin(i));
        assertEquals(Direction.NONE, Witnesses.of(silent, silent.size()).volume(), "no volume, no word from it");
        assertEquals(Witnesses.SILENT, Witnesses.of(rising, 5), "too few candles say nothing");
    }

    @Test void theWitnessesAnswerOneAfterTheOtherTheTrendBelowTheMomentum() {
        List<Tone> both = new Witnesses(Direction.UP, Direction.DOWN, Direction.NONE).answer(Tonality.MAJOR).tones();
        assertEquals(4, both.size());
        assertTrue(both.get(1).pitch() > both.get(0).pitch(), "the trend points up");
        assertTrue(both.get(3).pitch() < both.get(2).pitch(), "the momentum points down");
        assertTrue(both.get(2).at() >= both.get(1).at() + both.get(1).length(), "one after the other");
        assertTrue(both.get(2).pitch() > both.get(1).pitch(), "the momentum lies higher");
        assertEquals(2, new Witnesses(Direction.NONE, Direction.UP, Direction.NONE).answer(Tonality.MINOR).tones().size());
        assertTrue(Witnesses.SILENT.answer(Tonality.MAJOR).isEmpty(), "who has nothing to say is silent");
    }

    @Test void theMannerIsNarrowInASqueezeAndWideWhenThePriceBreaksOutOfIt() {
        // Lively at first, then squeezed together, then a jump out of the squeeze.
        double[] closes = new double[150];
        for (int i = 0; i < 150; i++) closes[i] = 100 + (i < 110 ? 2.0 : 0.1) * Math.sin(i * 0.8);
        assertEquals(Manner.NARROW, Manner.of(closes));
        double[] lively = new double[150];
        for (int i = 0; i < 150; i++) lively[i] = 100 + 2 * Math.sin(i * 0.8);
        assertEquals(Manner.USUAL, Manner.of(lively));
        double[] broken = closes.clone();
        broken[149] = 102;
        assertEquals(Manner.WIDE, Manner.of(broken));
        assertEquals(Manner.USUAL, Manner.of(new double[30]), "too few closes: as usual");
    }

    @Test void everyCourseFormHasItsColourAndNoneSharesAProgramExceptValleyAndDecay() {
        Set<Integer> programs = new HashSet<>();
        for (LongTermCharacter.Kind kind : LongTermCharacter.Kind.values()) programs.add(LeadInstrument.of(kind).program());
        assertEquals(5, programs.size(), "six forms, five colours");
        assertEquals(LeadInstrument.of(LongTermCharacter.Kind.DECAY), LeadInstrument.of(LongTermCharacter.Kind.RECOVERY));
        assertNotEquals(LeadInstrument.of(LongTermCharacter.Kind.STEADY_RISE), LeadInstrument.of(LongTermCharacter.Kind.PENDULUM));
        assertEquals(LeadInstrument.ELECTRIC_PIANO, LeadInstrument.of(LongTermCharacter.Kind.NEUTRAL));
        assertTrue(LeadInstrument.of(LongTermCharacter.Kind.DECAY).sustained(), "a horn has to be let go");
        for (int program : List.of(Voicing.HOME_PROGRAM, Voicing.LEVELS_PROGRAM, Voicing.WITNESS_PROGRAM, Voicing.FORMATION_PROGRAM,
                Voicing.THRESHOLD_PROGRAM)) {
            assertTrue(programs.add(program), "no side role sounds like a lead: " + program);
        }
    }
}
