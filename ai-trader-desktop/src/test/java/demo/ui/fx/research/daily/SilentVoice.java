package demo.ui.fx.research.daily;

import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import com.aresstack.aitrader.application.advisors.AdvisorVoiceException;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** A voice without a sound: it keeps what it is told to say, and the test decides when a sentence begins and when it has said everything. */
final class SilentVoice implements AdvisorVoice {
    /** Every stretch of speech in the order it was begun. */
    final List<Said> said = new CopyOnWriteArrayList<>();
    volatile String broken = "";

    @Override public String listen() {
        return "";
    }

    @Override public Speaking speak() {
        throw new AssertionError("a report is read with the voice of an advisor");
    }

    @Override public Speaking speak(String voice, Sounding sounding) {
        if (!broken.isEmpty()) throw new AdvisorVoiceException(broken);
        Said begun = new Said(voice, sounding);
        said.add(begun);
        return begun;
    }

    /** One advisor's stretch of a report. */
    static final class Said implements Speaking {
        final String voice;
        final List<String> pieces = new CopyOnWriteArrayList<>();
        volatile boolean brokenOff;
        private final Sounding sounding;
        private final CountDownLatch complete = new CountDownLatch(1), over = new CountDownLatch(1);

        private Said(String voice, Sounding sounding) {
            this.voice = voice;
            this.sounding = sounding;
        }

        @Override public void say(String piece) {
            pieces.add(piece.strip());
        }

        @Override public void finish() {
            complete.countDown();
            try {
                if (!over.await(20, TimeUnit.SECONDS)) throw new AssertionError("the test never let the voice end");
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            }
        }

        @Override public void breakOff() {
            brokenOff = true;
            over.countDown();
        }

        /** Whether it has been given everything it has to say. */
        boolean complete() {
            return complete.getCount() == 0;
        }

        /** This piece begins to sound, or a part of it when the voice cuts it up. */
        void sounds(String piece) {
            sounding.begins(piece, null);
        }

        /** The last word has been spoken. */
        void over() {
            over.countDown();
        }
    }
}
