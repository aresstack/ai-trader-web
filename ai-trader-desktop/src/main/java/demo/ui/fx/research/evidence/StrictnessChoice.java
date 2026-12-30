package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.analysis.pattern.PatternRules;
import com.aresstack.aitrader.analysis.pattern.PatternSettings;
import com.aresstack.aitrader.analysis.pattern.PatternStrictness;
import demo.ui.fx.ui.CompactComboBox;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Tooltip;
import javafx.stage.Window;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * The drop-down for how strictly patterns are recognised: Locker, Normal or Streng, and "Eigene" as long as
 * single tolerances were changed. {@link #live()} is the one for a window: it always shows what holds, and a
 * choice holds at once for the whole application.
 */
public final class StrictnessChoice extends CompactComboBox<StrictnessChoice.Degree> {
    /** What the choice means, for a tooltip or an info sign. */
    public static final String HELP = """
            Locker: jede Form, die zur Beschreibung passt, auch kaum sichtbare und solche mitten in einer Bewegung.
            Normal: Kerzen und Formationen, die man im Chart erkennt und die an der richtigen Stelle stehen.
            Streng: nur Formen wie aus dem Lehrbuch, je nach Muster ein Drittel bis ein Zehntel so viele.

            Gilt für alle Charts, die Suche und die gemessenen Trefferquoten.""";

    /** An entry; without a strictness it stands for tolerances of one's own. */
    public record Degree(PatternStrictness strictness) {
        static final Degree OWN = new Degree(null);

        public String label() {
            return strictness == null ? "Eigene" : strictness.label();
        }
    }

    private static final List<Degree> READY = List.of(new Degree(PatternStrictness.LOOSE), new Degree(PatternStrictness.NORMAL),
            new Degree(PatternStrictness.STRICT));

    private Consumer<PatternStrictness> chosen = strictness -> { };
    private Runnable following;
    private boolean showing;

    public StrictnessChoice() {
        super(Degree::label);
        setId("pattern-strictness");
        getItems().setAll(READY);
        valueProperty().addListener((observable, before, value) -> {
            if (!showing && value != null && value.strictness() != null) chosen.accept(value.strictness());
        });
    }

    /** Follows the application's setting while it can be seen, and changes it. */
    public static StrictnessChoice live() {
        StrictnessChoice choice = new StrictnessChoice();
        choice.setTooltip(tip());
        choice.show(PatternRules.inForce());
        choice.onChosen(strictness -> PatternPreferences.get().save(PatternSettings.of(strictness)));
        choice.sceneProperty().flatMap(Scene::windowProperty).flatMap(Window::showingProperty).orElse(false)
                .addListener((observable, before, visible) -> choice.follow(visible));
        return choice;
    }

    private static Tooltip tip() {
        Tooltip tip = new Tooltip("Wie streng Muster erkannt werden\n" + HELP);
        tip.setWrapText(true);
        tip.setMaxWidth(420);
        return tip;
    }

    /** Told when the user picks one of the ready degrees. */
    public void onChosen(Consumer<PatternStrictness> handler) {
        chosen = Objects.requireNonNull(handler, "handler");
    }

    /** Shows which degree these tolerances are, without reporting it as a choice. */
    public void show(PatternSettings settings) {
        showing = true;
        try {
            Degree degree = settings.strictness().map(Degree::new).orElse(Degree.OWN);
            if (degree.strictness() == null) {
                if (!getItems().contains(Degree.OWN)) getItems().add(Degree.OWN);
            }
            setValue(degree);
            if (degree.strictness() != null) getItems().remove(Degree.OWN);
        } finally {
            showing = false;
        }
    }

    private void follow(boolean visible) {
        if (following != null) following.run();
        following = null;
        if (!visible) return;
        following = PatternRules.observe(() -> Platform.runLater(() -> show(PatternRules.inForce())));
        show(PatternRules.inForce());
    }
}
