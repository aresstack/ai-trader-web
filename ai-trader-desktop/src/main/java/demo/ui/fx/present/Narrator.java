package demo.ui.fx.present;

import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import com.aresstack.aitrader.application.advisors.VoiceProgress;

import java.util.function.Supplier;

/** Says the sentences of a {@link Walkthrough}, aloud or by leaving time to read them. */
public interface Narrator {
    /** Begins with a text and returns at once. */
    Saying say(String text);

    /** The same text once more, after a pause or because the user went back. */
    default Saying again(String text) {
        return say(text);
    }

    /** One text on its way to the user. */
    interface Saying {
        /** Whether it was heard to its end, or stood long enough to be read. */
        boolean over();

        /** Falls silent at once. */
        void stop();
    }

    /** Nothing is heard: every text stands as long as it takes to read it and to look where it points. */
    static Narrator silent() {
        return text -> {
            long until = System.nanoTime() + readingTime(text) * 1_000_000;
            return new Saying() {
                @Override public boolean over() {
                    return System.nanoTime() >= until;
                }

                @Override public void stop() {
                }
            };
        };
    }

    /**
     * Speaks with an advisor's voice, without any language model.
     *
     * @param voice asked before every text; null from it leaves time to read instead, as when the voice is switched off
     * @param whose the advisor's voice, see {@link com.aresstack.aitrader.application.advisors.Advisor#voice()}
     */
    static Narrator aloud(Supplier<AdvisorVoice> voice, String whose) {
        return new SpokenNarrator(voice, whose == null ? "" : whose);
    }

    /** So long a text stands when nobody speaks it, in milliseconds. */
    static long readingTime(String text) {
        int letters = text == null ? 0 : text.strip().length();
        return letters == 0 ? 0 : Math.max(2_500, 1_500 + 60L * letters);
    }

    /** One utterance after the other, each on a thread of its own, because the voice blocks until it has spoken. */
    final class SpokenNarrator implements Narrator {
        private final Supplier<AdvisorVoice> voice;
        private final String whose;

        private SpokenNarrator(Supplier<AdvisorVoice> voice, String whose) {
            this.voice = voice;
            this.whose = whose;
        }

        @Override public Saying say(String text) {
            Saying shown = silent().say(text);
            AdvisorVoice mouth = text.isBlank() ? null : voice.get();
            if (mouth == null) return shown;
            Utterance spoken = new Utterance(mouth, whose, text);
            return new Saying() {
                @Override public boolean over() {
                    // A voice that failed leaves the text to be read.
                    return spoken.failed ? shown.over() : !spoken.progress.speaking();
                }

                @Override public void stop() {
                    spoken.stop();
                }
            };
        }

        private static final class Utterance {
            final VoiceProgress progress = new VoiceProgress();
            volatile boolean failed;
            private volatile boolean stopped;
            private volatile AdvisorVoice.Speaking speaking;

            Utterance(AdvisorVoice mouth, String whose, String text) {
                progress.handed(text);
                Thread line = new Thread(() -> {
                    try {
                        AdvisorVoice.Speaking begun = mouth.speak(whose, progress);
                        speaking = begun;
                        if (stopped) {
                            begun.breakOff();
                            return;
                        }
                        begun.say(text);
                        begun.finish();
                        // Whatever the voice told of its sentences: it has said them all.
                        progress.reset();
                    } catch (RuntimeException silent) {
                        if (!stopped) failed = true;
                    }
                }, "walkthrough-voice");
                line.setDaemon(true);
                line.start();
            }

            void stop() {
                if (stopped) return;
                stopped = true;
                progress.reset();
                AdvisorVoice.Speaking begun = speaking;
                try {
                    if (begun != null) begun.breakOff();
                } catch (RuntimeException gone) {
                    // it is silent either way
                }
            }
        }
    }
}
