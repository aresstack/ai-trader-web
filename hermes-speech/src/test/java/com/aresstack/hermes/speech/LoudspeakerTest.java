package com.aresstack.hermes.speech;

import org.junit.jupiter.api.Test;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.ByteArrayInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LoudspeakerTest {
    @Test
    void theCueIsAValidShortWav() throws Exception {
        byte[] wav = Loudspeaker.tone(880, 140);

        try (AudioInputStream audio = AudioSystem.getAudioInputStream(new ByteArrayInputStream(wav))) {
            AudioFormat format = audio.getFormat();
            assertEquals(22050f, format.getSampleRate());
            assertEquals(1, format.getChannels());
            assertEquals(16, format.getSampleSizeInBits());
            assertEquals(22050 * 140 / 1000, audio.getFrameLength());
        }
    }

    private static byte[] wavOf(short... samples) {
        byte[] wav = new byte[44 + samples.length * 2];
        for (int i = 0; i < samples.length; i++) {
            wav[44 + 2 * i] = (byte) samples[i];
            wav[45 + 2 * i] = (byte) (samples[i] >> 8);
        }
        return wav;
    }

    private static short sample(byte[] wav, int index) {
        return (short) ((wav[44 + 2 * index] & 0xff) | (wav[45 + 2 * index] << 8));
    }

    private static double level(byte[] wav) {
        double energy = 0;
        int samples = (wav.length - 44) / 2;
        for (int i = 0; i < samples; i++) energy += Math.pow(sample(wav, i) / 32768.0, 2);
        return Math.sqrt(energy / samples);
    }

    /** Speech-like: mostly quiet, a few short peaks eight times as high. */
    private static byte[] quietSpeech() {
        short[] samples = new short[4000];
        for (int i = 0; i < samples.length; i++) {
            double wave = Math.sin(i * 0.3) * 800;
            samples[i] = (short) (i % 200 < 4 ? wave * 8 : wave);
        }
        return wavOf(samples);
    }

    @Test
    void raisesAQuietVoiceToTheLevelOfSpeechOnTheRadio() {
        byte[] quiet = quietSpeech();

        byte[] loud = Loudspeaker.loud(quiet);

        assertTrue(level(quiet) < 0.03, "before " + level(quiet));
        // A little below the target, because the rounded peaks give some of the level back.
        assertTrue(level(loud) > 0.18 && level(loud) <= Loudspeaker.TARGET_LEVEL, "after " + level(loud));
    }

    @Test
    void roundsPeaksOffInsteadOfCuttingThem() {
        byte[] loud = Loudspeaker.loud(quietSpeech());

        int highest = 0;
        for (int i = 0; i < 4000; i++) highest = Math.max(highest, Math.abs(sample(loud, i)));
        assertTrue(highest > 30000, "peaks are near full scale: " + highest);
        assertTrue(highest < 32767, "and never at it: " + highest);
        assertEquals(0.25, Loudspeaker.soft(0.25), 1e-9);
        assertEquals(-0.5, Loudspeaker.soft(-0.5), 1e-9);
        assertTrue(Loudspeaker.soft(3.0) < 1.0 && Loudspeaker.soft(3.0) > 0.99);
        assertTrue(Loudspeaker.soft(0.9) > Loudspeaker.soft(0.8));
    }

    @Test
    void leavesAVoiceThatIsLoudEnoughUntouched() {
        short[] samples = new short[1000];
        for (int i = 0; i < samples.length; i++) samples[i] = (short) (Math.sin(i * 0.3) * 14000);
        byte[] wav = wavOf(samples);

        assertSame(wav, Loudspeaker.loud(wav));
    }

    @Test
    void doesNotTurnNearSilenceIntoNoise() {
        byte[] loud = Loudspeaker.loud(wavOf((short) 20, (short) -30));

        assertEquals(400, sample(loud, 0));
        assertEquals(-600, sample(loud, 1));
    }

    @Test
    void theCueStartsAndEndsSilentlySoItDoesNotClick() {
        byte[] wav = Loudspeaker.tone(880, 140);

        assertEquals(0, wav[44]);
        assertEquals(0, wav[45]);
        int last = (short) ((wav[wav.length - 2] & 0xff) | (wav[wav.length - 1] << 8));
        assertTrue(Math.abs(last) < 900, "last sample " + last);
    }

    @Test
    void aSoundKnowsHowLongItPlays() {
        assertEquals(140, Loudspeaker.millis(Loudspeaker.tone(880, 140)));
        assertEquals(-1, Loudspeaker.millis(new byte[10]));
    }

    @Test
    void theChosenDeviceIsFoundByItsNameAlthoughWindowsCutsItTo31Letters() {
        java.util.List<String> names = java.util.List.of("Steam Streaming Speakers (Steam",
                "Lautsprecher (Sound Blaster AE-", "Lautsprecher", "");

        assertEquals(1, Loudspeaker.indexOf(names, "Lautsprecher (Sound Blaster AE-7)"));
        assertEquals(0, Loudspeaker.indexOf(names, "Steam Streaming Speakers (Steam Streaming Speakers)"));
        assertEquals(2, Loudspeaker.indexOf(names, "Lautsprecher (Realtek Audio)"));
        assertEquals(-1, Loudspeaker.indexOf(names, "Kopfhörer (USB)"));
    }
}
