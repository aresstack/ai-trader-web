package com.aresstack.hermes.speech;

import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SoundingTest {
    private static final byte[] WAV = Loudspeaker.tone(440, 50);

    private static final class Followed implements Sounding {
        final List<String> events = new CopyOnWriteArrayList<>();

        @Override
        public void begins(String sentence, byte[] wav) {
            events.add("begins " + sentence + " " + wav.length);
        }

        @Override
        public void ends() {
            events.add("ends");
        }
    }

    @Test
    void everySentenceBeginsWithItsSoundAndEndsWhenItHasBeenPlayed() throws Exception {
        Followed followed = new Followed();

        Utterance.speak(new StringReader("Der Dax steigt. Die Rendite fällt."), sentence -> WAV,
                wav -> followed.events.add("plays"), followed);

        assertEquals(List.of("begins Der Dax steigt. " + WAV.length, "plays", "ends",
                "begins Die Rendite fällt. " + WAV.length, "plays", "ends"), followed.events);
    }

    @Test
    void aSentenceSilencedInItsMiddleEndsToo() throws Exception {
        Followed followed = new Followed();

        Utterance.speak(new StringReader("Der Dax steigt. Die Rendite fällt."), sentence -> WAV, wav -> {
            followed.events.add("plays");
            Loudspeaker.stop();
        }, followed);

        assertEquals(List.of("begins Der Dax steigt. " + WAV.length, "plays", "ends"), followed.events);
    }

    @Test
    void aFollowerThatFailsDoesNotSilenceTheVoice() throws Exception {
        List<String> played = new CopyOnWriteArrayList<>();

        Utterance.speak(new StringReader("Der Dax steigt."), sentence -> WAV, wav -> played.add("plays"),
                new Sounding() {
                    @Override
                    public void begins(String sentence, byte[] wav) {
                        throw new IllegalStateException("gone");
                    }

                    @Override
                    public void ends() {
                        throw new IllegalStateException("gone");
                    }
                });

        assertEquals(List.of("plays"), played);
    }
}
