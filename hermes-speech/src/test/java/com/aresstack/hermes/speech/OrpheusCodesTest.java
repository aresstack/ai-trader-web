package com.aresstack.hermes.speech;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class OrpheusCodesTest {
    /** The token Orpheus writes for a code at a position within a frame. */
    private static String token(int position, int code) {
        return "<custom_token_" + (code + 10 + position * 4096) + ">";
    }

    private static String frame(int... codes) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 7; i++) text.append(token(i, codes[i]));
        return text.toString();
    }

    @Test
    void thePromptNamesTheSpeakerBetweenTheModelsTurnMarks() {
        assertEquals("<|audio|>thomas: Guten Morgen.<|eot_id|><custom_token_4>",
                OrpheusCodes.prompt("thomas", " Guten Morgen. "));
    }

    @Test
    void tokensBecomeCodesFrameByFrameAndMarksAreLeftOut() {
        String written = "<custom_token_5><custom_token_1>" + frame(0, 1, 2, 3, 4, 5, 4095) + frame(7, 6, 5, 4, 3, 2, 1)
                + "<custom_token_2>";

        assertArrayEquals(new int[]{0, 1, 2, 3, 4, 5, 4095, 7, 6, 5, 4, 3, 2, 1}, OrpheusCodes.codes(written));
    }

    @Test
    void anUnfinishedFrameAtTheEndIsDropped() {
        String written = frame(1, 2, 3, 4, 5, 6, 7) + token(0, 9) + token(1, 9);

        assertArrayEquals(new int[]{1, 2, 3, 4, 5, 6, 7}, OrpheusCodes.codes(written));
        assertEquals(0, OrpheusCodes.codes("Ich kann nicht sprechen.").length);
    }

    @Test
    void aFramesSevenCodesGoToOneCoarseTwoMiddleAndFourFineOnes() {
        long[][] layers = OrpheusCodes.layers(new int[]{10, 11, 12, 13, 14, 15, 16, 20, 21, 22, 23, 24, 25, 26});

        assertArrayEquals(new long[]{10, 20}, layers[0]);
        assertArrayEquals(new long[]{11, 14, 21, 24}, layers[1]);
        assertArrayEquals(new long[]{12, 13, 15, 16, 22, 23, 25, 26}, layers[2]);
    }

    @Test
    void aSentenceGetsRoomForItsSpeechButNeverMoreThanTheModelsWindow() {
        assertEquals(250 + 9 * 20, OrpheusCodes.budget("x".repeat(20)));
        assertEquals(3800, OrpheusCodes.budget("x".repeat(400)));
    }

    @Test
    void samplesBecomeAMonoWavOfSixteenBits() {
        byte[] wav = Wav.encode(new float[]{0f, 1f, -1f, 2f}, 24_000);

        assertEquals(44 + 8, wav.length);
        assertEquals("RIFF", new String(wav, 0, 4, java.nio.charset.StandardCharsets.US_ASCII));
        assertEquals((byte) 0xff, wav[46]);
        assertEquals((byte) 0x7f, wav[47]);
        assertEquals((byte) 0x7f, wav[51], "louder than full scale is clipped");
    }
}
