package demo.ui.fx.sound;

import org.junit.jupiter.api.Test;

import javax.sound.midi.MidiSystem;
import javax.sound.midi.Synthesizer;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import java.lang.reflect.Method;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The synthesizer hands out its sound, so that the application can carry it to Windows' default device. */
class SynthOutTest {
    @Test void theSynthesizerHandsOutASoundingNoteWithTheStartOptionsOfTheApplication() throws Exception {
        Synthesizer synthesizer = MidiSystem.getSynthesizer();
        Method open = synthesizer.getClass().getMethod("openStream", AudioFormat.class, Map.class);
        try (AudioInputStream computed = (AudioInputStream) open.invoke(synthesizer,
                new AudioFormat(44_100f, 16, 2, true, false), null)) {
            synthesizer.getChannels()[0].noteOn(60, 100);
            byte[] second = new byte[44_100 * 4];
            int read = 0;
            while (read < second.length) {
                int part = computed.read(second, read, second.length - read);
                if (part <= 0) break;
                read += part;
            }
            assertEquals(second.length, read);
            assertTrue(SynthOut.peak(second, read) > 500, "a struck note is in the sound");
        } finally {
            synthesizer.close();
        }
    }

    @Test void findsTheLoudestSample() {
        assertEquals(0, SynthOut.peak(new byte[8], 8));
        assertEquals(258, SynthOut.peak(new byte[] {0, 0, 2, 1, (byte) 0xff, (byte) 0xff}, 6));
        assertEquals(32768, SynthOut.peak(new byte[] {0, (byte) 0x80}, 2));
    }
}
