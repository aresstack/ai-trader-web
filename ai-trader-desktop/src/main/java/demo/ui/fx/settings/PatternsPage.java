package demo.ui.fx.settings;

import com.aresstack.aitrader.analysis.pattern.PatternSettings;
import com.aresstack.aitrader.analysis.pattern.PatternStrictness;
import com.aresstack.aitrader.analysis.pattern.PatternTolerance;
import demo.ui.fx.chart.PatternPopup;
import demo.ui.fx.research.evidence.PatternPreferences;
import demo.ui.fx.research.evidence.StrictnessChoice;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;

import java.util.EnumMap;
import java.util.Map;

/**
 * "Muster": how strictly chart and candlestick patterns are recognised. One choice is enough; every single
 * tolerance can be set on the two sheets behind it, and what differs from the choice is listed below it.
 */
final class PatternsPage extends SettingsPage {
    private final PatternPreferences preferences;
    private final StrictnessChoice strictness = new StrictnessChoice();
    private final SettingsSection own;
    private final Map<PatternTolerance, Spinner<Integer>> numbers = new EnumMap<>(PatternTolerance.class);
    private final Map<PatternTolerance, CheckBox> switches = new EnumMap<>(PatternTolerance.class);
    /** The degree the own values are compared with: the one chosen last. */
    private PatternStrictness base;
    private boolean filling;

    PatternsPage(PatternPreferences preferences) {
        super("patterns", "Muster", PatternPopup.ICON);
        this.preferences = preferences;
        base = preferences.current().nearest();
        strictness.setFocusTraversable(true);
        strictness.onChosen(chosen -> {
            base = chosen;
            fill(PatternSettings.of(chosen));
        });
        sheet("Strenge");
        section("Erkennung").row("Strenge", StrictnessChoice.HELP, strictness);
        own = section("Eigene Werte").help("Was auf den beiden anderen Reitern von der gewählten Strenge abweicht.");
        sheet("Kerzenmuster");
        tolerances(PatternTolerance.Group.CANDLES);
        sheet("Formationen");
        tolerances(PatternTolerance.Group.FORMATIONS);
        tolerances(PatternTolerance.Group.TREND);
        fill(preferences.current());
    }

    private void tolerances(PatternTolerance.Group group) {
        SettingsSection card = section(group.label());
        for (PatternTolerance tolerance : group.tolerances()) {
            String id = "pattern-" + tolerance.id();
            if (tolerance.isSwitch()) {
                CheckBox box = new CheckBox(tolerance.label());
                box.setId(id);
                box.selectedProperty().addListener((observable, before, value) -> changed());
                switches.put(tolerance, box);
                card.check(box, tolerance.explanation());
            } else {
                Spinner<Integer> number = Controls.number(shown(tolerance, tolerance.least()), shown(tolerance, tolerance.most()),
                        shown(tolerance, tolerance.least()), Math.max(1, shown(tolerance, tolerance.step())));
                number.setId(id);
                number.valueProperty().addListener((observable, before, value) -> changed());
                numbers.put(tolerance, number);
                if (tolerance.unit().label().isEmpty()) card.row(tolerance.label(), tolerance.explanation(), number);
                else card.row(tolerance.label(), tolerance.explanation(), number, new Label(tolerance.unit().label()));
            }
        }
    }

    private static int shown(PatternTolerance tolerance, double value) {
        return (int) Math.round(value * tolerance.unit().factor());
    }

    private void fill(PatternSettings settings) {
        filling = true;
        try {
            numbers.forEach((tolerance, number) -> number.getValueFactory().setValue(shown(tolerance, settings.value(tolerance))));
            switches.forEach((tolerance, box) -> box.setSelected(settings.value(tolerance) > 0));
        } finally {
            filling = false;
        }
        changed();
    }

    private void changed() {
        if (filling) return;
        PatternSettings entered = entered();
        entered.strictness().ifPresent(ready -> base = ready);
        strictness.show(entered);
        list(entered);
    }

    private PatternSettings entered() {
        PatternSettings settings = PatternSettings.of(base);
        for (Map.Entry<PatternTolerance, Spinner<Integer>> entry : numbers.entrySet()) {
            PatternTolerance tolerance = entry.getKey();
            // Whoever leaves a number alone keeps its exact value.
            if (entry.getValue().getValue() == shown(tolerance, settings.value(tolerance))) continue;
            settings = settings.with(tolerance, entry.getValue().getValue() / (double) tolerance.unit().factor());
        }
        for (Map.Entry<PatternTolerance, CheckBox> entry : switches.entrySet()) {
            settings = settings.with(entry.getKey(), entry.getValue().isSelected() ? 1 : 0);
        }
        return settings;
    }

    /** One line for every value of the user's own, with the way back. */
    private void list(PatternSettings entered) {
        own.clear();
        Map<PatternTolerance, Double> differences = entered.differences(base);
        if (differences.isEmpty()) {
            Label none = new Label("Keine");
            none.setId("pattern-own-none");
            none.getStyleClass().add("settings-empty");
            own.wide(none);
        }
        differences.forEach((tolerance, value) -> {
            Button back = new Button("Zurücksetzen");
            back.setId("pattern-back-" + tolerance.id());
            back.setOnAction(event -> fill(entered().with(tolerance, tolerance.value(base))));
            own.line(new Label(describe(tolerance, value)), back);
        });
    }

    /** "Doji: Körper bis 15 statt 10 % der durchschnittlichen Spanne". */
    private String describe(PatternTolerance tolerance, double value) {
        if (tolerance.isSwitch()) return tolerance.label() + ": " + (value > 0 ? "ein" : "aus");
        String unit = tolerance.unit().label();
        return tolerance.label() + " " + shown(tolerance, value) + " statt " + shown(tolerance, tolerance.value(base)) + (unit.isEmpty() ? "" : " " + unit);
    }

    /** Three dozen numbers; nobody needs a window that shows them all at once. */
    @Override protected boolean longList() {
        return true;
    }

    @Override protected boolean told() {
        return true;
    }

    @Override protected void save() {
        numbers.values().forEach(Controls::commit);
        preferences.save(entered());
    }
}
