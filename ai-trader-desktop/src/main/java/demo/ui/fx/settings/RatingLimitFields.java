package demo.ui.fx.settings;

import com.aresstack.aitrader.application.analysts.RatingLimits;
import com.aresstack.aitrader.application.analysts.RatingWeight;
import javafx.scene.control.ComboBox;

import java.util.List;
import java.util.function.IntFunction;

/** From when on a rating of an analyst steps back behind the others: because it is old, or because its house has hardly been counted. */
final class RatingLimitFields {
    private static final int NEVER = 0;

    private final RatingWeight weight;
    private final ComboBox<Integer> months, forecasts;

    RatingLimitFields(RatingWeight weight) {
        this.weight = weight;
        RatingLimits now = weight.limits();
        months = choice("rating-months", List.of(1, 3, 6, 9, 12, 24), now.months(), age -> age == 1 ? "Älter als 1 Monat" : "Älter als " + age + " Monate");
        forecasts = choice("rating-forecasts", List.of(5, 10, 20, 50, 100), now.forecasts(), count -> "Weniger als " + count + " Prognosen");
    }

    void addTo(SettingsSection section) {
        section.row("Alte Bewertung", "Sie steht im Fenster „Unternehmen“ blasser in der Liste. Ihr Platz bleibt derselbe.", months)
                .row("Unsichere Trefferquote", "Nach wenigen Prognosen ist eine Trefferquote oft Zufall. Die Zeile steht dann blasser in der Liste, ihr Platz bleibt derselbe.", forecasts);
    }

    void save() {
        weight.change(new RatingLimits(months.getValue(), forecasts.getValue()));
    }

    /** The offered values, the one in force among them, and last the way to switch the limit off. */
    private static ComboBox<Integer> choice(String id, List<Integer> offered, int now, IntFunction<String> name) {
        ComboBox<Integer> choice = new ComboBox<>();
        choice.setId(id);
        choice.getItems().addAll(offered);
        if (now != NEVER && !offered.contains(now)) {
            choice.getItems().add(now);
            choice.getItems().sort(null);
        }
        choice.getItems().add(NEVER);
        Controls.named(choice, value -> value == NEVER ? "Aus" : name.apply(value));
        choice.setValue(now);
        return choice;
    }
}
