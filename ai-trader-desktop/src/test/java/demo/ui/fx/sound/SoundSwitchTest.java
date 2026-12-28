package demo.ui.fx.sound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.prefs.Preferences;

import org.junit.jupiter.api.Test;

class SoundSwitchTest {
    @Test
    void startsOnTellsItsSourcesAndRemembersTheChoice() throws Exception {
        Preferences store = Preferences.userRoot().node("aitrader-test-sound-" + System.nanoTime());
        try {
            SoundSwitch sound = new SoundSwitch(store);
            assertTrue(sound.on());
            List<Boolean> heard = new ArrayList<>();
            Runnable end = sound.onChange(heard::add);

            sound.toggle();
            sound.set(false);
            assertFalse(sound.on());
            assertEquals(List.of(false), heard);
            assertFalse(new SoundSwitch(store).on(), "remembered");

            sound.set(true);
            end.run();
            sound.set(false);
            assertEquals(List.of(false, true), heard);
        } finally {
            store.removeNode();
        }
    }
}
