package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import com.aresstack.aitrader.domain.ideas.IdeaDebate.Speech;
import demo.ui.fx.sound.VoiceActivity;

import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * Reads aloud what the advisors said, one after the other and each with its own voice. There is one reading at a time: the next one
 * ends it, and it never talks into a call or a dictation. JavaFX thread; the voice speaks on a thread of its own.
 */
final class DebateVoice {
    private static final String IN_CALL = "Während du mit einem Berater sprichst, wird nichts vorgelesen.";

    private static final class Reading {
        final String place;
        volatile boolean stopped;
        volatile AdvisorVoice.Speaking speaking;

        Reading(String place) {
            this.place = place;
        }

        void stop() {
            stopped = true;
            AdvisorVoice.Speaking begun = speaking;
            try {
                if (begun != null) begun.breakOff();
            } catch (RuntimeException gone) {
                // It had just ended.
            }
        }
    }

    private final Supplier<AdvisorVoice> mouth;
    private final VoiceActivity activity;
    private final Executor ui;
    private final Runnable changed;
    private Reading now;
    private String problem = "";

    /**
     * @param mouth   the advisors' voice
     * @param ui      runs something on the JavaFX thread
     * @param changed told there when a reading begins, ends or fails
     */
    DebateVoice(Supplier<AdvisorVoice> mouth, VoiceActivity activity, Executor ui, Runnable changed) {
        this.mouth = mouth;
        this.activity = activity;
        this.ui = ui;
        this.changed = changed;
    }

    /** Whether the reading that was begun at this place is still going on. */
    boolean reading(String place) {
        return now != null && now.place.equals(place);
    }

    /** Why nothing could be heard the last time, as a sentence; empty when all was well. */
    String problem() {
        return problem;
    }

    /** @param place where the user asked for it, so that the same place can end it */
    void read(String place, List<Speech> speeches) {
        silence();
        boolean busy = activity.conversing() || activity.listening();
        problem = busy ? IN_CALL : "";
        if (!busy && !speeches.isEmpty()) {
            Reading mine = new Reading(place);
            now = mine;
            Thread line = new Thread(() -> speak(mine, speeches), "Abwägung vorlesen");
            line.setDaemon(true);
            line.start();
        }
        changed.run();
    }

    /** Reads it when the voice is at hand and nobody else is speaking; else it stays quiet, since nobody asked for it. */
    void readUnasked(String place, List<Speech> speeches) {
        if (speeches.isEmpty()) return;
        Thread look = new Thread(() -> {
            try {
                AdvisorVoice voice = mouth.get();
                if (voice == null || !voice.readyToSpeak()) return;
            } catch (RuntimeException | LinkageError none) {
                return;
            }
            ui.execute(() -> {
                if (now == null && !activity.speaking() && !activity.conversing() && !activity.listening()) read(place, speeches);
            });
        }, "Stimme bereit?");
        look.setDaemon(true);
        look.start();
    }

    /** Falls silent at once. */
    void stop() {
        if (now == null && problem.isEmpty()) return;
        silence();
        problem = "";
        changed.run();
    }

    private void silence() {
        Reading before = now;
        now = null;
        if (before != null) before.stop();
    }

    private void speak(Reading mine, List<Speech> speeches) {
        String failure = "";
        try {
            for (Speech speech : speeches) {
                if (mine.stopped) return;
                AdvisorVoice.Speaking begun = mouth.get().speak(voice(speech.advisor()));
                mine.speaking = begun;
                if (mine.stopped) {
                    begun.breakOff();
                    return;
                }
                begun.say(speech.text());
                begun.finish();
            }
        } catch (RuntimeException | LinkageError silent) {
            failure = silent.getMessage() == null || silent.getMessage().isBlank() ? "Das Vorlesen ist fehlgeschlagen." : silent.getMessage();
        }
        String why = failure;
        ui.execute(() -> {
            if (now != mine) return;
            now = null;
            problem = why;
            changed.run();
        });
    }

    private static String voice(String advisor) {
        return Advisor.staff().stream().filter(one -> one.id().equals(advisor)).findFirst().map(Advisor::voice).orElse("");
    }
}
