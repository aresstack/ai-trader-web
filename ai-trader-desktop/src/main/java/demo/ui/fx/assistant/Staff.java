package demo.ui.fx.assistant;

import com.aresstack.aitrader.adapter.models.OpenAiCompatibleAdvisorModel;
import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorDesk;
import com.aresstack.aitrader.application.advisors.AdvisorModel;
import com.aresstack.aitrader.application.advisors.AdvisorModelException;
import com.aresstack.aitrader.application.advisors.AdvisorReplies;
import com.aresstack.aitrader.application.advisors.AdvisorTools;
import com.aresstack.aitrader.application.advisors.AdvisorWorker;
import com.aresstack.aitrader.application.advisors.OutsideWork;
import com.aresstack.aitrader.adapter.hermes.HermesSpeech;
import demo.ui.fx.connection.AccessKeys;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.function.BooleanSupplier;

/**
 * The one staff of the running application. The assistant window shows its conversations, and the desk's tools
 * post into them, so an advisor answered from outside the application appears in the same place as the others.
 * Until {@link #install} named the settings, the advisors have no model; previews and tests stay that way.
 */
public final class Staff {
    private static final AdvisorDesk DESK = new AdvisorDesk(Advisor.staff(), Clock.systemUTC());
    private static volatile VoiceSettings voices;
    // Ear and voice inside this application: nothing is opened before somebody speaks or listens.
    private static final HermesSpeech SPEECH = new HermesSpeech();
    // With the user's choice of voice per advisor applied.
    private static final ChosenVoice VOICE = new ChosenVoice(SPEECH, DESK.staff(), () -> voices);
    private static final OutsideWork OUTSIDE = new OutsideWork();
    /** How long an advisor waits for the outside assistant before it says that nobody answered. */
    private static final Duration PATIENCE = Duration.ofMinutes(3);
    private static volatile AdvisorModel model = AdvisorModel.none();
    private static volatile ModelSettings settings;
    private static volatile OpenAiCompatibleAdvisorModel.Meter meter = (access, model, questionTokens, answerTokens, dollars) -> { };
    private static volatile com.aresstack.aitrader.application.tools.DeskToolbox toolbox;
    /**
     * Not for the models inside the application: the tools made for an assistant outside it (speaking as an advisor,
     * fetching its work, the windows as JSON) and the screenshot, which these models cannot look at.
     */
    private static final java.util.Set<String> OUTSIDE_ONLY = java.util.Set.of("advisor_say", "advisor_asked", "work_wait",
            "work_done", "desk_screenshot", "desk_state");
    private static final AdvisorTools TOOLS = new AdvisorTools(() -> toolbox, tool -> !OUTSIDE_ONLY.contains(tool.name()));
    // One instance for the whole run, so a window that listens for drafts keeps hearing them after install.
    private static final AdvisorReplies REPLIES = new AdvisorReplies(DESK,
            (request, onText, cancelled) -> model.reply(request, onText, cancelled), Clock.systemDefaultZone(),
            () -> toolbox != null);

    private Staff() {
    }

    /** Connects the advisors with the model chosen in {@code <home>/assistant/models.json}; call once at start. */
    public static void install(Path home) {
        ModelSettings chosen = new ModelSettings(home.resolve("assistant").resolve("models.json"), AccessKeys.shared());
        settings = chosen;
        voices = new VoiceSettings(home.resolve("assistant").resolve("voices.json"));
        // Voices and recognition that are on the machine already load in the background, so the first answer
        // read aloud and the first call do not wait for them. Nothing is fetched here.
        SPEECH.warmUp();
        // The conversations are private and stay on this computer; they come back with the next start.
        DESK.keepIn(new ConversationFiles(home.resolve("assistant").resolve("conversations")));
        OpenAiCompatibleAdvisorModel answering = new OpenAiCompatibleAdvisorModel(chosen::access, TOOLS::offer, new AdvisorWorker() {
            @Override public boolean takes(String advisorId) {
                return chosen.get().outsideResearch() && DESK.advisor(advisorId)
                        .map(advisor -> advisor.answer() == Advisor.Answer.OUTSIDE).orElse(false);
            }

            @Override public String work(AdvisorModel.Request request, String task, BooleanSupplier cancelled) {
                return OUTSIDE.hand(request.advisorId(), task, request.turns(), PATIENCE, cancelled)
                        .orElseThrow(() -> new AdvisorModelException("Claude hat nicht geantwortet. Er antwortet "
                                + "nur, solange er im Chat gerade arbeitet."));
            }
        });
        answering.meter((access, name, questionTokens, answerTokens, dollars) -> meter.spent(access, name, questionTokens, answerTokens, dollars));
        model = answering;
    }

    /** The demo's advisors have no model and keep nothing outside the demo's folder; their voices can be chosen all the same. */
    public static void demo(Path home) {
        voices = new VoiceSettings(home.resolve("assistant").resolve("voices.json"));
    }

    /** Who counts what the conversations with the advisors cost. */
    public static void meter(OpenAiCompatibleAdvisorModel.Meter counting) {
        meter = counting;
    }

    /**
     * Gives the advisors' models the desk's tools, so they look things up in the windows and show them. Call once
     * the tools are registered; until then the advisors answer from what they know and say so.
     */
    public static void tools(com.aresstack.aitrader.application.tools.DeskToolbox desk) {
        toolbox = desk;
    }

    /** How to work with the desk's tools, topic by topic, for an assistant outside that has them all at once. */
    static String guides() {
        com.aresstack.aitrader.application.tools.DeskToolbox desk = toolbox;
        if (desk == null) return "";
        return String.join("", desk.topics().stream().filter(topic -> !topic.guide().isEmpty()).map(topic -> " " + topic.guide()).toList());
    }

    /** The tasks handed to an assistant outside the application; the desk's tools fetch and answer them. */
    public static OutsideWork outsideWork() {
        return OUTSIDE;
    }

    public static AdvisorDesk desk() {
        return DESK;
    }

    public static AdvisorReplies replies() {
        return REPLIES;
    }

    /** Ear and voice for a spoken conversation: the speech library inside this application. */
    public static ChosenVoice voice() {
        return VOICE;
    }

    /** Whether a language model is chosen in the settings; reads only the settings file. */
    public static boolean modelChosen() {
        ModelSettings chosen = settings;
        return chosen != null && chosen.get().complete();
    }

    /** The model settings, or null before {@link #install}. */
    public static ModelSettings settings() {
        return settings;
    }
}
