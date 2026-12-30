package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import com.aresstack.aitrader.application.advisors.AdvisorVoiceException;
import com.aresstack.aitrader.domain.ideas.IdeaDebate.Speech;
import demo.ui.fx.sound.VoiceActivity;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReadAloudTest {
    private static final Speech PRO = new Speech(Advisor.RESEARCH, List.of("Der Trend hält.", "Die Branche hilft.")),
            CONTRA = new Speech(Advisor.TRADE, List.of("Unter 95 € war die Idee falsch."));

    /** Speaks into a list; a sentence lasts until it is let go or broken off. */
    private static final class Mouth implements AdvisorVoice {
        final List<String> heard = new CopyOnWriteArrayList<>();
        final CountDownLatch end = new CountDownLatch(1);
        boolean ready = true;
        String failure = "";

        @Override public String listen() {
            return "";
        }

        @Override public boolean readyToSpeak() {
            return ready;
        }

        @Override public Speaking speak() {
            return speak("");
        }

        @Override public Speaking speak(String voice) {
            if (!failure.isEmpty()) throw new AdvisorVoiceException(failure);
            return new Speaking() {
                private final CountDownLatch broken = new CountDownLatch(1);

                @Override public void say(String piece) {
                    heard.add(voice + ": " + piece);
                }

                @Override public void finish() {
                    try {
                        while (end.getCount() > 0 && broken.getCount() > 0) broken.await(10, TimeUnit.MILLISECONDS);
                    } catch (InterruptedException stopped) {
                        Thread.currentThread().interrupt();
                    }
                }

                @Override public void breakOff() {
                    heard.add("silence");
                    broken.countDown();
                }
            };
        }
    }

    private final Mouth mouth = new Mouth();
    private final VoiceActivity activity = new VoiceActivity();
    private final BlockingQueue<Runnable> ui = new LinkedBlockingQueue<>();
    private final ReadAloud voice = new ReadAloud(() -> mouth, activity, ui::add);

    private void next() throws InterruptedException {
        Runnable told = ui.poll(5, TimeUnit.SECONDS);
        assertTrue(told != null, "nothing was told");
        told.run();
    }

    private void heard(int count) throws InterruptedException {
        for (int i = 0; i < 500 && mouth.heard.size() < count; i++) Thread.sleep(10);
        assertEquals(count, mouth.heard.size(), mouth.heard.toString());
    }

    @Test void eachAdvisorSpeaksWithItsOwnVoiceOneAfterTheOther() throws Exception {
        voice.read("both", List.of(PRO, CONTRA));
        assertTrue(voice.reading("both") && !voice.reading("contra"));
        heard(1);
        assertEquals("de_DE-ramona-low: Der Trend hält. Die Branche hilft.", mouth.heard.getFirst(), "the second waits until the first is done");

        mouth.end.countDown();
        next();

        assertEquals("de_DE-thorsten-high: Unter 95 € war die Idee falsch.", mouth.heard.getLast());
        assertFalse(voice.reading("both"));
        assertEquals("", voice.problem("both"));
    }

    @Test void whatWasBeingReadEndsAtOnce() throws Exception {
        voice.read("both", List.of(PRO, CONTRA));
        heard(1);
        voice.read("contra", List.of(CONTRA));
        heard(3);
        assertTrue(mouth.heard.contains("silence") && voice.reading("contra") && !voice.reading("both"), mouth.heard.toString());

        voice.stop();
        heard(4);
        assertFalse(voice.reading("contra"));
        while (!ui.isEmpty()) next();
        assertEquals("", voice.problem("contra"));
    }

    @Test void aVoiceThatCannotSpeakSaysWhy() throws Exception {
        mouth.failure = "Auf diesem Rechner ist noch keine Stimme.";
        voice.read("contra", List.of(CONTRA));
        next();

        assertFalse(voice.reading("contra"));
        assertEquals("Auf diesem Rechner ist noch keine Stimme.", voice.problem("contra"));
        assertEquals("", voice.problem("both"), "it is said where it was asked for");
        voice.stop();
        assertEquals("", voice.problem("contra"));
    }

    @Test void nobodyTalksIntoACall() {
        Runnable call = activity.beginConversing();
        voice.read("both", List.of(PRO));
        assertFalse(voice.reading("both"));
        assertEquals("Während du mit einem Berater sprichst, wird nichts vorgelesen.", voice.problem("both"));
        call.run();
        voice.read("both", List.of(PRO));
        assertTrue(voice.reading("both"));
        voice.stop();
    }

    @Test void unaskedItIsReadOnlyWithAVoiceAtHandAndInSilence() throws Exception {
        mouth.ready = false;
        voice.readUnasked("both", List.of(PRO));
        Thread.sleep(150);
        assertTrue(ui.isEmpty(), "no voice is fetched for something nobody asked for");

        mouth.ready = true;
        Runnable other = activity.beginSpeaking();
        voice.readUnasked("both", List.of(PRO));
        next();
        assertFalse(voice.reading("both"), "somebody else is speaking");

        other.run();
        voice.readUnasked("both", List.of(PRO));
        next();
        assertTrue(voice.reading("both"));
        voice.stop();
    }
}
