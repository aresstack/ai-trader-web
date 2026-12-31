package demo.ui.fx.settings;

import com.aresstack.aitrader.analysis.timeframe.Timeframe;
import com.aresstack.aitrader.analysis.timeframe.TimeframePreferences;
import com.aresstack.aitrader.application.chart.template.ChartTemplate;
import com.aresstack.aitrader.application.chart.template.ChartTemplates;
import com.aresstack.aitrader.application.chart.template.ChartedKind;
import demo.ui.fx.timeframe.TimeframeChoice;
import demo.ui.fx.timeframe.TimeframeSettings;
import demo.ui.fx.toolwindow.Icons;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** "Chart": what new charts start with, and the timeframes of the multi-timeframe view. */
final class ChartPage extends SettingsPage {
    private static final System.Logger LOG = System.getLogger(ChartPage.class.getName());

    private final ChartTemplates templates;
    private final Map<ChartedKind, ComboBox<String>> starts = new EnumMap<>(ChartedKind.class);
    private final TimeframeSettings settings;
    private final TimeframeChoice timeframes;

    /** @param templates the chart templates, or null when this run has none */
    ChartPage(ChartTemplates templates, TimeframeSettings settings) {
        super("chart", "Chart", Icons.CANDLES);
        this.templates = templates;
        this.settings = settings;
        if (templates != null) newCharts(templates);

        timeframes = new TimeframeChoice(settings.preferences());
        SettingsSection ladder = section("Zeiträume und Farben").help("Welche Zeiträume die Multi-Timeframe-Ansicht lädt und in "
                + "welchen Farben; gilt nach dem Speichern sofort für alle offenen Fenster. Abgeschaltete Zeiträume werden nicht "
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

    /** One template for each kind of security; charts that are already open stay as they are. */
    private void newCharts(ChartTemplates templates) {
        SettingsSection section = section("Neue Charts").help("Neue Charts beginnen mit dieser Vorlage, je nachdem, was sie zeigen. Eigene Vorlagen "
                + "speicherst du im Chart: Chart-Einstellungen, dann „Vorlage“. Offene Charts bleiben, wie sie sind.");
        try {
            var known = templates.snapshot();
            List<String> ids = new ArrayList<>(List.of(ChartTemplate.STANDARD.id()));
            known.templates().forEach(template -> ids.add(template.id()));
            for (ChartedKind kind : ChartedKind.values()) {
                ComboBox<String> choice = new ComboBox<>();
                choice.setId("new-chart-" + kind.name().toLowerCase(Locale.ROOT));
                choice.getItems().setAll(ids);
                Controls.named(choice, id -> known.find(id).orElse(ChartTemplate.STANDARD).name());
                choice.setValue(templates.startOf(kind).id());
                section.row(kind.label(), choice);
                starts.put(kind, choice);
            }
        } catch (RuntimeException unreadable) {
            section.wide(new Label(unreadable.getMessage()));
        }
    }

    @Override protected boolean told() {
        return true;
    }

    @Override protected void save() {
        TimeframePreferences chosen = timeframes.over(settings.preferences());
        // Every change reloads the open panels; without one they stay as they are.
        if (!chosen.equals(settings.preferences())) settings.update(chosen);
        starts.forEach((kind, choice) -> {
            try {
                templates.setStart(kind, choice.getValue());
            } catch (RuntimeException failure) {
                // Deleted in a chart meanwhile, or the disk is full: this kind keeps what it had.
                LOG.log(System.Logger.Level.WARNING, "The template for new charts was not kept", failure);
            }
        });
    }
}
