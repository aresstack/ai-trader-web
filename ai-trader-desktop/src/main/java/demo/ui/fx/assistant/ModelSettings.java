package demo.ui.fx.assistant;

import com.aresstack.aitrader.adapter.models.OpenAiCompatibleAdvisorModel.Access;
import com.aresstack.aitrader.adapter.models.OpenRouterCredits;
import com.aresstack.aitrader.application.port.AccessKeyVault;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import demo.ui.fx.workspace.AtomicFiles;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Which language models the advisors answer with: the address of a service that speaks the OpenAI chat-completions
 * protocol, the fast model that leads the conversation, the larger one thorough work is handed to, and the title
 * of the KeePass entry that holds the key. The key lives in KeePass only; the file never holds it. Without a
 * model for the conversation the advisors have none; without one for the work the first does everything alone.
 */
public final class ModelSettings {
    public static final String DEFAULT_ADDRESS = "https://openrouter.ai/api/v1";
    /** Title of the KeePass entry unless the user chose another one. */
    public static final String DEFAULT_ENTRY = "OpenRouter";

    /** Title of the KeePass entry with the management key that may read the credit at OpenRouter. */
    public static final String CREDIT_ENTRY = "OpenRouter Guthaben";

    /**
     * Fast models to lead the conversation, best first. Seen with tool calls in OpenRouter's list on 2026-12-23;
     * one is only proposed when the service the user chose really offers it. How fast they answer is not
     * measured here.
     */
    public static final java.util.List<String> RECOMMENDED_TALK = java.util.List.of(
            "anthropic/claude-haiku-5.5", "mistralai/mistral-5-flash");
    /** Large models for thorough work, best first; from the same list on the same day. */
    public static final java.util.List<String> RECOMMENDED_WORK = java.util.List.of(
            "anthropic/claude-sonnet-5.6", "anthropic/claude-opus-5.6", "openai/gpt-6.3-astra");

    /** The recommended models the service offers, in the order of the recommendation. */
    public static java.util.List<String> recommendedAmong(java.util.List<String> offered, java.util.List<String> recommended) {
        return recommended.stream().filter(offered::contains).toList();
    }

    /**
     * Whether Claude does the research advisor's work. Named anew when the advisor learned to calculate itself: a choice
     * made before that would keep it from doing so.
     */
    private static final String OUTSIDE = "researchByClaude";

    /** What the file holds. */
    public record Choice(String address, String entry, String model, String workModel, boolean outsideResearch) {
        /** The choice as it is kept: without a service or an entry it is the usual one. */
        public static Choice of(String address, String entry, String model, String workModel, boolean outsideResearch) {
            return new Choice(address == null || address.isBlank() ? DEFAULT_ADDRESS : address.strip(),
                    entry == null || entry.isBlank() ? DEFAULT_ENTRY : entry.strip(), model == null ? "" : model.strip(),
                    workModel == null ? "" : workModel.strip(), outsideResearch);
        }

        public boolean complete() {
            return !address.isBlank() && !model.isBlank();
        }
    }

    private final Path file;
    private final AccessKeyVault vault;
    private final Object io = new Object();
    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private volatile java.util.function.BiFunction<String, String, OpenRouterCredits.Reading> creditSource = OpenRouterCredits::read;

    public ModelSettings(Path file, AccessKeyVault vault) {
        this.file = file;
        this.vault = vault;
    }

    /** The choice as stored; reads only the file, so it may be called on the UI thread. */
    public Choice get() {
        JsonNode node = document();
        return new Choice(node.path("address").asText(DEFAULT_ADDRESS).strip(),
                node.path("keePassEntry").asText(DEFAULT_ENTRY).strip(), node.path("model").asText("").strip(),
                node.path("workModel").asText("").strip(), node.path(OUTSIDE).asBoolean(false));
    }

    /**
     * The models the user marked with the star, which stand first in every model list. Until a star was ever
     * clicked these are the recommended ones, so they stand first from the beginning and can be taken away
     * like any other. Reads only the file.
     */
    public java.util.List<String> favourites() {
        JsonNode marked = document().path("favourites");
        if (!marked.isArray()) {
            java.util.List<String> recommended = new java.util.ArrayList<>(RECOMMENDED_TALK);
            recommended.addAll(RECOMMENDED_WORK);
            return recommended;
        }
        java.util.List<String> names = new java.util.ArrayList<>();
        marked.forEach(name -> names.add(name.asText()));
        return names;
    }

    /** Keeps the marked models; everything else in the file stays as it is. */
    public void saveFavourites(java.util.Collection<String> names) {
        synchronized (io) {
            ObjectNode document = document() instanceof ObjectNode stored ? stored : json.createObjectNode();
            var marked = document.putArray("favourites");
            names.stream().sorted(String.CASE_INSENSITIVE_ORDER).forEach(marked::add);
            write(document);
        }
    }

    /** The choice with its key from KeePass; asks KeePass, so not on the UI thread. */
    public Access access() {
        Choice choice = get();
        return new Access(choice.address(), choice.model(), choice.workModel(), key(choice.entry()));
    }

    /** The key of the entry, or empty when KeePass is locked, not paired or has no such entry. Not on the UI thread. */
    public String key(String entry) {
        return vault.read(entry == null || entry.isBlank() ? DEFAULT_ENTRY : entry.strip()).orElse("");
    }

    /** The same with the reason when there is no key. Not on the UI thread. */
    public AccessKeyVault.Finding find(String entry) {
        return vault.find(entry == null || entry.isBlank() ? DEFAULT_ENTRY : entry.strip());
    }

    /**
     * Takes the best recommended model for whatever has none yet, so that the advisors answer as soon as there is a
     * key. What the user chose stays, and a service that offers none of them leaves the choice open.
     */
    public void chooseRecommended(java.util.List<String> offered) {
        Choice now = get();
        String talk = now.model().isBlank() ? first(offered, RECOMMENDED_TALK) : now.model();
        String work = now.workModel().isBlank() && now.model().isBlank() ? first(offered, RECOMMENDED_WORK) : now.workModel();
        if (!talk.equals(now.model()) || !work.equals(now.workModel())) {
            save(now.address(), now.entry(), talk, work, now.outsideResearch(), "");
        }
    }

    private static String first(java.util.List<String> offered, java.util.List<String> recommended) {
        return recommendedAmong(offered, recommended).stream().findFirst().orElse("");
    }

    /** Whether the chosen service is OpenRouter, whose credit can be asked; reads only the file. */
    public boolean creditsOffered() {
        return OpenRouterCredits.offeredBy(get().address());
    }

    /**
     * The credit at OpenRouter, asked with the management key of the entry {@link #CREDIT_ENTRY}. Asks KeePass
     * and the service, so not on the UI thread.
     */
    public OpenRouterCredits.Reading credits() {
        return creditSource.apply(get().address(), vault.read(CREDIT_ENTRY).orElse(""));
    }

    /**
     * Keeps a management key in KeePass, once OpenRouter told the credit with it. Not on the UI thread.
     *
     * @return what OpenRouter answered to the key; it is stored only when the credit is known
     * @throws IllegalStateException with a message for the user when KeePass cannot store the key
     */
    public OpenRouterCredits.Reading storeCreditKey(String key) {
        String secret = key == null ? "" : key.strip();
        OpenRouterCredits.Reading reading = creditSource.apply(get().address(), secret);
        if (reading.known()) vault.store(CREDIT_ENTRY, "https://openrouter.ai", secret);
        return reading;
    }

    /** Replace who is asked for the credit, for tests. */
    public void creditsFrom(java.util.function.BiFunction<String, String, OpenRouterCredits.Reading> other) {
        creditSource = other;
    }

    /** The titles of the KeePass entries to choose from; empty when KeePass cannot be asked. Not on the UI thread. */
    public java.util.List<String> entries() {
        return vault.titles();
    }

    /**
     * Stores address, entry title, the two models and whether the research advisor's work goes to an outside
     * assistant in the file, and the key in KeePass. An empty key changes nothing in
     * KeePass: it is then read from the named entry, which may have been created in KeePass by hand.
     *
     * @throws IllegalStateException with a message for the user when KeePass cannot store the key; nothing is
     *                               saved then
     */
    public void save(String address, String entry, String model, String workModel, boolean outsideResearch, String key) {
        Choice choice = Choice.of(address, entry, model, workModel, outsideResearch);
        String secret = key == null ? "" : key.strip();
        synchronized (io) {
            if (!secret.isEmpty()) vault.store(choice.entry(), choice.address(), secret);
            // The marked models are kept in the same file and are not part of this choice.
            ObjectNode document = document() instanceof ObjectNode stored ? stored : json.createObjectNode();
            document.put("address", choice.address()).put("keePassEntry", choice.entry())
                    .put("model", choice.model()).put("workModel", choice.workModel())
                    .put(OUTSIDE, choice.outsideResearch()).remove("outsideResearch");
            write(document);
        }
    }

    private void write(ObjectNode document) {
        try {
            Files.createDirectories(file.getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, json.writeValueAsString(document));
            AtomicFiles.replace(temporary, file);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private JsonNode document() {
        if (!Files.exists(file)) return json.createObjectNode();
        try {
            return json.readTree(Files.readString(file));
        } catch (IOException | RuntimeException unreadable) {
            return json.createObjectNode();
        }
    }
}
