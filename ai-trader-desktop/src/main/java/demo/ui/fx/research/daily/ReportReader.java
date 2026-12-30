package demo.ui.fx.research.daily;

import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import com.aresstack.aitrader.application.advisors.AdvisorVoiceException;
import demo.ui.fx.sound.VoiceActivity;
import javafx.application.Platform;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Reads a report aloud, every part in the voice of its advisor. It can be stopped at any moment and goes on with the
 * sentence it was in; the place can be set while it speaks. Everything here belongs to the JavaFX thread; the voice works on
 * a thread of its own, because each of its calls may wait.
 */
final class ReportReader implements AutoCloseable {
    enum State { SILENT, READING, PAUSED }

    /** Follows the reading; told on the JavaFX thread. */
    interface Listener {
        /** The reading has reached this line, or its place was set there. */
        void at(int line);

        void state(State state);

        /** @param reason why nothing can be heard, for the user */
        void failed(String reason);
    }

    private static final Logger LOG = Logger.getLogger(ReportReader.class.getName());
    /** Whoever goes back later than this after a sentence began wants to hear that sentence again. */
    private static final long AGAIN = TimeUnit.MILLISECONDS.toNanos(2500);

    private final Supplier<AdvisorVoice> voice;
    private final Listener listener;
    private ReportScript script = new ReportScript(List.of());
    private State state = State.SILENT;
    private int line;
    private long reachedAt;
    private Run run;

    ReportReader(Supplier<AdvisorVoice> voice, Listener listener) {
        this.voice = voice;
        this.listener = listener;
    }

    State state() {
        return state;
    }

    int line() {
        return line;
    }

    ReportScript script() {
        return script;
    }

    /** Another report; what was being read falls silent. */
    void load(ReportScript next) {
        hush();
        script = next;
        line = 0;
        become(State.SILENT);
    }

    void play() {
        if (script.lines().isEmpty() || state == State.READING) return;
        if (state == State.SILENT) line = 0;
        begin();
    }

    /** Silent at once; {@link #play} goes on with the sentence that was cut off. */
    void pause() {
        if (state != State.READING) return;
        hush();
        become(State.PAUSED);
    }

    /** Sets the place. Reading goes on there at once; without it the next {@link #play} begins there. */
    void to(int wanted) {
        if (script.lines().isEmpty()) return;
        line = Math.max(0, Math.min(script.lines().size() - 1, wanted));
        reachedAt = System.nanoTime();
        if (state == State.READING) begin();
        else become(State.PAUSED);
        listener.at(line);
    }

    /** The sentence again, or the one before when it has only just begun. */
    void back() {
        to(state == State.READING && System.nanoTime() - reachedAt > AGAIN ? line : line - 1);
    }

    /** On to the next part; behind the last one the reading is over. */
    void forward() {
        int next = script.nextPart(line);
        if (next < script.lines().size()) to(next);
        else stop();
    }

    /** Silent, and the next time from the beginning. */
    void stop() {
        hush();
        line = 0;
        become(State.SILENT);
    }

    private void begin() {
        hush();
        run = new Run(script, line);
        reachedAt = System.nanoTime();
        become(State.READING);
        listener.at(line);
        Thread thread = new Thread(run, "Bericht vorlesen");
        thread.setDaemon(true);
        thread.start();
    }

    private void hush() {
        if (run == null) return;
        Run ended = run;
        run = null;
        ended.over = true;
        // Breaking off may wait for the voice, and nobody at the window should.
        Thread.ofVirtual().name("Bericht verstummt").start(ended::breakOff);
    }

    private void become(State next) {
        if (state == next) return;
        state = next;
        listener.state(next);
    }

    private void reached(Run by, int now) {
        if (by != run || now == line) return;
        line = now;
        reachedAt = System.nanoTime();
        listener.at(now);
    }

    private void ended(Run by, String failure) {
        if (by != run) return;
        run = null;
        if (failure == null) line = 0;
        become(failure == null ? State.SILENT : State.PAUSED);
        if (failure != null) listener.failed(failure);
    }

    @Override public void close() {
        hush();
    }

    /** One stretch of reading, until its end or until it is broken off. */
    private final class Run implements Runnable {
        private final ReportScript said;
        private final int from;
        private volatile boolean over;
        private AdvisorVoice.Speaking speaking;

        Run(ReportScript said, int from) {
            this.said = said;
            this.from = from;
        }

        @Override public void run() {
            // Held for the whole reading, so that the market's music does not come back between two voices.
            Runnable stepBack = VoiceActivity.get().beginSpeaking();
            try {
                for (int at = from; at < said.lines().size() && !over; at = said.sameVoice(at)) speak(at, said.sameVoice(at));
                Platform.runLater(() -> ended(this, null));
            } catch (AdvisorVoiceException silent) {
                Platform.runLater(() -> ended(this, silent.getMessage()));
            } catch (RuntimeException failure) {
                if (over) return;
                LOG.log(Level.WARNING, "Der Bericht konnte nicht vorgelesen werden.", failure);
                Platform.runLater(() -> ended(this, "Die Stimme antwortet nicht."));
            } finally {
                stepBack.run();
            }
        }

        private void speak(int first, int to) {
            int[] reached = {first};
            Platform.runLater(() -> reached(this, first));
            AdvisorVoice.Speaking now = voice.get().speak(said.lines().get(first).voice(), new AdvisorVoice.Sounding() {
                @Override public void begins(String sentence, AdvisorVoice.Sound sound) {
                    int found = said.spokenIn(sentence, reached[0], to);
                    if (over || found < 0) return;
                    reached[0] = found;
                    Platform.runLater(() -> reached(Run.this, found));
                }

                @Override public void ends() {
                }
            });
            synchronized (this) {
                speaking = now;
            }
            if (over) {
                now.breakOff();
                return;
            }
            for (int at = first; at < to && !over; at++) now.say(said.lines().get(at).spoken() + "\n");
            if (!over) now.finish();
        }

        private void breakOff() {
            AdvisorVoice.Speaking now;
            synchronized (this) {
                now = speaking;
            }
            if (now == null) return;
            try {
                now.breakOff();
            } catch (RuntimeException already) {
                LOG.log(Level.FINE, "Die Stimme war schon still.", already);
            }
        }
    }
}
