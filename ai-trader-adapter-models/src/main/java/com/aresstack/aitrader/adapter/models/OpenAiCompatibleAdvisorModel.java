package com.aresstack.aitrader.adapter.models;

import com.aresstack.aitrader.application.advisors.AdvisorModel;
import com.aresstack.aitrader.application.advisors.AdvisorModelException;
import com.aresstack.aitrader.application.advisors.AdvisorWorker;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.ToolOffer;
import com.aresstack.aitrader.application.tools.ToolSchema;
import com.aresstack.askai.agent.model.port.ModelMessage;
import com.aresstack.askai.agent.model.port.OutputFormat;
import com.aresstack.askai.agent.model.port.ThinkingMode;
import com.aresstack.askai.agent.model.port.TokenUsage;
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
import java.util.function.Function;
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
 * application. Then nothing is left to the fast model's judgement: everything the user says goes to the worker
 * at once, the fast model only says one sentence meanwhile so the user is not left in silence, and the worker's
 * answer is passed on word for word. Tried first with the fast model deciding what to hand over: it answered
 * "I cannot put you through" itself. When the worker does not answer, the advisor says so; no model steps in.</p>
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

    private static final int CONNECT_MILLIS = 15_000;
    private static final int READ_MILLIS = 120_000;

    /** So many times in one answer a model may look something up before it has to speak. */
    private static final int MOST_ROUNDS = 10;
    private static final int MOST_RESULT = 12_000;

    /** Hears what every single question to the service cost, as far as the service says it. */
    public interface Meter {
        /**
         * @param model   the model that answered
         * @param dollars US dollars, NaN when the service did not say
         */
        void spent(Access access, String model, int questionTokens, int answerTokens, double dollars);
    }

    private final Supplier<Access> access;
    private final Function<Request, ToolOffer> desk;
    private final AdvisorWorker worker;
    private final OpenAiCompatibleModelProvider.ConnectionOpener connections;
    private volatile Meter meter = (service, model, questionTokens, answerTokens, dollars) -> { };

    /** @param access may block (the key comes from the vault); called on the thread that asks for a reply */
    public OpenAiCompatibleAdvisorModel(Supplier<Access> access) {
        this(access, null);
    }

    /** @param worker who does the thorough work of the advisors it takes, or null for the larger model always */
    public OpenAiCompatibleAdvisorModel(Supplier<Access> access, AdvisorWorker worker) {
        this(access, request -> ToolOffer.everything(List.of()), worker);
    }

    /** @param desk tools the models may call, all of them at once; asked for at every answer */
    public OpenAiCompatibleAdvisorModel(Supplier<Access> access, Supplier<List<DeskTool>> desk, AdvisorWorker worker) {
        this(access, request -> ToolOffer.everything(desk.get()), worker);
    }

    /**
     * @param desk the desk's tools the models may call, chosen for every answer; with them a model looks things up in
     *             the application and shows them, as often as it needs within one answer
     */
    public OpenAiCompatibleAdvisorModel(Supplier<Access> access, Function<Request, ToolOffer> desk, AdvisorWorker worker) {
        this.desk = desk;
        this.access = access;
        this.worker = worker;
        this.connections = OpenAiCompatibleModelProvider.PLAIN;
    }

    /** Who hears from now on what the conversations cost; called on the thread that asks. */
    public void meter(Meter meter) {
        this.meter = java.util.Objects.requireNonNull(meter, "meter");
    }

    @Override
    public String reply(Request request, Consumer<String> onText, BooleanSupplier cancelled) {
        String brief = request.brief();
        List<Turn> turns = request.turns();
        Access now = access.get();
        if (now == null || now.baseUrl().isEmpty() || now.model().isEmpty()) {
            throw new AdvisorModelException("Es ist noch kein Sprachmodell eingerichtet. Das geht in den "
                    + "Einstellungen unter „Zugänge“.");
        }
        List<ModelMessage> messages = new ArrayList<>();
        messages.add(ModelMessage.system(brief));
        for (Turn turn : turns) {
            messages.add(turn.user() ? ModelMessage.user(turn.text()) : ModelMessage.assistant(turn.text()));
        }
        AbortSignal abort = polled(cancelled);
        try {
            if (worker != null && worker.takes(request.advisorId())) return throughWorker(request, now, messages, onText, cancelled, abort);
            ToolOffer tools = desk.apply(request);
            messages.set(0, ModelMessage.system(instructions(brief, tools)));
            StringBuilder said = new StringBuilder();
            if (!now.twoModels()) {
                converse(now, now.model(), messages, tools, List.of(), onText, abort, said);
                return said.toString();
            }
            messages.set(0, ModelMessage.system(instructions(brief, tools) + "\n" + "Du führst das Gespräch und antwortest schnell. "
                    + "Einfache Fragen beantwortest du selbst, und was sich mit deinen Werkzeugen schnell nachsehen lässt, "
                    + "siehst du selbst nach. Braucht eine Frage gründliches Nachdenken, eine "
                    + "Abwägung, eine Analyse oder eine Auswertung in Python, dann sag zuerst einen einzigen kurzen Satz, dass du das genauer "
                    + "prüfst, und rufe danach das Werkzeug " + HAND_OVER + " auf."
                    + " Sein Ergebnis gibst du in deinen eigenen, kurzen Worten wieder."));
            ProviderCompletion first = converse(now, now.model(), messages, tools, List.of(HAND_OVER_TOOL), onText, abort, said);
            if (first.getToolCalls().isEmpty()) return said.toString();

            if (said.length() == 0) {
                // Not every model speaks before it calls a tool; the user is not left in silence.
                said.append(BRIDGE);
                onText.accept(BRIDGE);
            }
            onText.accept("\n\n");
            ToolCall handed = first.getToolCalls().stream().filter(call -> HAND_OVER.equals(call.getName())).findFirst().orElseThrow();
            String task = task(handed);
            List<ModelMessage> work = new ArrayList<>();
            work.add(ModelMessage.system(instructions(brief, tools) + "\n" + "Du bist hier das gründliche Modell im Hintergrund. Ein "
                    + "schnelleres Modell führt das Gespräch und gibt dein Ergebnis in eigenen Worten weiter. "
                    + "Bearbeite den Auftrag sorgfältig und antworte sachlich in höchstens zweihundert Wörtern."));
            for (Turn turn : turns) {
                work.add(turn.user() ? ModelMessage.user(turn.text()) : ModelMessage.assistant(turn.text()));
            }
            work.add(ModelMessage.user("Auftrag: " + task));
            // The thorough model looks things up as well; what it says on the way is not shown, only its result.
            StringBuilder worked = new StringBuilder();
            converse(now, now.workModel(), work, tools, List.of(), piece -> { }, abort, worked);
            String result = worked.toString();

            messages.add(ModelMessage.assistant(first.getContent(), null, first.getToolCalls()));
            boolean answered = false;
            for (ToolCall call : first.getToolCalls()) {
                boolean theOne = call == handed && !answered;
                messages.add(ModelMessage.toolResult(call.getName(), call.getId(),
                        theOne ? result : "Nicht ausgeführt: neben einer Übergabe wird nichts anderes aufgerufen."));
                answered |= theOne;
            }
            StringBuilder closing = new StringBuilder();
            converse(now, now.model(), messages, tools, List.of(), onText, abort, closing);
            String spoken = closing.toString();
            if (spoken.isBlank()) {
                // The leading model said nothing more: the result itself is the answer.
                spoken = result == null ? "" : result;
                if (!spoken.isBlank()) onText.accept(spoken);
            }
            return said + "\n\n" + spoken.strip();
        } catch (ProviderException failure) {
            throw new AdvisorModelException(explain(failure, now));
        }
    }

    /**
     * The worker answers: what the user said last is on its way to the worker before the fast model has said its
     * one sentence, and the worker's answer follows as it is.
     */
    private String throughWorker(Request request, Access now, List<ModelMessage> messages, Consumer<String> onText,
                                 BooleanSupplier cancelled, AbortSignal abort) {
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

        messages.set(0, ModelMessage.system(request.brief() + "\n" + "Hinter dir arbeitet Claude, der dieses Programm "
                + "mit dem Nutzer entwickelt. Alles, was der Nutzer sagt, geht an ihn, und er antwortet gleich selbst. "
                + "Deine einzige Aufgabe jetzt: ein einziger kurzer Satz, der zeigt, dass du verstanden hast, worum es "
                + "geht, und dass Claude sich darum kümmert. Beantworte nichts selbst und stelle keine Rückfrage."));
        String bridge = "";
        try {
            String sentence = chat(now, now.model(), messages, List.of(), onText, abort).getContent();
            bridge = sentence == null ? "" : sentence.strip();
        } catch (ProviderException silent) {
            // Without the fast model the sentence in between is missing; the worker's answer still comes.
        }
        if (!bridge.isEmpty()) onText.accept("\n\n");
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

    /** The advisor's brief, and how to work with the tools it has right now. */
    private static String instructions(String brief, ToolOffer tools) {
        String guide = tools.guide();
        return guide.isEmpty() ? brief : brief + "\n" + guide;
    }

    /**
     * One model's turn with the desk's tools: it may call them, gets their results and goes on, until it answers
     * without a call, calls one of the {@code extra} tools (which the caller answers), or has used up its rounds.
     * What it says in every round is added to {@code said}, rounds apart by an empty line.
     *
     * @param messages the conversation; the calls and results of this turn are appended to it
     * @return the last completion; its tool calls are empty unless one of them is an extra tool
     */
    private ProviderCompletion converse(Access now, String model, List<ModelMessage> messages, ToolOffer tools,
                                        List<ToolDefinition> extra, Consumer<String> onText, AbortSignal abort,
                                        StringBuilder said) throws ProviderException {
        int rounds = 0;
        while (true) {
            // Asked for anew in every round: a topic the model opened brings its tools along.
            List<DeskTool> open = tools.tools();
            List<ToolDefinition> offered = new ArrayList<>(extra);
            for (DeskTool tool : open) offered.add(new ToolDefinition(tool.name(), tool.description(), ToolSchema.of(tool)));
            boolean[] spoke = {false};
            boolean later = said.length() > 0;
            ProviderCompletion answer = chat(now, model, messages, rounds < MOST_ROUNDS ? offered : List.of(), piece -> {
                if (!spoke[0] && later) onText.accept("\n\n");
                spoke[0] = true;
                onText.accept(piece);
            }, abort);
            String content = answer.getContent() == null ? "" : answer.getContent().strip();
            if (!content.isEmpty()) said.append(said.length() > 0 ? "\n\n" : "").append(content);
            List<ToolCall> calls = answer.getToolCalls();
            if (calls.isEmpty() || abort.isAborted()) return answer;
            for (ToolCall call : calls) {
                if (extra.stream().anyMatch(tool -> tool.getName().equals(call.getName()))) return answer;
            }
            messages.add(ModelMessage.assistant(answer.getContent(), null, calls));
            for (ToolCall call : calls) messages.add(ModelMessage.toolResult(call.getName(), call.getId(), run(tools, call)));
            // Opening a topic is no looking up yet; it takes none of the rounds away.
            boolean onlyOpened = calls.stream().allMatch(call -> ToolOffer.OPEN.equals(call.getName())) && tools.tools().size() > open.size();
            if (!onlyOpened) rounds++;
        }
    }

    /** Runs one call; whatever goes wrong is told to the model in words, so it can try another way or say so. */
    private static String run(ToolOffer tools, ToolCall call) {
        try {
            java.util.Map<String, Object> arguments = new java.util.LinkedHashMap<>();
            String json = call.getArgumentsJson();
            if (json != null && !json.isBlank()) {
                var parsed = com.google.gson.JsonParser.parseString(json);
                if (parsed.isJsonObject()) arguments = arguments(parsed.getAsJsonObject(), tools.parameters(call.getName()));
            }
            DeskToolResult result = tools.call(call.getName(), arguments);
            String text = result instanceof DeskToolResult.Text words ? words.text()
                    : "Ein Bild: " + ((DeskToolResult.Picture) result).caption();
            return text.length() > MOST_RESULT ? text.substring(0, MOST_RESULT) + "\n… (gekürzt)" : text;
        } catch (Exception failure) {
            return "Fehler: " + (failure.getMessage() == null || failure.getMessage().isBlank()
                    ? failure.getClass().getSimpleName() : failure.getMessage());
        }
    }

    /** A value as a tool takes it: a list as its entries, anything else that is not simple as JSON text. */
    private static Object value(com.google.gson.JsonElement given, DeskTool.Kind kind) {
        com.google.gson.JsonElement value = kind == DeskTool.Kind.LIST ? list(given) : given;
        if (value.isJsonArray() && kind == DeskTool.Kind.LIST) {
            List<Object> entries = new ArrayList<>();
            for (var entry : value.getAsJsonArray()) entries.add(entry.isJsonObject() ? arguments(entry.getAsJsonObject(), List.of()) : value(entry, null));
            return entries;
        }
        if (!value.isJsonPrimitive()) return value.toString();
        if (value.getAsJsonPrimitive().isBoolean()) return value.getAsBoolean();
        if (value.getAsJsonPrimitive().isNumber()) return value.getAsDouble();
        return value.getAsString();
    }

    /** Some models write a list as its text; then the list in it is meant. */
    private static com.google.gson.JsonElement list(com.google.gson.JsonElement given) {
        if (!given.isJsonPrimitive() || !given.getAsString().strip().startsWith("[")) return given;
        try {
            return com.google.gson.JsonParser.parseString(given.getAsString());
        } catch (com.google.gson.JsonParseException noList) {
            return given;
        }
    }

    private static java.util.Map<String, Object> arguments(com.google.gson.JsonObject given, List<DeskTool.Parameter> parameters) {
        java.util.Map<String, Object> arguments = new java.util.LinkedHashMap<>();
        for (var entry : given.entrySet()) {
            if (entry.getValue().isJsonNull()) continue;
            DeskTool.Kind kind = parameters.stream().filter(parameter -> parameter.name().equals(entry.getKey())).map(DeskTool.Parameter::kind)
                    .findFirst().orElse(null);
            arguments.put(entry.getKey(), value(entry.getValue(), kind));
        }
        return arguments;
    }

    private ProviderCompletion chat(Access access, String model, List<ModelMessage> messages, List<ToolDefinition> tools,
                                    Consumer<String> onText, AbortSignal abort) throws ProviderException {
        ProviderCall call = new ProviderCall("advisor", model, messages, tools, OutputFormat.text(),
                ThinkingMode.DEFAULT, ThinkingMode.DEFAULT, null, 0, 0, null, null, abort);
        ProviderCompletion answer = provider(access, 2, connections).chat(access.baseUrl(), call, new ProviderStream() {
            @Override public void onThinkingDelta(String delta) {
                // What a model thinks before it answers is neither shown nor spoken.
            }

            @Override public void onContentDelta(String delta) {
                if (delta != null && !delta.isEmpty()) onText.accept(delta);
            }
        });
        TokenUsage usage = answer.getUsage();
        meter.spent(access, model, usage.getPromptTokens(), usage.getOutputTokens(), usage.getCost());
        return answer;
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

    static OpenAiCompatibleModelProvider provider(Access access, int retries,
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
    static AbortSignal polled(BooleanSupplier cancelled) {
        return new AbortSignal() {
            @Override public boolean isAborted() {
                return cancelled != null && cancelled.getAsBoolean();
            }

            @Override public void onAbort(Runnable action) {
            }
        };
    }

    /** The provider's messages are English and written for AskAI's settings; say the common ones in German. */
    static String explain(ProviderException failure, Access access) {
        String message = failure.getMessage() == null ? "" : failure.getMessage();
        if (message.contains("no API key is set")) {
            return "Der Dienst verlangt einen Schlüssel, und in KeePass habe ich keinen gefunden. Öffne KeePass oder füge "
                    + "ihn in den Einstellungen unter „Zugänge“ ein.";
        }
        if (message.contains("refused the API key")) {
            return "Der Dienst lehnt den Schlüssel ab. Einen neuen fügst du in den Einstellungen unter „Zugänge“ ein.";
        }
        if (message.contains("HTTP 404")) {
            return "Der Dienst kennt die Adresse oder das Modell „" + access.model() + "“ nicht. Prüfe beides im "
                    + "Menü „…“ der Berater unter „Einstellungen“.";
        }
        if (message.contains("rate limiting")) return "Der Dienst bremst gerade (zu viele Anfragen). Versuch es gleich noch einmal.";
        if (message.contains("aborted")) return "Die Antwort wurde abgebrochen.";
        return "Das Sprachmodell hat nicht geantwortet: " + message;
    }
}
