package demo.ui.fx.sound;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.prefs.Preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The device the application plays on is chosen by name, remembered, and falls back while it is not there. */
class SoundDeviceTest {
    @Test void remembersTheChoiceAndSaysWhenTheDeviceIsGone() throws Exception {
        Preferences store = Preferences.userRoot().node("aitrader-test-device-" + System.nanoTime());
        try {
            List<String> present = new ArrayList<>(List.of("Lautsprecher (Sound Blaster AE-7)", "Lautsprecher (Steam Streaming Speakers)"));
            SoundDevice device = new SoundDevice(store, () -> present);
            assertEquals("", device.chosen(), "the default device at first");
            assertFalse(device.missing());

            int[] told = {0};
            device.onChange(() -> told[0]++);
            device.choose("Lautsprecher (Sound Blaster AE-7)");
            device.choose("Lautsprecher (Sound Blaster AE-7)");
            assertEquals(1, told[0], "players are told once");
            assertEquals("Lautsprecher (Sound Blaster AE-7)", new SoundDevice(store, () -> present).chosen(), "remembered");

            present.remove(0);
            assertTrue(device.missing(), "unplugged: the default device plays and the setting says so");
            device.choose(null);
            assertEquals("", device.chosen());
            assertFalse(device.missing());
        } finally {
            store.removeNode();
        }
    }

    @Test void findsWindowsDevicesByTheirCutOffNames() {
        List<String> cut = List.of("Lautsprecher (Sound Blaster AE-", "Lautsprecher (Steam Streaming S", "", "LS49AG95 (NVIDIA High Definitio");
        assertEquals(0, WaveOut.number("Lautsprecher (Sound Blaster AE-7)", cut));
        assertEquals(1, WaveOut.number("Lautsprecher (Steam Streaming Speakers)", cut));
        assertEquals(WaveOut.WAVE_MAPPER, WaveOut.number("", cut), "nothing chosen: the default device");
        assertEquals(WaveOut.WAVE_MAPPER, WaveOut.number("Kopfhörer", cut), "not there: the default device");
        assertEquals("Lautsprecher (Sound Blaster AE-7)", WaveOut.full("Lautsprecher (Sound Blaster AE-",
                List.of("Primärer Soundtreiber", "Lautsprecher (Sound Blaster AE-7)")));
        assertEquals("Kurz", WaveOut.full("Kurz", List.of("Anderes")));
    }
}
