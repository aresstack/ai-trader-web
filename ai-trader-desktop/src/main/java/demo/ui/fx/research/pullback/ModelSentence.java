package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.background.BackgroundModel;
import com.aresstack.aitrader.application.background.BackgroundTask;
import com.aresstack.aitrader.application.pullback.CauseWriter;
import com.aresstack.aitrader.application.research.ResearchServices;

/**
 * Lets the language model the program asks by itself say a found reason in half a sentence. Whether it is asked at all
 * and what it may cost on a day is settled for all parts of the program together, see {@link BackgroundModel}.
 */
final class ModelSentence implements CauseWriter {
    private static final String PURPOSE = "Rücksetzer erklären";
    /** Two short lines, with some room for a model that thinks before it writes. */
    private static final int ANSWER = 300;

    private final ResearchServices services;

    ModelSentence(ResearchServices services) {
        this.services = services;
    }

    @Override public boolean ready() {
        return services.find(BackgroundModel.class).map(model -> model.limits().on()).orElse(false);
    }

    @Override public String answer(String role, String question) {
        BackgroundModel model = services.find(BackgroundModel.class).orElseThrow(() -> new IllegalStateException("Kein Sprachmodell eingerichtet."));
        return model.ask(BackgroundTask.of(PURPOSE, role, question).answer(ANSWER)).text();
    }
}
