package com.aresstack.aitrader.adapter.models;

import com.aresstack.aitrader.application.advisors.AdvisorModel;
import com.aresstack.aitrader.application.advisors.AdvisorModelException;
import com.aresstack.aitrader.application.advisors.AdvisorWorker;
import com.aresstack.askai.agent.model.port.ModelMessage;
import com.aresstack.askai.agent.model.port.OutputFormat;
import com.aresstack.askai.agent.model.port.ThinkingMode;
import com.aresstack.askai.agent.model.port.ToolCall;
import com.aresstack.askai.agent.model.port.ToolDefinition;
import com.aresstack.askai.modelport.provider.AbortSignal;
import com.aresstack.askai.modelport.provider.OpenAiCompatibleModelProvider;
import com.aresstack.askai.modelport.provider.ProviderCall;
import com.aresstack.askai.modelport.provider.ProviderCompletion;
import com.aresstack.askai.modelport.provider.ProviderException;
import com.aresstack.askai.modelport.provider.ProviderStream;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * An advisor's models at a service that speaks the OpenAI chat-completions protocol, e.g. OpenRouter or a local
 * Ollama. The address, the models and the key are asked for at every call, so a change of the settings applies to
 * the next answer. The key travels only in the request's authorization header.
 *
 * <p>Two models share the work when a second one is chosen. The fast one leads the conversation and answers what
 * it can itself. What needs thorough thought it hands to the second, larger model through the one tool it is
 * offered: it first says a short sentence so the user is not left in silence, the larger model works on the task,
 * and the fast one then says the result in its own short words. Without a second model the first answers alone.</p>
 *
 * <p>An {@link AdvisorWorker} can take the larger model's place for an advisor, e.g. an assistant outside the
 * application. Then no model takes part in that advisor's answers: everything the user says goes to the worker
 * and its answer is passed on word for word, after a plain "one moment" when it takes longer than a few seconds.
 * Tried first with the fast model deciding what to hand over (it answered "I cannot put you through" itself),
 * then with the fast model saying a sentence in between (the user found two voices answering odd). When the
 * worker does not answer, the advisor says so; no model steps in.</p>
 */
public final class OpenAiCompatibleAdvisorModel implements AdvisorModel {
    /**
     * Where and what to ask.
     *
     * @param model     the model that leads the conversation
     * @param workModel the model thorough work is handed to; empty when the first does everything alone
     * @param key       the API key; empty for a service that needs none (a local Ollama)
     */
    public record Access(String baseUrl, String model, String workModel, String key) {
        public Access {
            baseUrl = baseUrl == null ? "" : baseUrl.strip();
            model = model == null ? "" : model.strip();
            workModel = workModel == null ? "" : workModel.strip();
            key = key == null ? "" : key.strip();
        }

        /** One model for everything. */
        public Access(String baseUrl, String model, String key) {
            this(baseUrl, model, "", key);
        }

        boolean twoModels() {
            return !workModel.isEmpty() && !workModel.equals(model);
        }

        @Override public String toString() {
            return "Access[" + baseUrl + ", " + model + (workModel.isEmpty() ? "" : ", " + workModel) + "]"; // never the key
        }
    }

    /** The one tool of the leading model: hand a task to the larger model. */
    static final String HAND_OVER = "gruendlich_pruefen";
    private static final ToolDefinition HAND_OVER_TOOL = new ToolDefinition(HAND_OVER,
            "Übergibt eine Aufgabe an das größere, gründlichere Modell und liefert dessen Ergebnis. Für Abwägungen, "
                    + "Analysen, mehrstufige Überlegungen und alles, was mehr als eine schnelle Antwort braucht.",
            "{\"type\":\"object\",\"properties\":{\"auftrag\":{\"type\":\"string\",\"description\":"
                    + "\"Die Aufgabe in ganzen Sätzen, mit allem, was das andere Modell dafür wissen muss.\"}},"
                    + "\"required\":[\"auftrag\"]}");
    private static final String BRIDGE = "Einen Moment, das sehe ich mir genauer an.";
    static final String WAIT = "Einen Moment.";

    private static final int CONNECT_MILLIS = 15_000;
    private static final int READ_MILLIS = 120_000;

    private final Supplier<Access> access;
    private final AdvisorWorker worker;
    /** How long a worker may take before the user hears "one moment". */
    private final long patienceMillis;
    private final OpenAiCompatibleModelProvider.ConnectionOpener connections;

    /** @param access may block (the key comes from the vault); called on the thread that asks for a reply */
    public OpenAiCompatibleAdvisorModel(Supplier<Access> access) {
        this(access, null);
    }

    /** @param worker who does the thorough work of the advisors it takes, or null for the larger model always */
    public OpenAiCompatibleAdvisorModel(Supplier<Access> access, AdvisorWorker worker) {
        this(access, worker, 4_000);
    }

    OpenAiCompatibleAdvisorModel(Supplier<Access> access, AdvisorWorker worker, long patienceMillis) {
        this.access = access;
        this.worker = worker;
        this.patienceMillis = patienceMillis;
        this.connections = OpenAiCompatibleModelProvider.PLAIN;
    }

    @Override
    public String reply(Request request, Consumer<String> onText, BooleanSupplier cancelled) {
        // The worker needs neither a model nor the key.
        if (worker != null && worker.takes(request.advisorId())) return throughWorker(request, onText, cancelled);
        String brief = request.brief();
        List<Turn> turns = request.turns();
        Access now = access.get();
        if (now == null || now.baseUrl().isEmpty() || now.model().isEmpty()) {
            throw new AdvisorModelException("Es ist noch kein Sprachmodell eingerichtet. Über das Zahnrad oben "
                    + "im Assistenten wählst du Adresse und Modell.");
        }
        List<ModelMessage> messages = new ArrayList<>();
        messages.add(ModelMessage.system(brief));
        for (Turn turn : turns) {
            messages.add(turn.user() ? ModelMessage.user(turn.text()) : ModelMessage.assistant(turn.text()));
        }
        AbortSignal abort = polled(cancelled);
        try {
            if (!now.twoModels()) return chat(now, now.model(), messages, List.of(), onText, abort).getContent();
            messages.set(0, ModelMessage.system(brief + "\n" + "Du führst das Gespräch und antwortest schnell. "
                    + "Einfache Fragen beantwortest du selbst. Braucht eine Frage gründliches Nachdenken, eine "
                    + "Abwägung oder eine Analyse, dann sag zuerst einen einzigen kurzen Satz, dass du das genauer "
                    + "prüfst, und rufe danach das Werkzeug " + HAND_OVER + " auf."
                    + " Sein Ergebnis gibst du in deinen eigenen, kurzen Worten wieder."));
            ProviderCompletion first = chat(now, now.model(), messages, List.of(HAND_OVER_TOOL), onText, abort);
            if (first.getToolCalls().isEmpty()) return first.getContent();

            StringBuilder said = new StringBuilder(first.getContent() == null ? "" : first.getContent().strip());
            if (said.length() == 0) {
                // Not every model speaks before it calls a tool; the user is not left in silence.
                said.append(BRIDGE);
                onText.accept(BRIDGE);
            }
            onText.accept("\n\n");
            String task = task(first.getToolCalls().get(0));
            List<ModelMessage> work = new ArrayList<>();
            work.add(ModelMessage.system(brief + "\n" + "Du bist hier das gründliche Modell im Hintergrund. Ein "
                    + "schnelleres Modell führt das Gespräch und gibt dein Ergebnis in eigenen Worten weiter. "
                    + "Bearbeite den Auftrag sorgfältig und antworte sachlich in höchstens zweihundert Wörtern."));
            for (Turn turn : turns) {
                work.add(turn.user() ? ModelMessage.user(turn.text()) : ModelMessage.assistant(turn.text()));
            }
            work.add(ModelMessage.user("Auftrag: " + task));
            String result = chat(now, now.workModel(), work, List.of(), piece -> { }, abort).getContent();

            messages.add(ModelMessage.assistant(first.getContent(), null, first.getToolCalls()));
            boolean answered = false;
            for (ToolCall call : first.getToolCalls()) {
                messages.add(ModelMessage.toolResult(call.getName(), call.getId(),
                        answered ? "Nur der erste Auftrag wurde bearbeitet." : result));
                answered = true;
            }
            String spoken = chat(now, now.model(), messages, List.of(HAND_OVER_TOOL), onText, abort).getContent();
            if (spoken == null || spoken.isBlank()) {
                // The leading model said nothing more: the result itself is the answer.
                spoken = result == null ? "" : result;
                if (!spoken.isBlank()) onText.accept(spoken);
            }
            return said + "\n\n" + spoken.strip();
        } catch (ProviderException failure) {
            throw new AdvisorModelException(explain(failure, now));
        }
    }

    /** The worker answers: what the user said last goes to it, and its answer is passed on as it is. */
    private String throughWorker(Request request, Consumer<String> onText, BooleanSupplier cancelled) {
        List<Turn> turns = request.turns();
        String said = "";
        for (Turn turn : turns) {
            if (turn.user()) said = turn.text();
        }
        String task = said;
        java.util.concurrent.CompletableFuture<String> result = new java.util.concurrent.CompletableFuture<>();
        Thread working = new Thread(() -> {
            try {
                result.complete(worker.work(request, task, cancelled));
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        }, "advisor-worker-" + request.advisorId());
        working.setDaemon(true);
        working.start();

        // No model speaks in between: tried with a sentence from the fast model, and the user found it odd that
        // "first the first model answers and then you". Only when the answer takes longer, a plain "one moment".
        String bridge = "";
        try {
            result.get(patienceMillis, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.TimeoutException stillWorking) {
            bridge = WAIT;
            onText.accept(WAIT);
            onText.accept("\n\n");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException failed) {
            // Reported below, where the result is taken.
        }
        String answer;
        try {
            answer = result.join();
        } catch (java.util.concurrent.CompletionException failed) {
            if (failed.getCause() instanceof AdvisorModelException known) throw known;
            throw new AdvisorModelException("Die Arbeit ist abgebrochen: " + failed.getCause());
        }
        onText.accept(answer);
        return bridge.isEmpty() ? answer : bridge + "\n\n" + answer;
    }

    private ProviderCompletion chat(Access access, String model, List<ModelMessage> messages, List<ToolDefinition> tools,
                                    Consumer<String> onText, AbortSignal abort) throws ProviderException {
        ProviderCall call = new ProviderCall("advisor", model, messages, tools, OutputFormat.text(),
                ThinkingMode.DEFAULT, ThinkingMode.DEFAULT, null, 0, 0, null, null, abort);
        return provider(access, 2, connections).chat(access.baseUrl(), call, new ProviderStream() {
            @Override public void onThinkingDelta(String delta) {
                // What a model thinks before it answers is neither shown nor spoken.
            }

            @Override public void onContentDelta(String delta) {
                if (delta != null && !delta.isEmpty()) onText.accept(delta);
            }
        });
    }

    /** The task of a hand-over; the arguments as they are when the model did not keep to the schema. */
    private static String task(ToolCall call) {
        try {
            var arguments = com.google.gson.JsonParser.parseString(call.getArgumentsJson());
            if (arguments.isJsonObject() && arguments.getAsJsonObject().has("auftrag")) {
                return arguments.getAsJsonObject().get("auftrag").getAsString();
            }
        } catch (RuntimeException unreadable) {
            // fall through
        }
        return call.getArgumentsJson();
    }

    /** The ids of the models the service offers, for the settings. */
    public static List<String> models(Access access) {
        try {
            List<String> names = provider(access, 0, OpenAiCompatibleModelProvider.PLAIN).modelNames(access.baseUrl());
            List<String> sorted = new ArrayList<>(names == null ? List.of() : names);
            sorted.sort(String.CASE_INSENSITIVE_ORDER);
            return sorted;
        } catch (ProviderException failure) {
            throw new AdvisorModelException(explain(failure, access));
        }
    }

    private static OpenAiCompatibleModelProvider provider(Access access, int retries,
                                                          OpenAiCompatibleModelProvider.ConnectionOpener connections) {
        return new OpenAiCompatibleModelProvider(new OpenAiCompatibleModelProvider.Settings() {
            @Override public int defaultCapacity() {
                return 4;
            }

            @Override public int contextTokens(String model) {
                return 1;
            }

            @Override public int connectTimeoutMillis() {
                return CONNECT_MILLIS;
            }

            @Override public int readTimeoutMillis() {
                return READ_MILLIS;
            }

            @Override public int retries() {
                return retries;
            }

            @Override public char[] apiKey() {
                return access.key().isEmpty() ? null : access.key().toCharArray();
            }
        }, connections);
    }

    /** The provider asks between chunks; nothing has to be closed from outside. */
    private static AbortSignal polled(BooleanSupplier cancelled) {
        return new AbortSignal() {
            @Override public boolean isAborted() {
                return cancelled != null && cancelled.getAsBoolean();
            }

            @Override public void onAbort(Runnable action) {
            }
        };
    }

    /** The provider's messages are English and written for AskAI's settings; say the common ones in German. */
    private static String explain(ProviderException failure, Access access) {
        String message = failure.getMessage() == null ? "" : failure.getMessage();
        if (message.contains("no API key is set")) {
            return "Der Dienst verlangt einen Schlüssel, und in KeePass habe ich keinen gefunden. Lege ihn über das "
                    + "Zahnrad oben im Assistenten ab oder entsperre KeePass.";
        }
        if (message.contains("refused the API key")) {
            return "Der Dienst lehnt den Schlüssel ab. Prüfe den Eintrag in KeePass.";
        }
        if (message.contains("HTTP 404")) {
            return "Der Dienst kennt die Adresse oder das Modell „" + access.model() + "“ nicht. Prüfe beides über "
                    + "das Zahnrad oben im Assistenten.";
        }
        if (message.contains("rate limiting")) return "Der Dienst bremst gerade (zu viele Anfragen). Versuch es gleich noch einmal.";
        if (message.contains("aborted")) return "Die Antwort wurde abgebrochen.";
        return "Das Sprachmodell hat nicht geantwortet: " + message;
    }
}
