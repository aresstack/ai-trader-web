package demo.ui.fx.research.news;

import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Choice of the outside providers that tell the advisors and the news window about US companies, and the
 * address of the user's own Argos for reading an article behind a headline.
 */
public final class ContextSourcesPane extends VBox {
    /** Provider id, name and what the user has to know before switching it on. */
    static final String[][] PROVIDERS = {
            {"gdelt", "GDELT (weltweite Schlagzeilen, kostenlos, ohne Schlüssel)",
                    "Sucht Unternehmen über ihren Namen und liefert Überschrift, Verlag und Link der letzten Tage. "
                            + "Erlaubt eine Abfrage alle fünf Sekunden; daran hält sich das Programm."},
            {"marketaux", "Marketaux (Finanznachrichten mit Stimmung je Unternehmen)",
                    "Braucht einen Schlüssel: KeePass-Eintrag „Marketaux“, Schlüssel als Passwort. Kostenlos sind 25 Abfragen "
                            + "am Tag mit je 3 Artikeln; das Programm fragt deshalb selten und zählt mit. Mehr gibt es ab 29 $ im Monat."},
            {"finnhub", "Finnhub (Unternehmensnachrichten aus den USA)",
                    "Braucht einen Schlüssel: KeePass-Eintrag „Finnhub“, Schlüssel als Passwort. Der kostenlose Zugang ist "
                            + "laut Anbieter für die eigene, private Nutzung gedacht."}};

    private final ContextSettings settings;
    private final Map<String, CheckBox> boxes = new LinkedHashMap<>();
    private final TextField argos = new TextField();

    public ContextSourcesPane(ContextSettings settings) {
        this.settings = settings;
        setSpacing(6);
        setId("context-sources");
        Label title = new Label("Anbieter für US-Unternehmen");
        title.setStyle("-fx-font-weight: bold;");
        getChildren().addAll(title, note("Diese Anbieter liefern den Beratern und dem Nachrichtenfenster Meldungen zu US-Werten. "
                + "Sie lassen sich einzeln ein- und ausschalten; fehlt ein Schlüssel, bleibt der Anbieter still."));
        for (String[] provider : PROVIDERS) {
            CheckBox box = new CheckBox(provider[1]);
            box.setId("context-" + provider[0]);
            box.setSelected(settings.enabled(provider[0]));
            boxes.put(provider[0], box);
            getChildren().addAll(box, note(provider[2]));
        }
        Label reader = new Label("Artikel lesen über Argos");
        reader.setStyle("-fx-font-weight: bold;");
        argos.setId("context-argos");
        argos.setPromptText("z. B. http://127.0.0.1:8085/");
        argos.setText(settings.argos());
        getChildren().addAll(reader, argos, note("Adresse, unter der dein Argos läuft. Ein Berater öffnet darüber auf Wunsch einen einzelnen "
                + "Artikel hinter einer Überschrift. Verlangt Argos eine Anmeldung, gehört das Zugangstoken in den KeePass-Eintrag „Argos“. "
                + "Bezahlschranken werden nicht umgangen, und Seiten, die ein Verlag für automatisches Lesen sperrt, bleiben zu."));
    }

    private static Label note(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.setMaxWidth(520);
        label.getStyleClass().add("muted");
        return label;
    }

    /** Store the choice; an invalid address is reported by an {@link IllegalArgumentException} and nothing changes. */
    public void save() {
        Map<String, Boolean> enabled = new LinkedHashMap<>();
        boxes.forEach((id, box) -> enabled.put(id, box.isSelected()));
        settings.save(enabled, argos.getText());
    }
}
