package demo.ui.fx.settings;

import com.aresstack.aitrader.application.defaults.Defaults;
import com.aresstack.aitrader.application.defaults.ListingRule;
import com.aresstack.aitrader.application.defaults.SelectionPolicy;
import com.aresstack.aitrader.domain.TradingVenue;
import demo.ui.fx.toolwindow.Icons;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextField;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** "Handelsplatz": the preferred venue, and the one a chart starts with. */
final class VenuePage extends SettingsPage {
    /** Entry of the choice that leaves the venue to the rules. */
    private static final String AUTOMATIC = "";

    private final Defaults defaults;
    private final ComboBox<String> preferred = new ComboBox<>();
    private final CheckBox chartVenue = new CheckBox("Beim Öffnen den meistgehandelten Platz nehmen");
    private final TextField chartExchanges = new TextField();

    /** @param defaults the venue rules, or null when this run has none; nothing is stored then */
    VenuePage(Defaults defaults) {
        super("venue", "Handelsplatz", Icons.EXCHANGE);
        this.defaults = defaults;
        SelectionPolicy policy = defaults == null ? SelectionPolicy.defaults("") : defaults.policy();
        preferred.setId("preferred-exchange");
        Controls.named(preferred, code -> code.equals(AUTOMATIC) ? "Automatisch" : TradingVenue.nameOf(code));
        preferred.getItems().setAll(venues(policy.preferredExchange()));
        preferred.setValue(stored(policy.preferredExchange()));
        section("Auswahl").row("Bevorzugter Handelsplatz", "An diesem Handelsplatz öffnet sich ein Wertpapier, das du oben oder in "
                + "einem Fenster suchst. Wird es dort nicht gehandelt, gilt „Automatisch“.\n\n"
                + "„Automatisch“ nimmt den Platz, an dem das Wertpapier zuletzt am meisten gehandelt wurde, bei einem Schein den "
                + "Emittenten. Eine Order beginnt an einem Platz in Euro. Ist das nicht bekannt, gilt: " + rules(policy) + "\n\n"
                + "Einträge der Watchlist behalten ihren Handelsplatz, ebenso ein Wertpapier, bei dem du ihn von Hand gewechselt "
                + "hast. Für den Chart gilt zusätzlich, was unten steht.", preferred);

        chartVenue.setId("chart-venue-preselect");
        chartVenue.setSelected(policy.preselectChartVenue());
        chartExchanges.setId("chart-exchanges");
        chartExchanges.setText(String.join(", ", policy.chartExchanges()));
        chartExchanges.setMaxWidth(200);
        chartExchanges.setPromptText("nach Handel");
        chartExchanges.disableProperty().bind(chartVenue.selectedProperty().not());
        section("Chart")
                .check(chartVenue, "Ein neuer Chart nimmt den Platz, an dem das Wertpapier in den letzten zwei Wochen am meisten "
                        + "gehandelt wurde, bei einer US-Aktie also meist New York, bei einem Schein den Emittenten. Ein oben "
                        + "gewählter bevorzugter Handelsplatz geht vor. Eine Änderung von Hand im Chart bleibt bestehen; "
                        + "Fenster, die mit ihm verknüpft sind, zeigen denselben Platz, Orders behalten ihren.\n\n"
                        + "Abgeschaltet nimmt der Chart denselben Handelsplatz wie die anderen Fenster.")
                .row("Eigene Reihenfolge", "Kennungen, durch Komma getrennt, zum Beispiel XTR für Xetra und TDG für Tradegate. Der Chart "
                        + "nimmt dann den ersten dieser Plätze, an dem das Wertpapier gehandelt wird. Bleibt das Feld leer, entscheidet der Handel.", chartExchanges);
    }

    @Override protected boolean told() {
        return true;
    }

    @Override protected void save() {
        if (defaults == null) return;
        defaults.update(defaults.policy().withPreferredExchange(preferred.getValue())
                .withChartVenuePreselection(chartVenue.isSelected(), codes(chartExchanges.getText())));
    }

    /** Everything that can be chosen; an exchange stored earlier stays among it even when it is none of the usual ones. */
    private static List<String> venues(String chosen) {
        List<String> codes = new ArrayList<>();
        codes.add(AUTOMATIC);
        for (TradingVenue venue : TradingVenue.values()) codes.add(venue.code());
        if (!codes.contains(stored(chosen))) codes.add(chosen);
        return codes;
    }

    /** The code under which the exchange stands in the list. */
    private static String stored(String chosen) {
        return TradingVenue.of(chosen).map(TradingVenue::code).orElse(chosen);
    }

    /** What decides without a preferred venue, for example "Aktie Frankfurt, Fonds Xetra, sonst der erste verfügbare Platz." */
    private static String rules(SelectionPolicy policy) {
        List<String> parts = new ArrayList<>();
        for (ListingRule rule : policy.rules()) {
            // An index stands on its own kind of venue only; there is nothing to choose.
            if (rule.instrumentType().isEmpty() || TradingVenue.of(rule.exchangeId()).isEmpty()) continue;
            parts.add(rule.instrumentType() + " " + TradingVenue.nameOf(rule.exchangeId()));
        }
        parts.add("sonst " + (policy.globalExchange().isEmpty() ? "" : TradingVenue.nameOf(policy.globalExchange()) + " oder ")
                + "der erste verfügbare Platz.");
        return String.join(", ", parts);
    }

    /** "xtr, tdg" as the list XTR, TDG; commas, semicolons and spaces separate alike. */
    static List<String> codes(String text) {
        return Arrays.stream((text == null ? "" : text).split("[,;\\s]+")).filter(code -> !code.isEmpty())
                .map(code -> code.toUpperCase(Locale.ROOT)).toList();
    }
}
