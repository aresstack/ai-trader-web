package com.aresstack.aitrader.adapter.models;

import com.aresstack.aitrader.adapter.models.OpenAiCompatibleAdvisorModel.Access;
import com.aresstack.aitrader.application.advisors.AdvisorModel;
import com.aresstack.aitrader.application.advisors.AdvisorModelException;
import com.aresstack.aitrader.application.background.ModelPrice;
import com.aresstack.aitrader.application.background.PlainModel;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** One plain question without tools, and what it cost: against a service on the loopback interface. */
class OpenAiCompatiblePlainModelTest {
    /** As OpenRouter sends it: the text, then a last chunk with the tokens and what they cost. */
    private static final String ANSWER = "data: {\"choices\":[{\"delta\":{\"content\":\" Der Konzern \"}}]}\n\n"
            + "data: {\"choices\":[{\"delta\":{\"content\":\"senkt den Ausblick. \"},\"finish_reason\":\"stop\"}]}\n\n"
            + "data: {\"choices\":[],\"usage\":{\"prompt_tokens\":120,\"completion_tokens\":14,\"total_tokens\":134,\"cost\":0.00042}}\n\n"
            + "data: [DONE]\n\n";

    private HttpServer service;
    private String base;
    private final List<String> requests = Collections.synchronizedList(new ArrayList<>());
    private volatile String answer = ANSWER;
    private volatile int status = 200;

    @BeforeEach
    void start() throws Exception {
        service = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        service.createContext("/v1/chat/completions", exchange -> {
            requests.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = answer.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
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

    private PlainModel model(Access access) {
        return new OpenAiCompatiblePlainModel(() -> access);
    }

    @Test
    void theModelGetsTheRoleAndTheMaterialAndNothingElseAndSaysWhatItCost() {
        PlainModel.Reply reply = model(new Access(base, "fast/one", "big/two", ""))
                .ask(new PlainModel.Question("Übersetze ins Deutsche.", "Group cuts outlook", 200, false), () -> false);

        assertEquals(new PlainModel.Reply("Der Konzern senkt den Ausblick.", 120, 14, 0.00042), reply);
        assertEquals(1, requests.size());
        String sent = requests.getFirst();
        assertTrue(sent.contains("\"model\":\"fast/one\"") && sent.contains("Übersetze ins Deutsche.") && sent.contains("Group cuts outlook"), sent);
        assertTrue(sent.contains("\"max_tokens\":200"), sent);
        assertFalse(sent.contains("\"tools\""), "the advisors' tools would cost more than the question");
    }

    @Test
    void thoroughWorkGoesToTheLargerModelWhereOneIsChosen() {
        PlainModel two = model(new Access(base, "fast/one", "big/two", ""));
        two.ask(new PlainModel.Question("a", "b", 10, true), () -> false);
        PlainModel one = model(new Access(base, "fast/one", ""));
        one.ask(new PlainModel.Question("a", "b", 10, true), () -> false);

        assertTrue(requests.get(0).contains("\"model\":\"big/two\""), requests.get(0));
        assertTrue(requests.get(1).contains("\"model\":\"fast/one\""), requests.get(1));
        assertEquals("big/two", two.offer(true).model());
        assertEquals("fast/one", two.offer(false).model());
    }

    @Test
    void aServiceThatDoesNotSayWhatItChargedLeavesTheCostOpen() {
        answer = "data: {\"choices\":[{\"delta\":{\"content\":\"Ja.\"}}]}\n\ndata: {\"choices\":[],\"usage\":{\"prompt_tokens\":9,\"completion_tokens\":2}}\n\ndata: [DONE]\n\n";

        PlainModel.Reply reply = model(new Access(base, "fast/one", "")).ask(new PlainModel.Question("a", "b", 10, false), () -> false);

        assertEquals(9, reply.questionTokens());
        assertTrue(Double.isNaN(reply.dollars()));
    }

    @Test
    void aServiceInTheOwnNetworkCostsNothingAndNeedsNoKey() {
        PlainModel.Offer offer = model(new Access(base, "fast/one", "")).offer(false);

        assertTrue(offer.possible());
        assertEquals(ModelPrice.FREE, offer.price());
        for (String home : List.of("http://localhost:11434/v1", "http://192.168.178.20:11434/v1", "http://10.0.0.7/v1", "http://[::1]:11434/v1", "http://rechner:11434/v1")) {
            assertTrue(ModelPrices.atHome(home), home);
        }
        for (String away : List.of("https://openrouter.ai/api/v1", "https://api.openai.com/v1", "http://8.8.8.8/v1", "nonsense", "")) {
            assertFalse(ModelPrices.atHome(away), away);
        }
    }

    @Test
    void withoutAModelOrAKeyTheReasonIsASentenceForTheUser() {
        String missing = "Es ist noch kein Sprachmodell eingerichtet. Über das Zahnrad oben im Assistenten wählst du Adresse und Modell.";
        assertEquals(missing, model(new Access("", "", "")).offer(false).obstacle());
        assertEquals(missing, model(null).offer(false).obstacle());
        PlainModel.Offer noKey = model(new Access("https://openrouter.ai/api/v1", "fast/one", "")).offer(false);
        assertFalse(noKey.possible());
        assertFalse(noKey.price().known(), "nobody is asked for a price while there is no key");
        assertEquals("Für das Sprachmodell fehlt der Schlüssel. Entsperre KeePass oder lege ihn über das Zahnrad oben im Assistenten ab.", noKey.obstacle());
        assertEquals("fast/one", noKey.model());
    }

    @Test
    void aFailureIsToldInTheWordsTheAdvisorsUse() {
        status = 404;
        answer = "{\"error\":{\"message\":\"no such model\"}}";

        AdvisorModelException failure = assertThrows(AdvisorModelException.class,
                () -> model(new Access(base, "fast/one", "")).ask(new PlainModel.Question("a", "b", 10, false), () -> false));

        assertTrue(failure.getMessage().contains("kennt die Adresse oder das Modell „fast/one“ nicht"), failure.getMessage());
    }

    @Test
    void openRoutersListGivesThePricesForAMillionTokens() {
        Map<String, ModelPrice> prices = ModelPrices.parse("{\"data\":["
                + "{\"id\":\"Vendor/Fast\",\"pricing\":{\"prompt\":\"0.00000015\",\"completion\":\"0.0000006\",\"request\":\"0\"}},"
                + "{\"id\":\"vendor/gift:free\",\"pricing\":{\"prompt\":\"0\",\"completion\":\"0\"}},"
                + "{\"id\":\"openrouter/auto\",\"pricing\":{\"prompt\":\"-1\",\"completion\":\"-1\"}},"
                + "{\"id\":\"vendor/silent\"},{\"id\":\"vendor/odd\",\"pricing\":{\"prompt\":\"?\",\"completion\":null}}]}");

        assertEquals(2, prices.size(), prices.toString());
        assertEquals(0.15, prices.get("vendor/fast").question(), 1e-9);
        assertEquals(0.6, prices.get("vendor/fast").answer(), 1e-9);
        assertTrue(prices.get("vendor/gift:free").free());
        assertTrue(ModelPrices.parse("{\"object\":\"list\"}").isEmpty());
    }

    @Test
    void conversationsWithAnAdvisorReportTheirCostToo() {
        OpenAiCompatibleAdvisorModel advisor = new OpenAiCompatibleAdvisorModel(() -> new Access(base, "fast/one", ""));
        List<String> spent = new ArrayList<>();
        advisor.meter((access, model, questionTokens, answerTokens, dollars) -> spent.add(model + " " + questionTokens + "+" + answerTokens + " " + dollars));

        advisor.reply(new AdvisorModel.Request("markt", "Du bist der Marktberater.", List.of(new AdvisorModel.Turn(true, "Und?"))), piece -> { }, () -> false);

        assertEquals(List.of("fast/one 120+14 4.2E-4"), spent);
    }

    @Test
    void aRowOfQuestionsLooksIntoKeePassOnceAndAChangedChoiceAppliesHalfAMinuteLater() {
        Instant[] now = {Instant.parse("2026-12-30T07:00:00Z")};
        Clock clock = new Clock() {
            @Override public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override public Instant instant() {
                return now[0];
            }
        };
        List<String> looked = new ArrayList<>();
        String[] chosen = {"fast/one"};
        PlainModel model = new OpenAiCompatiblePlainModel(() -> {
            looked.add(chosen[0]);
            return new Access(base, chosen[0], "");
        }, clock);

        model.offer(false);
        model.ask(new PlainModel.Question("a", "b", 10, false), () -> false);
        chosen[0] = "other/two";
        assertEquals("fast/one", model.offer(false).model());
        assertEquals(List.of("fast/one"), looked);
        now[0] = now[0].plusSeconds(31);
        assertEquals("other/two", model.offer(false).model());
        assertEquals(List.of("fast/one", "other/two"), looked);
    }
}
