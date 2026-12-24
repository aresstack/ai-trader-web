package com.aresstack.aitrader.adapter.models;

import com.aresstack.aitrader.application.advisors.AdvisorModel;
import com.aresstack.aitrader.application.advisors.AdvisorModelException;
import com.aresstack.askai.agent.model.port.ModelMessage;
import com.aresstack.askai.agent.model.port.OutputFormat;
import com.aresstack.askai.agent.model.port.ThinkingMode;
import com.aresstack.askai.modelport.provider.AbortSignal;
import com.aresstack.askai.modelport.provider.OpenAiCompatibleModelProvider;
import com.aresstack.askai.modelport.provider.ProviderCall;
import com.aresstack.askai.modelport.provider.ProviderException;
import com.aresstack.askai.modelport.provider.ProviderStream;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * An advisor's model at a service that speaks the OpenAI chat-completions protocol, e.g. OpenRouter or a local
 * Ollama. The address, the model and the key are asked for at every call, so a change of the settings applies to
 * the next answer. The key travels only in the request's authorization header.
 */
public final class OpenAiCompatibleAdvisorModel implements AdvisorModel {
    /**
     * Where and what to ask.
     *
     * @param key the API key; empty for a service that needs none (a local Ollama)
     */
    public record Access(String baseUrl, String model, String key) {
        public Access {
            baseUrl = baseUrl == null ? "" : baseUrl.strip();
            model = model == null ? "" : model.strip();
            key = key == null ? "" : key.strip();
        }

        @Override public String toString() {
            return "Access[" + baseUrl + ", " + model + "]"; // never the key
        }
    }

    private static final int CONNECT_MILLIS = 15_000;
    private static final int READ_MILLIS = 120_000;

    private final Supplier<Access> access;
    private final OpenAiCompatibleModelProvider.ConnectionOpener connections;

    /** @param access may block (the key comes from the vault); called on the thread that asks for a reply */
    public OpenAiCompatibleAdvisorModel(Supplier<Access> access) {
        this(access, OpenAiCompatibleModelProvider.PLAIN);
    }

    OpenAiCompatibleAdvisorModel(Supplier<Access> access, OpenAiCompatibleModelProvider.ConnectionOpener connections) {
        this.access = access;
        this.connections = connections;
    }

    @Override
    public String reply(String brief, List<Turn> turns, Consumer<String> onText, BooleanSupplier cancelled) {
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
        ProviderCall call = new ProviderCall("advisor", now.model(), messages, List.of(), OutputFormat.text(),
                ThinkingMode.DEFAULT, ThinkingMode.DEFAULT, null, 0, 0, null, null, polled(cancelled));
        try {
            return provider(now, 2, connections).chat(now.baseUrl(), call, new ProviderStream() {
                @Override public void onThinkingDelta(String delta) {
                    // What the model thinks before it answers is neither shown nor spoken.
                }

                @Override public void onContentDelta(String delta) {
                    if (delta != null && !delta.isEmpty()) onText.accept(delta);
                }
            }).getContent();
        } catch (ProviderException failure) {
            throw new AdvisorModelException(explain(failure, now));
        }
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
