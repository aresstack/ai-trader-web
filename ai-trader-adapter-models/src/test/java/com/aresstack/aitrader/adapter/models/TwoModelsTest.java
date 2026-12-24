package com.aresstack.aitrader.adapter.models;

import com.aresstack.aitrader.adapter.models.OpenAiCompatibleAdvisorModel.Access;
import com.aresstack.aitrader.application.advisors.AdvisorModel;
import com.aresstack.aitrader.application.advisors.AdvisorModelException;
import com.aresstack.aitrader.application.advisors.AdvisorWorker;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The fast model leads, the larger one works: against a service on the loopback interface that plays both. */
class TwoModelsTest {
    private static final String HAND_OVER = "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"call_1\","
            + "\"type\":\"function\",\"function\":{\"name\":\"gruendlich_pruefen\",\"arguments\":"
            + "\"{\\\"auftrag\\\":\\\"Wäge die Zinsen ab.\\\"}\"}}]}}]}\n\n"
            + "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"tool_calls\"}]}\n\ndata: [DONE]\n\n";

    private HttpServer service;
    private String base;
    private final List<String> requests = Collections.synchronizedList(new ArrayList<>());
    private final Deque<String> answers = new ArrayDeque<>();

    @BeforeEach
    void start() throws Exception {
        service = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        service.createContext("/v1/chat/completions", exchange -> {
            requests.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String answer;
            synchronized (answers) {
                answer = answers.isEmpty() ? "data: [DONE]\n\n" : answers.poll();
            }
            byte[] bytes = answer.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        service.start();
        base = "http://127.0.0.1:" + service.getAddress().getPort() + "/v1";
    }

    @AfterEach
    void stop() {
        service.stop(0);
    }

    private static String says(String text) {
        return "data: {\"choices\":[{\"delta\":{\"content\":\"" + text + "\"}}]}\n\n";
    }

    private String ask(Access access, List<String> pieces) {
        AdvisorModel model = new OpenAiCompatibleAdvisorModel(() -> access);
        return model.reply(new AdvisorModel.Request("forschung", "Du bist der Forschungsberater.",
                List.of(new AdvisorModel.Turn(true, "Was tun bei den Zinsen?"))), pieces::add, () -> false);
    }

    @Test
    void theFastModelSaysASentenceHandsTheTaskOverAndThenSaysTheResultInItsOwnWords() {
        answers.add(says("Moment, das prüfe ich.") + HAND_OVER);
        answers.add(says("Gründliches Ergebnis mit Für und Wider.") + "data: [DONE]\n\n");
        answers.add(says("Kurz gesagt: ") + says("abwarten.") + "data: [DONE]\n\n");
        List<String> pieces = new ArrayList<>();

        String text = ask(new Access(base, "fast/one", "big/two", ""), pieces);

        assertEquals("Moment, das prüfe ich.\n\nKurz gesagt: abwarten.", text);
        assertEquals(List.of("Moment, das prüfe ich.", "\n\n", "Kurz gesagt: ", "abwarten."), pieces);
        assertEquals(3, requests.size());
        assertTrue(requests.get(0).contains("\"model\":\"fast/one\"") && requests.get(0).contains("gruendlich_pruefen"));
        assertTrue(requests.get(1).contains("\"model\":\"big/two\"") && requests.get(1).contains("Auftrag: Wäge die Zinsen ab."),
                requests.get(1));
        assertFalse(requests.get(1).contains("\"tools\""), "the working model is offered no hand-over of its own");
        assertTrue(requests.get(2).contains("\"model\":\"fast/one\"")
                && requests.get(2).contains("Gründliches Ergebnis mit Für und Wider."), requests.get(2));
    }

    @Test
    void aModelThatCallsTheToolWithoutAWordStillDoesNotLeaveTheUserInSilence() {
        answers.add(HAND_OVER);
        answers.add(says("Ergebnis.") + "data: [DONE]\n\n");
        answers.add(says("Abwarten.") + "data: [DONE]\n\n");
        List<String> pieces = new ArrayList<>();

        String text = ask(new Access(base, "fast/one", "big/two", ""), pieces);

        assertEquals("Einen Moment, das sehe ich mir genauer an.", pieces.get(0));
        assertEquals("Einen Moment, das sehe ich mir genauer an.\n\nAbwarten.", text);
    }

    @Test
    void aSimpleQuestionIsAnsweredByTheFastModelAlone() {
        answers.add(says("Guten Morgen.") + "data: [DONE]\n\n");

        String text = ask(new Access(base, "fast/one", "big/two", ""), new ArrayList<>());

        assertEquals("Guten Morgen.", text);
        assertEquals(1, requests.size());
    }

    private static AdvisorWorker worker(List<String> tasks, long takesMillis, String answer) {
        return new AdvisorWorker() {
            @Override public boolean takes(String advisorId) {
                return "forschung".equals(advisorId);
            }

            @Override public String work(AdvisorModel.Request request, String task, java.util.function.BooleanSupplier cancelled) {
                tasks.add(request.advisorId() + ": " + task);
                try {
                    Thread.sleep(takesMillis);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                if (answer == null) throw new AdvisorModelException("Claude antwortet gerade nicht.");
                return answer;
            }
        };
    }

    private String askWorker(AdvisorWorker worker, long patienceMillis, List<String> pieces) {
        // Both models are chosen, but the worker has their place for this advisor.
        AdvisorModel model = new OpenAiCompatibleAdvisorModel(() -> new Access(base, "fast/one", "big/two", ""), worker, patienceMillis);
        return model.reply(new AdvisorModel.Request("forschung", "Du bist der Forschungsberater.",
                List.of(new AdvisorModel.Turn(true, "Mach die Schrift größer."))), pieces::add, () -> false);
    }

    @Test
    void withAWorkerOnlyTheWorkerAnswersAndNoModelIsAsked() {
        List<String> tasks = new ArrayList<>();
        List<String> pieces = new ArrayList<>();

        String text = askWorker(worker(tasks, 0, "Die Schrift ist größer."), 5_000, pieces);

        assertEquals("Die Schrift ist größer.", text);
        assertEquals(List.of("Die Schrift ist größer."), pieces);
        assertEquals(List.of("forschung: Mach die Schrift größer."), tasks, "what the user said, not what a model made of it");
        assertTrue(requests.isEmpty(), "no model takes part");
    }

    @Test
    void aWorkerThatTakesLongerIsBridgedWithAPlainMoment() {
        List<String> pieces = new ArrayList<>();

        String text = askWorker(worker(new ArrayList<>(), 400, "Fertig."), 50, pieces);

        assertEquals(List.of("Einen Moment.", "\n\n", "Fertig."), pieces);
        assertEquals("Einen Moment.\n\nFertig.", text);
        assertTrue(requests.isEmpty());
    }

    @Test
    void aWorkerThatDoesNotAnswerIsNamedAndNoModelStepsIn() {
        AdvisorModelException failure = org.junit.jupiter.api.Assertions.assertThrows(AdvisorModelException.class,
                () -> askWorker(worker(new ArrayList<>(), 0, null), 5_000, new ArrayList<>()));

        assertEquals("Claude antwortet gerade nicht.", failure.getMessage());
        assertTrue(requests.isEmpty(), "neither model was asked instead");
    }

    @Test
    void withoutASecondModelNoHandOverIsOffered() {
        answers.add(says("Allein.") + "data: [DONE]\n\n");

        assertEquals("Allein.", ask(new Access(base, "fast/one", "", ""), new ArrayList<>()));
        assertFalse(requests.get(0).contains("\"tools\""));
    }
}
