package demo.ui.fx.settings;

import com.aresstack.aitrader.adapter.keepass.BrokerLoginSettings;
import com.aresstack.aitrader.application.analysts.RatingWeight;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.finder.FinderKind;
import demo.ui.fx.informer.FinderDefaults;
import demo.ui.fx.toolwindow.Icons;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;

import java.util.Map;
import java.util.stream.Collectors;

/** "Informer und Finder": how fresh company data is kept, which ratings of analysts step back, and the criteria new finder searches start with. */
final class ResearchPage extends SettingsPage {
    private final BrokerLoginSettings settings;
    private final FinderDefaults finders;
    private final Spinner<Integer> days;
    private final RatingLimitFields ratings;
    private final SettingsSection criteria;
    private final Subscription changes;

    /** @param weight which ratings step back; null where nobody shows any */
    ResearchPage(BrokerLoginSettings settings, RatingWeight weight, FinderDefaults finders) {
        super("research", "Informer und Finder", Icons.BUILDING);
        this.settings = settings;
        this.finders = finders;
        days = Controls.number(0, 365, settings.informerRefreshDays(), 1);
        days.setId("informer-days");
        section("Fundamentaldaten und Analysten").row("Aktualisieren, wenn älter als", "0 = nur manuell über das "
                + "Aktualisieren-Symbol im Fenster. Jede Erhebung wird als eigener Schnappschuss abgelegt, ältere bleiben vergleichbar. "
                + "Wartet ein Kursalarm auf neue Analystenbewertungen, werden die dieser Aktie werktags stündlich gelesen.",
                days, new Label("Tage"));
        ratings = weight == null ? null : new RatingLimitFields(weight);
        if (ratings != null) ratings.addTo(section("Blasse Zeilen bei Analysten"));

        criteria = section("Standardkriterien der Derivate-Finder").help("Standardkriterien je Finder und Zertifikatetyp, z. B. "
                + "Emittent oder Restlaufzeit; jede neue Suche startet damit. Gespeichert werden sie im Finder: "
                + "⋯ → „Aktuelle Kriterien als Standard speichern“.");
        list();
        changes = finders.onChange(ignored -> Platform.runLater(this::list));
    }

    /** One entry per finder; removing one holds at once. */
    private void list() {
        criteria.clear();
        Map<String, Map<String, String>> stored = finders.all();
        if (stored.isEmpty()) {
            Label none = new Label("Keine gespeichert");
            none.setId("finder-defaults-none");
            none.getStyleClass().add("settings-empty");
            criteria.wide(none);
        }
        stored.forEach((key, values) -> {
            Label text = new Label(FinderDefaults.describe(key) + ": " + values.entrySet().stream()
                    .map(entry -> entry.getKey() + " = " + entry.getValue()).collect(Collectors.joining("; ")));
            Button drop = new Button("Entfernen");
            int slash = key.indexOf('/');
            drop.setOnAction(event -> finders.clear(FinderKind.valueOf(key.substring(0, slash)), key.substring(slash + 1)));
            criteria.line(text, drop);
        });
    }

    @Override protected void closed() {
        changes.close();
    }

    @Override protected boolean told() {
        return true;
    }

    @Override protected void save() {
        settings.saveInformerRefreshDays(Controls.commit(days));
        if (ratings != null) ratings.save();
    }
}
