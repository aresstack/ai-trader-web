package demo.ui.fx.notify;

import com.aresstack.aitrader.analysis.sound.IndicatorSignal;
import com.aresstack.aitrader.application.notify.Notice;
import demo.ui.fx.header.BellSound;
import demo.ui.fx.sound.IndicatorSound;
import demo.ui.fx.sound.IndicatorSounds;
import demo.ui.fx.sound.SoundSwitch;
import demo.ui.fx.sound.VoiceActivity;

/**
 * The sound of a notice, made of the sounds the program has: an instrument that plays its three notes twice, so
 * that it is not mistaken for the signal of an indicator, rising when the price went up and falling when it went
 * down; or the bell of the clock. It follows the switch for all sounds and is silent while the microphone is open.
 */
public final class NoticeSound {
    /** Milliseconds from the first call to the second. */
    private static final int AGAIN = 650;

    private NoticeSound() {
    }

    /** Lets a sound be heard while it is chosen. */
    public static void sample(String sound) {
        play(sound, Notice.Move.UP);
    }

    /** @param sound see {@link NoticeSettings.Choice#sound()} */
    static void play(String sound, Notice.Move move) {
        if (!SoundSwitch.get().on() || VoiceActivity.get().listening()) return;
        if (NoticeSettings.BELL.equals(sound)) {
            BellSound.strike();
            return;
        }
        IndicatorSound.parse(sound).ifPresent(instrument -> {
            IndicatorSignal.Direction direction = move == Notice.Move.DOWN ? IndicatorSignal.Direction.DOWN : IndicatorSignal.Direction.UP;
            IndicatorSounds.get().play(instrument, direction);
            Thread second = new Thread(() -> {
                try {
                    Thread.sleep(AGAIN);
                    IndicatorSounds.get().play(instrument, direction);
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                }
            }, "notice-sound");
            second.setDaemon(true);
            second.start();
        });
    }
}
