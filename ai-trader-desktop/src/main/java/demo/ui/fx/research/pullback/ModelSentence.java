package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.pullback.CauseWriter;
import demo.ui.fx.assistant.Staff;

import java.util.function.BooleanSupplier;

/** The language model of the advisors, asked to say a found reason in half a sentence when the user wants that. */
final class ModelSentence implements CauseWriter {
    private final BooleanSupplier wanted;

    ModelSentence(BooleanSupplier wanted) {
        this.wanted = wanted;
    }

    @Override public boolean ready() {
        return wanted.getAsBoolean() && Staff.modelChosen();
    }

    @Override public String answer(String role, String question) {
        return Staff.ask(role, question);
    }
}
