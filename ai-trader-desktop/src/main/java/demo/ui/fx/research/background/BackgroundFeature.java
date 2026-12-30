package demo.ui.fx.research.background;

import com.aresstack.aitrader.adapter.local.background.AnswerFiles;
import com.aresstack.aitrader.adapter.local.background.JsonSpendingStore;
import com.aresstack.aitrader.adapter.models.OpenAiCompatiblePlainModel;
import com.aresstack.aitrader.application.background.BackgroundModel;
import com.aresstack.aitrader.application.background.BackgroundTask;
import com.aresstack.aitrader.application.background.BackgroundTools;
import com.aresstack.aitrader.application.background.ModelPrice;
import com.aresstack.aitrader.application.background.PlainModel;
import com.aresstack.aitrader.application.notify.Notifications;
import demo.ui.fx.DemoMode;
import demo.ui.fx.assistant.ModelSettings;
import demo.ui.fx.assistant.Staff;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.whiteboard.WhiteboardDesk;

import java.nio.file.Path;
import java.time.ZoneId;

/**
 * "KI im Hintergrund": the one way for the program to ask a language model by itself, with one daily limit for
 * all of it. A service without a window ({@link BackgroundModel}); its switch, the limit and what was spent stand
 * in the settings under "Berater".
 */
public final class BackgroundFeature {
    /** What the user's own talks with the advisors are counted under. */
    static final String TALKS = "Gespräche mit den Beratern";
    /** Laying out a table takes a longer answer than a few sentences. */
    private static final int DRAWING = 6000;

    private BackgroundFeature() {
    }

    public static void install(ResearchSetup setup) {
        BackgroundNotices notices = new BackgroundNotices(setup.services().findOr(Notifications.class, new Notifications()), setup.environment().clock());
        Path folder = setup.folder("background");
        OpenAiCompatiblePlainModel chosen = model();
        // Whatever lies in a folder "cache" stays out of a backup: answers can be asked for again.
        AnswerFiles answers = new AnswerFiles(folder.resolve("cache"));
        // A day is a day on the user's calendar.
        BackgroundModel background = new BackgroundModel(DemoMode.active() ? PlainModel.none("Im Demo-Modus antwortet kein Sprachmodell.") : chosen,
                new JsonSpendingStore(folder.resolve("spending.json")), answers, notices,
                setup.environment().clock().withZone(ZoneId.systemDefault()));
        // Closed with the other research services.
        setup.services().provide(BackgroundModel.class, background);
        setup.services().provide(BackgroundNotices.class, notices);
        BackgroundTools.register(setup.tools(), background);
        if (DemoMode.active()) return;
        Staff.meter((access, name, questionTokens, answerTokens, dollars) -> {
            if (!Double.isNaN(dollars)) {
                background.note(TALKS, dollars, false);
                return;
            }
            // The service does not say what it charged. Its price list may have to be fetched first, and nobody waits for that.
            Thread.startVirtualThread(() -> {
                ModelPrice price = chosen.price(access, name);
                background.note(TALKS, price.known() ? price.dollars(Math.max(0, questionTokens), Math.max(0, answerTokens)) : 0, !price.free());
            });
        });
        // Only on the user's click, so it is counted and never stopped.
        WhiteboardDesk.artist((brief, task) -> background.ask(BackgroundTask.of("Zeichnungen am Whiteboard", brief, task).answer(DRAWING).wishedByUser()).text());
    }

    /** The models chosen for the advisors; asked for at the moment of the question, since the choice can change. */
    private static OpenAiCompatiblePlainModel model() {
        return new OpenAiCompatiblePlainModel(() -> {
            ModelSettings settings = Staff.settings();
            return settings == null ? null : settings.access();
        });
    }
}
