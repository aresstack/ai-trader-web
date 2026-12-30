package demo.ui.fx.settings;

import com.aresstack.aitrader.analysis.timeframe.Timeframe;
import com.aresstack.aitrader.analysis.timeframe.TimeframePreferences;
import com.aresstack.aitrader.application.profiles.IndicatorProfiles;
import demo.ui.fx.timeframe.TimeframeChoice;
import demo.ui.fx.timeframe.TimeframeSettings;
import demo.ui.fx.toolwindow.Icons;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;

import java.util.ArrayList;
import java.util.List;

/** "Chart": what new charts start with, and the timeframes of the multi-timeframe analysis. */
final class ChartPage extends SettingsPage {
    private final TimeframeSettings settings;
    private final TimeframeChoice timeframes;

    /** @param profiles the indicator profiles, or null when this run has none */
    ChartPage(IndicatorProfiles profiles, TimeframeSettings settings) {
        super("chart", "Chart", Icons.CANDLES);
        this.settings = settings;
        if (profiles != null) newCharts(profiles);

        timeframes = new TimeframeChoice(settings.preferences());
        SettingsSection ladder = section("Zeiträume und Farben").help("Welche Zeiträume die Multi-Timeframe-Analyse lädt und in "
                + "welchen Farben; gilt nach dem Speichern sofort für alle offenen Panels. Abgeschaltete Zeiträume werden nicht "
                + "geladen und erscheinen weder im Chart noch in der Legende. Standard ist die eingebaute Leiter 8J bis 1T.");
        for (Timeframe timeframe : Timeframe.longestFirst()) {
            timeframes.enabled(timeframe).setText(timeframe.abbreviation() + " · " + timeframe.label());
            ladder.choice(timeframes.enabled(timeframe), timeframes.colour(timeframe), new Label(TimeframeChoice.candles(timeframe)));
        }
        Button reset = new Button("Standard wiederherstellen");
        reset.setId("timeframe-reset");
        reset.setOnAction(event -> timeframes.apply(TimeframePreferences.defaults()));
        ladder.buttons(reset);
        timeframes.emptyProperty().addListener((observable, before, empty) ->
                problem(empty ? "Zeiträume und Farben: mindestens einen Zeitraum einschalten." : ""));
    }

    /** Applies at once; charts that are already open keep their indicators. */
    private void newCharts(IndicatorProfiles profiles) {
        ComboBox<String> profile = new ComboBox<>();
        profile.setId("default-indicator-profile");
        Label feedback = new Label();
        feedback.setWrapText(true);
        feedback.managedProperty().bind(feedback.textProperty().isNotEmpty());
        try {
            var known = profiles.snapshot();
            List<String> ids = new ArrayList<>(List.of(""));
            known.profiles().forEach(entry -> ids.add(entry.id()));
            profile.getItems().setAll(ids);
            Controls.named(profile, id -> id.isEmpty() ? "Kein Standardprofil"
                    : known.find(id).map(entry -> entry.name()).orElse(id));
            profile.setValue(known.defaultId() == null ? "" : known.defaultId());
            profile.valueProperty().addListener((observable, before, id) -> {
                try {
                    profiles.setDefault(id == null || id.isEmpty() ? null : id);
                    feedback.setText("");
                } catch (RuntimeException failure) {
                    feedback.setText(failure.getMessage());
                }
            });
        } catch (RuntimeException failure) {
            profile.setDisable(true);
            feedback.setText(failure.getMessage());
        }
        section("Neue Charts").row("Indikatorprofil", "Neue Charts starten mit den Indikatoren dieses Profils. Profile legst du im "
                + "Indikator-Popup eines Charts an; bestehende Charts bleiben unverändert.", profile).wide(feedback);
    }

    @Override protected boolean told() {
        return true;
    }

    @Override protected void save() {
        TimeframePreferences chosen = timeframes.over(settings.preferences());
        // Every change reloads the open panels; without one they stay as they are.
        if (!chosen.equals(settings.preferences())) settings.update(chosen);
    }
}
