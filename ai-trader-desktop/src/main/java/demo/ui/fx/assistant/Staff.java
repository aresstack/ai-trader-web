package demo.ui.fx.assistant;

import com.aresstack.aitrader.adapter.models.OpenAiCompatibleAdvisorModel;
import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorDesk;
import com.aresstack.aitrader.application.advisors.AdvisorModel;
import com.aresstack.aitrader.application.advisors.AdvisorReplies;
import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import com.aresstack.aitrader.adapter.hermes.HermesVoice;
import demo.ui.fx.connection.AccessKeys;

import java.nio.file.Path;
import java.time.Clock;

/**
 * The one staff of the running application. The assistant window shows its conversations, and the desk's tools
 * post into them, so an advisor answered from outside the application appears in the same place as the others.
 * Until {@link #install} named the settings, the advisors have no model; previews and tests stay that way.
 */
public final class Staff {
    private static final AdvisorDesk DESK = new AdvisorDesk(Advisor.staff(), Clock.systemUTC());
    private static final AdvisorVoice VOICE = new HermesVoice();
    private static volatile AdvisorModel model = AdvisorModel.none();
    private static volatile ModelSettings settings;
    // One instance for the whole run, so a window that listens for drafts keeps hearing them after install.
    private static final AdvisorReplies REPLIES = new AdvisorReplies(DESK,
            (brief, turns, onText, cancelled) -> model.reply(brief, turns, onText, cancelled), Clock.systemDefaultZone());

    private Staff() {
    }

    /** Connects the advisors with the model chosen in {@code <home>/assistant/models.json}; call once at start. */
    public static void install(Path home) {
        ModelSettings chosen = new ModelSettings(home.resolve("assistant").resolve("models.json"), AccessKeys.shared());
        settings = chosen;
        model = new OpenAiCompatibleAdvisorModel(chosen::access);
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

    /** The model settings, or null before {@link #install}. */
    public static ModelSettings settings() {
        return settings;
    }
}
