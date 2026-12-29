package com.aresstack.aitrader.adapter.hermes;

import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import com.aresstack.aitrader.application.advisors.AdvisorVoiceException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Against a stand-in for Hermes's door on the loopback interface; the token is synthetic. */
class HermesVoiceTest {
    private static final String TOKEN = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    @TempDir Path home;
    private HttpServer door;
    private final List<String> requests = Collections.synchronizedList(new ArrayList<>());
    private volatile int status = 200;
    private volatile boolean knowsPlaces = true;
    private volatile String voicesAnswer = """
            {"usual":"de_DE-thorsten-high","generators":[
              {"name":"orpheus","title":"Orpheus (Deutsch)","download":"etwa 2,4 GB","graphicsMemory":"etwa 3,5 GB",
               "licence":"Apache 2.0","voices":["orpheus:Thomas","orpheus:Jana"],"state":"loading",
               "steps":[{"label":"Orpheus-Modell","done":600,"total":2400,"finished":false}]},
              {"name":"qwen","title":"Qwen3-TTS","download":"etwa 7,5 GB","graphicsMemory":"etwa 4,5 GB",
               "licence":"Apache 2.0","voices":["qwen:Serena"],"state":"ready",
               "steps":[{"label":"Qwen-Laufzeit","done":0,"total":-1,"finished":true,"error":"abgebrochen"}]}]}
            """;
    private volatile String listenAnswer = "{\"text\":\" Guten Morgen \",\"note\":\"\"}";

    @BeforeEach
    void start() throws Exception {
        door = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        door.createContext("/local", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " | "
                    + exchange.getRequestHeaders().getFirst("Authorization") + " | " + body);
            String asked = exchange.getRequestURI().getPath();
            if (asked.endsWith("/speak/marks") && !knowsPlaces) {
                exchange.sendResponseHeaders(404, -1);
                exchange.close();
                return;
            }
            String answer = asked.endsWith("/speak/marks") ? "{\"saying\":\"Abwarten.\"}\n{\"saying\":\"Mehr nicht.\"}\n"
                    : asked.endsWith("/listen") || asked.endsWith("/listen/open") ? listenAnswer : asked.endsWith("/voices") ? voicesAnswer
                    : asked.contains("/voices/") ? "Orpheus wird geladen (etwa 2,4 GB)." : "Gesprochen: 2 Sätze";
            byte[] bytes = (status == 200 ? answer : "Die Stimme ist noch nicht auf dem Rechner.").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        door.start();
        Files.writeString(home.resolve("local-endpoint.txt"), "http://127.0.0.1:" + door.getAddress().getPort() + "/local\n");
        Files.writeString(home.resolve("local-token.txt"), TOKEN + "\n");
    }

    @AfterEach
    void stop() {
        door.stop(0);
    }

    private AdvisorVoice voice() {
        return new HermesVoice(home, 20, 60, 900);
    }

    @Test
    void theSentenceThatStartsToSoundIsToldWhileTheAnswerIsSpoken() throws Exception {
        List<String> sounding = Collections.synchronizedList(new ArrayList<>());
        AdvisorVoice.Speaking speaking = voice().speak("de_DE-kerstin-low", sounding::add);
        speaking.say("Abwarten. Mehr nicht.");
        speaking.finish();
        for (int tries = 0; tries < 100 && sounding.size() < 2; tries++) Thread.sleep(20);

        assertEquals(List.of("Abwarten.", "Mehr nicht."), sounding);
        String follow = requests.stream().filter(request -> request.startsWith("GET /local/speak/marks?id=")).findFirst().orElseThrow();
        String name = follow.substring(follow.indexOf("id=") + 3, follow.indexOf(" | "));
        assertTrue(requests.contains("POST /local/speak?voice=de_DE-kerstin-low&marks=" + name + " | Bearer " + TOKEN
                + " | Abwarten. Mehr nicht."), requests.toString());
    }

    @Test
    void anOlderHermesSpeaksWithoutTellingWhereItIs() throws Exception {
        knowsPlaces = false;
        List<String> sounding = Collections.synchronizedList(new ArrayList<>());
        AdvisorVoice.Speaking speaking = voice().speak("", sounding::add);
        speaking.say("Abwarten.");
        speaking.finish();
        Thread.sleep(100);

        assertTrue(sounding.isEmpty());
        assertTrue(requests.stream().anyMatch(request -> request.startsWith("POST /local/speak?marks=")
                && request.endsWith("| Abwarten.")), requests.toString());
    }

    @Test
    void listeningCanBeEndedEarlyAndAnOlderHermesIsNoError() {
        assertTrue(voice().stopListening());
        assertEquals("POST /local/listen/stop | Bearer " + TOKEN + " | ", requests.get(0));
        status = 404;
        assertFalse(voice().stopListening());
    }

    @Test
    void listeningAsksHermesWithTheTokenAndReturnsWhatWasUnderstood() {
        assertEquals("Guten Morgen", voice().listen());
        assertEquals("POST /local/listen?wait=20&max=60&pause=900&cue=true | Bearer " + TOKEN + " | ", requests.get(0));
    }

    @Test
    void anOpenConversationTellsWhenTheUserTakesTheWordAndReturnsTheirTurn() {
        listenAnswer = "{\"interrupting\":\"Erstens abwarten.\"}\n{\"partial\":\"Moment, und\"}\n"
                + "{\"text\":\"Moment, und Gold?\",\"note\":\"\"}\n";
        List<String> told = new ArrayList<>();

        String turn = voice().converse(new AdvisorVoice.Hearing() {
            @Override public void soFar(String text) {
                told.add("so far: " + text);
            }

            @Override public void interrupting(String sentence) {
                told.add("interrupting: " + sentence);
            }
        });

        assertEquals("Moment, und Gold?", turn);
        assertEquals(List.of("interrupting: Erstens abwarten.", "so far: Moment, und"), told);
        assertEquals("POST /local/listen/open?wait=20&max=60&pause=900 | Bearer " + TOKEN + " | ", requests.get(0));
    }

    @Test
    void anOlderHermesCannotHoldAnOpenConversation() {
        status = 404;

        assertEquals(null, voice().converse(null));
    }

    @Test
    void liveListeningPassesOnWhatIsUnderstoodSoFarAndReturnsTheFinishedText() {
        listenAnswer = "{\"partial\":\"Wie steht\"}\n{\"partial\":\"Wie steht der Dachs\"}\n"
                + "{\"text\":\"Wie steht der DAX?\",\"note\":\"\"}\n";
        List<String> soFar = new ArrayList<>();

        assertEquals("Wie steht der DAX?", voice().listen(soFar::add));

        assertEquals(List.of("Wie steht", "Wie steht der Dachs"), soFar);
        assertEquals("POST /local/listen?wait=20&max=60&pause=900&cue=true&live=true | Bearer " + TOKEN + " | ",
                requests.get(0));
    }

    @Test
    void aHermesThatSaysNothingBeforeTheEndStillAnswersLiveListening() {
        List<String> soFar = new ArrayList<>();

        assertEquals("Guten Morgen", voice().listen(soFar::add));

        assertTrue(soFar.isEmpty());
    }

    @Test
    void aFailureAfterTheFirstWordsReachesTheUser() {
        listenAnswer = "{\"partial\":\"Wie\"}\n{\"error\":\"Die Aufnahme ist abgebrochen.\"}\n";

        AdvisorVoiceException failure = assertThrows(AdvisorVoiceException.class, () -> voice().listen(text -> { }));

        assertEquals("Die Aufnahme ist abgebrochen.", failure.getMessage());
    }

    @Test
    void anAnswerIsSentPieceByPieceInOneRequest() {
        AdvisorVoice.Speaking speaking = voice().speak();
        speaking.say("Abwarten. ");
        speaking.say("Mehr nicht.");
        speaking.finish();

        assertEquals(List.of("POST /local/speak | Bearer " + TOKEN + " | Abwarten. Mehr nicht."), requests);
    }

    @Test
    void anAdvisorsOwnVoiceIsNamedInTheAddressAndNoNameMeansTheUsualVoice() {
        AdvisorVoice.Speaking own = voice().speak("de_DE-kerstin-low");
        own.say("Abwarten.");
        own.finish();
        AdvisorVoice.Speaking usual = voice().speak(" ");
        usual.say("Gut.");
        usual.finish();

        assertEquals(List.of("POST /local/speak?voice=de_DE-kerstin-low | Bearer " + TOKEN + " | Abwarten.",
                "POST /local/speak | Bearer " + TOKEN + " | Gut."), requests);
    }

    @Test
    void whatHermesSaysForTheUserIsPassedOn() {
        status = 409;
        AdvisorVoice.Speaking speaking = voice().speak();
        speaking.say("Hallo.");

        AdvisorVoiceException failure = assertThrows(AdvisorVoiceException.class, speaking::finish);
        assertEquals("Die Stimme ist noch nicht auf dem Rechner.", failure.getMessage());
    }

    @Test
    void withoutHermessFilesTheUserLearnsThatTheDoorIsMissing() throws Exception {
        Files.delete(home.resolve("local-token.txt"));

        AdvisorVoiceException failure = assertThrows(AdvisorVoiceException.class, () -> voice().listen());
        assertTrue(failure.getMessage().contains("keinen Eingang"));
    }

    @Test
    void theTokenIsNeverSentToAnAddressThatIsNotThisComputer() throws Exception {
        Files.writeString(home.resolve("local-endpoint.txt"), "http://203.0.113.7:8087/local");

        AdvisorVoiceException failure = assertThrows(AdvisorVoiceException.class, () -> voice().listen());
        assertTrue(failure.getMessage().contains("nicht auf diesem Rechner"));
        assertTrue(requests.isEmpty());
    }

    @Test
    void aStoppedHermesIsNamedAsTheReason() {
        door.stop(0);

        AdvisorVoiceException failure = assertThrows(AdvisorVoiceException.class, () -> voice().listen());
        assertTrue(failure.getMessage().contains("nicht erreichbar"));
    }

    @Test
    void theGeneratorsAreReadWithTheirCostStateAndProgress() {
        List<com.aresstack.aitrader.application.advisors.VoiceGenerators.Generator> generators =
                new HermesVoice(home, 20, 60, 900).list();

        assertEquals("GET /local/voices | Bearer " + TOKEN + " | ", requests.get(0));
        assertEquals(2, generators.size());
        var orpheus = generators.get(0);
        assertEquals("Orpheus (Deutsch)", orpheus.title());
        assertEquals("etwa 3,5 GB", orpheus.graphicsMemory());
        assertEquals(com.aresstack.aitrader.application.advisors.VoiceGenerators.State.LOADING, orpheus.state());
        assertFalse(orpheus.usable());
        assertEquals(List.of("orpheus:Thomas", "orpheus:Jana"), orpheus.voices());
        assertEquals(600, orpheus.steps().get(0).done());
        assertEquals(2400, orpheus.steps().get(0).total());
        assertTrue(generators.get(1).usable());
        assertEquals("abgebrochen", generators.get(1).steps().get(0).error());
    }

    @Test
    void fetchingAndStoppingAGeneratorNameItInTheAddress() {
        HermesVoice hermes = new HermesVoice(home, 20, 60, 900);

        assertEquals("Orpheus wird geladen (etwa 2,4 GB).", hermes.install("orpheus"));
        hermes.cancel("orpheus");

        assertEquals(List.of("POST /local/voices/install?generator=orpheus | Bearer " + TOKEN + " | ",
                "POST /local/voices/cancel?generator=orpheus | Bearer " + TOKEN + " | "), requests);
    }

    @Test
    void aHermesFromBeforeItKnewGeneratorsHasNone() {
        status = 404;

        assertEquals(List.of(), new HermesVoice(home, 20, 60, 900).list());
    }
}
