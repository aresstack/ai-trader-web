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
    private volatile String listenAnswer = "{\"text\":\" Guten Morgen \",\"note\":\"\"}";

    @BeforeEach
    void start() throws Exception {
        door = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        door.createContext("/local", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " | "
                    + exchange.getRequestHeaders().getFirst("Authorization") + " | " + body);
            String answer = exchange.getRequestURI().getPath().endsWith("/listen") ? listenAnswer : "Gesprochen: 2 Sätze";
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
}
