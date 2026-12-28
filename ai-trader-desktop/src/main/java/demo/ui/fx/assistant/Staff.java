package demo.ui.fx.assistant;

import com.aresstack.aitrader.adapter.models.OpenAiCompatibleAdvisorModel;
import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorDesk;
import com.aresstack.aitrader.application.advisors.AdvisorModel;
import com.aresstack.aitrader.application.advisors.AdvisorModelException;
import com.aresstack.aitrader.application.advisors.AdvisorReplies;
import com.aresstack.aitrader.application.advisors.AdvisorWorker;
import com.aresstack.aitrader.application.advisors.OutsideWork;
import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import com.aresstack.aitrader.adapter.hermes.HermesVoice;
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
    private static final AdvisorVoice VOICE = new HermesVoice();
    private static final OutsideWork OUTSIDE = new OutsideWork();
    /** How long an advisor waits for the outside assistant before it says that nobody answered. */
    private static final Duration PATIENCE = Duration.ofMinutes(3);
    private static volatile AdvisorModel model = AdvisorModel.none();
    private static volatile ModelSettings settings;
    // One instance for the whole run, so a window that listens for drafts keeps hearing them after install.
    private static final AdvisorReplies REPLIES = new AdvisorReplies(DESK,
            (request, onText, cancelled) -> model.reply(request, onText, cancelled), Clock.systemDefaultZone());

    private Staff() {
    }

    /** Connects the advisors with the model chosen in {@code <home>/assistant/models.json}; call once at start. */
    public static void install(Path home) {
        ModelSettings chosen = new ModelSettings(home.resolve("assistant").resolve("models.json"), AccessKeys.shared());
        settings = chosen;
        model = new OpenAiCompatibleAdvisorModel(chosen::access, new AdvisorWorker() {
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

    /** Ear and voice for a spoken conversation: Hermes on this computer, asked anew for every call. */
    public static AdvisorVoice voice() {
        return VOICE;
    }

    /** Whether a language model is chosen in the settings; reads only the settings file. */
    public static boolean modelChosen() {
        ModelSettings chosen = settings;
        return chosen != null && chosen.get().complete();
    }

    /**
     * One answer of the chosen model outside the advisors' conversations, e.g. the assessment of a report. Blocks
     * and asks KeePass for the key, so not on the UI thread.
     *
     * @throws AdvisorModelException with a message for the user when no model is set up or it failed
     */
    public static String ask(String brief, String question) {
        return model.reply(new AdvisorModel.Request(Advisor.TRADE, brief, java.util.List.of(new AdvisorModel.Turn(true, question))),
                piece -> { }, () -> false);
    }

    /** The model settings, or null before {@link #install}. */
    public static ModelSettings settings() {
        return settings;
    }
}
