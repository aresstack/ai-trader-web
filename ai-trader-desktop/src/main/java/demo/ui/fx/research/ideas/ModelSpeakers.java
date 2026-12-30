package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.background.BackgroundModel;
import com.aresstack.aitrader.application.background.BackgroundRefusal;
import com.aresstack.aitrader.application.background.BackgroundTask;
import com.aresstack.aitrader.application.research.ResearchServices;

import java.time.Duration;

/** The language model chosen for the advisors finds the words. Only on the user's click, so it is counted and never stopped. */
final class ModelSpeakers implements DebateDesk.Speakers {
    /** Six short sentences. */
    private static final int ANSWER = 600;

    private final ResearchServices services;

    ModelSpeakers(ResearchServices services) {
        this.services = services;
    }

    /** Whoever asks again wants to hear something else, so no answer is used a second time. */
    private static BackgroundTask task(String brief, String material) {
        return BackgroundTask.of("Handelsideen abwägen", brief, material).answer(ANSWER).wishedByUser().keepFor(Duration.ZERO);
    }

    private BackgroundModel model() {
        return services.find(BackgroundModel.class)
                .orElseThrow(() -> new BackgroundRefusal(BackgroundRefusal.Reason.NO_MODEL, "Es ist noch kein Sprachmodell eingerichtet."));
    }

    @Override public String answer(String brief, String material) {
        return model().ask(task(brief, material)).text();
    }

    @Override public DebateDesk.Price price(String brief, String material) {
        BackgroundModel.Quote quote = model().quote(task(brief, material));
        return new DebateDesk.Price(quote.possible() ? quote.words() : quote.obstacle(), quote.possible());
    }
}
