package demo.ui.fx.notify;

import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import com.aresstack.aitrader.application.advisors.AdvisorVoiceException;
import demo.ui.fx.sound.SoundSwitch;
import demo.ui.fx.sound.VoiceActivity;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.function.Supplier;

/**
 * Lets an advisor say aloud what happened. One sentence after the other, never into a conversation: it waits until
 * the advisors and the microphone are silent, and what then is too old is left out, because the card still stands
 * there. It follows the switch for all sounds, and it never fetches a voice: on a computer without one the
 * announcement stays away.
 */
final class NoticeVoice implements AutoCloseable {
    private static final System.Logger LOG = System.getLogger(NoticeVoice.class.getName());
    /** More than this many at once nobody wants to hear one after the other. */
    private static final int WAITING = 3;
    /** Waits so long for a conversation to end; milliseconds. */
    private static final long PATIENCE = 40_000;

    private record Words(String voice, String text, long since) {
    }

    private final Supplier<AdvisorVoice> mouth;
    private final SoundSwitch sound;
    private final VoiceActivity activity;
    private final BlockingQueue<Words> waiting = new ArrayBlockingQueue<>(WAITING);
    private final Runnable following;
    private volatile AdvisorVoice.Speaking speaking;
    private volatile boolean closed;
    private Thread thread;

    /** @param mouth the advisors' voice */
    NoticeVoice(Supplier<AdvisorVoice> mouth, SoundSwitch sound, VoiceActivity activity) {
        this.mouth = mouth;
        this.sound = sound;
        this.activity = activity;
        following = sound.onChange(on -> {
            if (!on) hush();
        });
    }

    /** Says it as soon as nobody else speaks; returns at once. */
    void say(String voice, String text) {
        if (closed || text == null || text.isBlank() || !sound.on()) return;
        if (!waiting.offer(new Words(voice, text, System.nanoTime()))) return;
        synchronized (this) {
            if (thread != null) return;
            thread = new Thread(this::run, "notice-voice");
            thread.setDaemon(true);
            thread.start();
        }
    }

    /** Falls silent at once and forgets what was still to be said. */
    void hush() {
        waiting.clear();
        AdvisorVoice.Speaking now = speaking;
        if (now == null) return;
        try {
            now.breakOff();
        } catch (RuntimeException gone) {
            // It had just ended.
        }
    }

    @Override public void close() {
        closed = true;
        following.run();
        hush();
        Thread running;
        synchronized (this) {
            running = thread;
        }
        if (running != null) running.interrupt();
    }

    private void run() {
        try {
            while (!closed) {
                Words next = waiting.take();
                if (!quiet(next)) continue;
                speak(next);
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }

    /** Waits until nobody speaks or listens; false when that took too long or sounds were switched off. */
    private boolean quiet(Words words) throws InterruptedException {
        while (sound.on() && !closed) {
            if (!activity.speaking() && !activity.listening() && !activity.conversing()) return true;
            if ((System.nanoTime() - words.since()) / 1_000_000 > PATIENCE) return false;
            Thread.sleep(250);
        }
        return false;
    }

    private void speak(Words words) {
        try {
            AdvisorVoice voice = mouth.get();
            if (voice == null || !voice.readyToSpeak()) return;
            AdvisorVoice.Speaking begun = voice.speak(words.voice());
            speaking = begun;
            begun.say(words.text());
            begun.finish();
        } catch (AdvisorVoiceException silent) {
            LOG.log(System.Logger.Level.INFO, "Announcement stays away: {0}", silent.getMessage());
        } catch (RuntimeException | LinkageError failure) {
            LOG.log(System.Logger.Level.WARNING, "Announcement failed", failure);
        } finally {
            speaking = null;
        }
    }
}
