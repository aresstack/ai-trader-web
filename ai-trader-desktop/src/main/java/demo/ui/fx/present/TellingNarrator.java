package demo.ui.fx.present;

import com.aresstack.aitrader.application.advisors.AdvisorTelling;

/**
 * Says the steps into the answer an advisor is giving: they stand in its bubble and in the conversation, and while
 * somebody reads the answer aloud, on the phone or in the advisor's window, the tour keeps pace with that voice.
 */
final class TellingNarrator implements Narrator {
    private final AdvisorTelling telling;

    TellingNarrator(AdvisorTelling telling) {
        this.telling = telling;
    }

    @Override public Saying say(String text) {
        telling.say(text);
        return following(text);
    }

    @Override public Saying again(String text) {
        // It stands in the answer already; only the voice says it once more.
        telling.reader().ifPresent(reader -> reader.again(text));
        return following(text);
    }

    private Saying following(String text) {
        // The advisor's window hands what is new to the voice on the JavaFX thread. Before that nobody seems to read it.
        Stagehand.onFx(() -> null);
        Saying shown = Narrator.silent().say(text);
        return new Saying() {
            @Override public boolean over() {
                return telling.reader().map(reader -> !reader.speaking()).orElseGet(shown::over);
            }

            @Override public void stop() {
                telling.reader().ifPresent(AdvisorTelling.Reader::hush);
            }
        };
    }
}
