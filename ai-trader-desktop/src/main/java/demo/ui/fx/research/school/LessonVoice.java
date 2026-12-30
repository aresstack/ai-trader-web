package demo.ui.fx.research.school;

import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import demo.ui.fx.present.Narrator;
import demo.ui.fx.sound.VoiceActivity;

import java.util.function.Supplier;

/**
 * The one voice of a lesson: whatever it says next, a sentence, a hint or the reason for an answer, silences what it said
 * before. Switched off it leaves the time to read.
 */
final class LessonVoice implements Narrator {
    private final Narrator quiet;
    private final Narrator loud;
    private boolean on;
    private Spoken last;

    /**
     * @param quiet how long a text stands that nobody speaks
     * @param whose the advisor's voice, see {@link com.aresstack.aitrader.application.advisors.Advisor#voice()}
     */
    LessonVoice(Narrator quiet, Supplier<AdvisorVoice> voice, String whose, boolean on) {
        this.quiet = quiet;
        loud = Narrator.aloud(voice, whose);
        this.on = on;
    }

    @Override public synchronized Saying say(String text) {
        hush();
        last = new Spoken(quiet.say(text), on && !text.isBlank() ? loud.say(text) : null);
        return last;
    }

    /** Silent at once; what was being said counts as said. */
    synchronized void hush() {
        if (last != null) last.stop();
    }

    synchronized void setOn(boolean on) {
        this.on = on;
        if (!on && last != null) last.mute();
    }

    private static final class Spoken implements Saying {
        private final Saying shown;
        /** Other sound of the program steps back while an advisor speaks. */
        private final Runnable stepBack;
        private volatile Saying heard;
        private volatile boolean stopped;

        Spoken(Saying shown, Saying heard) {
            this.shown = shown;
            this.heard = heard;
            stepBack = heard == null ? () -> { } : VoiceActivity.get().beginSpeaking();
        }

        @Override public boolean over() {
            Saying voice = heard;
            boolean over = stopped || (voice == null ? shown.over() : voice.over());
            if (over) stepBack.run();
            return over;
        }

        @Override public void stop() {
            stopped = true;
            mute();
        }

        /** Falls silent in the middle; the rest is left to be read. */
        void mute() {
            Saying voice = heard;
            heard = null;
            if (voice != null) voice.stop();
            stepBack.run();
        }
    }
}
