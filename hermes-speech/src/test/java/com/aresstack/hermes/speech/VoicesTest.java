package com.aresstack.hermes.speech;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class VoicesTest {
    @TempDir Path root;

    private Voice voice(String id) {
        return new Voice(root, id, new Downloads());
    }

    private void onTheMachine(String id) throws Exception {
        Files.createDirectories(root.resolve(id));
        Files.writeString(root.resolve(id).resolve(id + ".onnx"), "voice");
        Files.writeString(root.resolve(id).resolve(id + ".onnx.json"), "{}");
    }

    @Test
    void withoutANameTheUsualVoiceSpeaks() {
        Voice usual = voice("de_DE-thorsten-high");
        try (Voices voices = new Voices(usual, this::voice)) {
            assertSame(usual, voices.speaker(null));
            assertSame(usual, voices.speaker("  "));
            assertSame(usual, voices.speaker("de_DE-thorsten-high"));
        }
    }

    @Test
    void aNamedVoiceOnTheMachineSpeaksItselfAndIsMadeOnlyOnce() throws Exception {
        onTheMachine("de_DE-eva_k-x_low");
        int[] made = {0};
        try (Voices voices = new Voices(voice("de_DE-thorsten-high"), id -> {
            made[0]++;
            return voice(id);
        })) {
            Voice eva = voices.speaker("de_DE-eva_k-x_low");

            assertEquals("de_DE-eva_k-x_low", eva.id());
            assertSame(eva, voices.speaker(" de_DE-eva_k-x_low "));
            assertEquals(1, made[0]);
        }
    }

    @Test
    void whatIsNoPiperVoiceIdIsRefusedBeforeAnyFolderIsTouched() {
        try (Voices voices = new Voices(voice("de_DE-thorsten-high"), this::voice)) {
            assertThrows(IllegalArgumentException.class, () -> voices.speaker("../../geheim"));
            assertThrows(IllegalArgumentException.class, () -> voices.speaker("ramona"));
        }
    }

    /** A generator that writes the sentence itself as its "sound", so a test sees who said what. */
    private static final class Fake implements Generator {
        boolean installed;
        boolean ready;
        int warmedUp;
        int fetched;
        int stopped;

        @Override
        public String name() {
            return "orpheus";
        }

        @Override
        public Offer offer() {
            return new Offer("Orpheus", "etwa 2,4 GB", "etwa 3,5 GB", "Apache 2.0");
        }

        @Override
        public java.util.List<String> speakers() {
            return java.util.List.of("Thomas", "Jana");
        }

        @Override
        public boolean installed() {
            return installed;
        }

        @Override
        public boolean ready() {
            return ready;
        }

        @Override
        public void warmUp() {
            warmedUp++;
        }

        @Override
        public void install() {
            fetched++;
        }

        @Override
        public void cancel() {
            stopped++;
        }

        @Override
        public java.util.List<String> labels() {
            return java.util.List.of("Orpheus-Modell");
        }

        @Override
        public byte[] synthesize(String speaker, String sentence) {
            return (Generator.speaker(this, speaker) + "> " + sentence)
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        }

        @Override
        public String describe() {
            return ready ? "bereit" : "nicht auf dem Rechner";
        }

        @Override
        public void close() {
        }
    }

    private static java.util.List<String> heard(Voices voices) {
        java.util.List<String> heard = new java.util.ArrayList<>();
        voices.player = wav -> heard.add(new String(wav, java.nio.charset.StandardCharsets.UTF_8));
        return heard;
    }

    @Test
    void aGeneratorsSpeakerSaysEverySentenceOnceTheGeneratorIsReady() throws Exception {
        Fake orpheus = new Fake();
        orpheus.installed = true;
        orpheus.ready = true;
        try (Voices voices = new Voices(voice("de_DE-thorsten-high"), this::voice).with(orpheus)) {
            java.util.List<String> heard = heard(voices);

            String answer = voices.speak("orpheus:thomas", "Der Dax steigt. Die Rendite fällt.");

            assertEquals(java.util.List.of("Thomas> Der Dax steigt.", "Thomas> Die Rendite fällt."), heard);
            assertEquals(true, answer.startsWith("Gesprochen: 2 Sätze"), answer);
        }
    }

    @Test
    void cutOffInASentenceTheVoiceSaysNothingMoreOfThisUtteranceButTheNextOneWhole() throws Exception {
        Fake orpheus = new Fake();
        orpheus.installed = true;
        orpheus.ready = true;
        try (Voices voices = new Voices(voice("de_DE-thorsten-high"), this::voice).with(orpheus)) {
            java.util.List<String> heard = new java.util.concurrent.CopyOnWriteArrayList<>();
            // The user speaks into the first sentence.
            voices.player = wav -> {
                heard.add(new String(wav, java.nio.charset.StandardCharsets.UTF_8));
                if (heard.size() == 1) assertEquals("Der Dax steigt.", voices.own().cut());
            };

            String answer = voices.speak("orpheus:thomas", "Der Dax steigt. Die Rendite fällt. Gold auch.");

            assertEquals(java.util.List.of("Thomas> Der Dax steigt."), heard);
            assertEquals(true, answer.startsWith("Unterbrochen"), answer);
            assertEquals(false, voices.own().busy());

            voices.speak("orpheus:thomas", "Und weiter.");
            assertEquals(java.util.List.of("Thomas> Der Dax steigt.", "Thomas> Und weiter."), heard);
        }
    }

    @Test
    void aGeneratorsSpeakerTellsWhichSentenceBeginsToSound() throws Exception {
        Fake orpheus = new Fake();
        orpheus.installed = true;
        orpheus.ready = true;
        try (Voices voices = new Voices(voice("de_DE-thorsten-high"), this::voice).with(orpheus)) {
            heard(voices);
            java.util.List<String> marked = new java.util.concurrent.CopyOnWriteArrayList<>();

            voices.speak("orpheus:Jana", new java.io.StringReader("Der Dax steigt. Die Rendite fällt."), marked::add);

            assertEquals(java.util.List.of("Der Dax steigt.", "Die Rendite fällt."), marked);
        }
    }

    @Test
    void ofSeveralNamesTheFirstThatCanSpeakDoes() throws Exception {
        onTheMachine("de_DE-kerstin-low");
        Fake orpheus = new Fake();
        try (Voices voices = new Voices(voice("de_DE-thorsten-high"), this::voice).with(orpheus)) {
            Voices.Choice missing = voices.choose("orpheus:Jana, de_DE-kerstin-low");

            assertEquals(null, missing.generator());
            assertEquals("de_DE-kerstin-low", missing.piper().id());
            assertEquals(" Orpheus ist nicht auf dem Rechner.", missing.note());
            assertEquals(0, orpheus.fetched, "nothing is fetched because a caller named it");

            orpheus.installed = true;
            Voices.Choice loading = voices.choose("orpheus:Jana, de_DE-kerstin-low");

            assertEquals(null, loading.generator());
            assertEquals(1, orpheus.warmedUp);
            assertEquals(" Orpheus wird noch geladen.", loading.note());

            orpheus.ready = true;
            Voices.Choice there = voices.choose("orpheus:Jana, de_DE-kerstin-low");

            assertSame(orpheus, there.generator());
            assertEquals("Jana", there.speaker());
            assertEquals("de_DE-kerstin-low", there.piper().id(), "stands by should the generator fail");
            assertEquals("", there.note());
        }
    }

    @Test
    void withoutAStandByTheUsualVoiceSpeaksForAGeneratorThatIsNotThere() {
        Voice usual = voice("de_DE-thorsten-high");
        try (Voices voices = new Voices(usual, this::voice).with(new Fake())) {
            Voices.Choice choice = voices.choose("orpheus:Thomas");

            assertSame(usual, choice.piper());
            assertEquals(" Orpheus ist nicht auf dem Rechner. Gesprochen hat de_DE-thorsten-high.", choice.note());
        }
    }

    @Test
    void anUnknownGeneratorOrSpeakerIsRefused() {
        try (Voices voices = new Voices(voice("de_DE-thorsten-high"), this::voice).with(new Fake())) {
            assertThrows(IllegalArgumentException.class, () -> voices.choose("kokoro:anna"));
            assertThrows(IllegalArgumentException.class, () -> voices.choose("orpheus:Vivian"));
            assertThrows(IllegalArgumentException.class, () -> voices.install("kokoro"));
        }
    }

    @Test
    void theCatalogueTellsWhatAGeneratorCostsAndHowFarItsDownloadIs() {
        Downloads downloads = new Downloads();
        Fake orpheus = new Fake();
        try (Voices voices = new Voices(voice("de_DE-thorsten-high"), downloads, this::voice).with(orpheus)) {
            assertEquals("Orpheus wird geladen (etwa 2,4 GB).", voices.install("Orpheus"));
            assertEquals(1, orpheus.fetched);
            downloads.progress("Orpheus-Modell", 600, 2400);

            com.google.gson.JsonObject catalogue = com.google.gson.JsonParser.parseString(voices.catalogue())
                    .getAsJsonObject();
            com.google.gson.JsonObject entry = catalogue.getAsJsonArray("generators").get(0).getAsJsonObject();

            assertEquals("de_DE-thorsten-high", catalogue.get("usual").getAsString());
            assertEquals("loading", entry.get("state").getAsString());
            assertEquals("etwa 3,5 GB", entry.get("graphicsMemory").getAsString());
            assertEquals("orpheus:Thomas", entry.getAsJsonArray("voices").get(0).getAsString());
            assertEquals(600, entry.getAsJsonArray("steps").get(0).getAsJsonObject().get("done").getAsLong());

            voices.cancel("orpheus");
            assertEquals(1, orpheus.stopped);
        }
    }
}
