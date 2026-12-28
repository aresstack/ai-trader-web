package demo.ui.fx.header;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

class HalfHourChimeTest {
    private static LocalDateTime at(int hour, int minute, int second) {
        return LocalDateTime.of(2026, 12, 28, hour, minute, second);
    }

    @Test
    void ringsOnceAtTheFullAndOnceAtTheHalfHour() {
        HalfHourChime chime = new HalfHourChime();
        assertFalse(chime.due(at(17, 29, 59)));
        assertTrue(chime.due(at(17, 30, 0)));
        assertFalse(chime.due(at(17, 30, 1)));
        assertFalse(chime.due(at(17, 31, 0)));
        assertTrue(chime.due(at(18, 0, 0)));
        assertFalse(chime.due(at(18, 0, 2)));
    }

    @Test
    void aSkippedSecondStillRingsButALateClockDoesNot() {
        HalfHourChime chime = new HalfHourChime();
        assertTrue(chime.due(at(9, 0, 3)));
        assertFalse(chime.due(at(9, 30, 40)));
    }

    @Test
    void ringsAgainAtTheSameTimeTheNextDay() {
        HalfHourChime chime = new HalfHourChime();
        assertTrue(chime.due(at(9, 0, 0)));
        assertTrue(chime.due(at(9, 0, 0).plusDays(1)));
    }

    @Test
    void theStrokeIsAudibleStartsSoftlyAndFadesOut() {
        byte[] bytes = BellSound.samples();
        assertEquals((int) (6 * BellSound.SAMPLE_RATE) * 2, bytes.length);
        assertEquals(0, sample(bytes, 0));
        assertEquals(0, sample(bytes, bytes.length / 2 - 1), 40);
        int loudest = 0;
        for (int i = 0; i < bytes.length / 2; i++) loudest = Math.max(loudest, Math.abs(sample(bytes, i)));
        assertTrue(loudest > 10_000 && loudest < 16_000, "peak " + loudest);
    }

    private static int sample(byte[] bytes, int index) {
        return (short) ((bytes[2 * index] & 0xff) | (bytes[2 * index + 1] << 8));
    }
}
