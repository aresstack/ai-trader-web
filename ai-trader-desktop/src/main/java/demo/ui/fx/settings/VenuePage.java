package demo.ui.fx.settings;

import com.aresstack.aitrader.application.defaults.Defaults;
import com.aresstack.aitrader.application.defaults.SelectionPolicy;
import demo.ui.fx.SelectionDefaults;
import demo.ui.fx.toolwindow.Icons;
import javafx.scene.control.CheckBox;
import javafx.scene.control.TextField;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** "Handelsplatz": the preferred venue, and the one a chart starts with. */
final class VenuePage extends SettingsPage {
    private final Defaults defaults;
    private final TextField preferred = new TextField(SelectionDefaults.preferredExchange());
    private final CheckBox chartVenue = new CheckBox("Beim Öffnen eines Instruments den liquidesten Handelsplatz vorwählen");
    private final TextField chartExchanges = new TextField();

    /** @param defaults the venue rules, or null when this run has none; the chart's venue is then not stored */
    VenuePage(Defaults defaults) {
        super("venue", "Handelsplatz", Icons.EXCHANGE);
        this.defaults = defaults;
        preferred.setId("preferred-exchange");
        preferred.setMaxWidth(120);
        section("Auswahl").row("Bevorzugter Handelsplatz", "Bevorzugte Börsenkennung, z. B. FRA für Frankfurt. Ist der Platz "
                + "nicht verfügbar, wird der erste verfügbare Handelsplatz gewählt. Leer lässt immer den ersten wählen.", preferred);

        SelectionPolicy policy = defaults == null ? null : defaults.policy();
        chartVenue.setId("chart-venue-preselect");
        chartVenue.setSelected(policy == null || policy.preselectChartVenue());
        chartExchanges.setId("chart-exchanges");
        chartExchanges.setText(String.join(", ", policy == null ? SelectionPolicy.DEFAULT_CHART_EXCHANGES : policy.chartExchanges()));
        chartExchanges.setMaxWidth(200);
        chartExchanges.disableProperty().bind(chartVenue.selectedProperty().not());
        section("Chart")
                .check(chartVenue, "Nur das Handelsplatz-Dropdown des Charts: Beim Öffnen eines Instruments steht der erste "
                        + "verfügbare Platz dieser Liste vorgewählt darin (XTR = Xetra, TDG = Tradegate), damit Kerzen und Volumen "
                        + "durchgängig sind. Eine Änderung von Hand im Dropdown bleibt bestehen; andere Fenster und Orders behalten "
                        + "ihren Handelsplatz. Abgeschaltet übernimmt der Chart den Handelsplatz der Auswahl.")
                .row("Reihenfolge der Kennungen", chartExchanges);
    }

    @Override protected void save() {
        SelectionDefaults.setPreferredExchange(preferred.getText());
        if (defaults == null) return;
        defaults.update(defaults.policy().withChartVenuePreselection(chartVenue.isSelected(), codes(chartExchanges.getText())));
    }

    /** "xtr, tdg" as the list XTR, TDG; commas, semicolons and spaces separate alike. */
    static List<String> codes(String text) {
        return Arrays.stream((text == null ? "" : text).split("[,;\\s]+")).filter(code -> !code.isEmpty())
                .map(code -> code.toUpperCase(Locale.ROOT)).toList();
    }
}
