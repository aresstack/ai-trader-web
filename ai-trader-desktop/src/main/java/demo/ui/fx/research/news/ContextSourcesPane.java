package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.port.AccessKeyVault;
import demo.ui.fx.ui.KeyPage;
import javafx.application.Platform;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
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
                    "Braucht einen Schlüssel. Hier eingetragen, wird er in KeePass im Eintrag „Marketaux“ gespeichert; du kannst "
                            + "den Eintrag auch selbst anlegen, mit dem Schlüssel als Passwort. Kostenlos sind 25 Abfragen "
                            + "am Tag mit je 3 Artikeln; das Programm fragt deshalb selten und zählt mit. Mehr gibt es ab 29 $ im Monat."},
            {"finnhub", "Finnhub (Unternehmensnachrichten aus den USA)",
                    "Braucht einen Schlüssel. Hier eingetragen, wird er in KeePass im Eintrag „Finnhub“ gespeichert; du kannst "
                            + "den Eintrag auch selbst anlegen, mit dem Schlüssel als Passwort. Der kostenlose Zugang ist "
                            + "laut Anbieter für die eigene, private Nutzung gedacht."}};

    /** Provider id, title of its KeePass entry, the address stored with the entry, and where a key is created. */
    private record Keyed(String entry, String location, KeyPage.Page page) {
    }

    private static final Map<String, Keyed> KEYED = Map.of(
            "marketaux", new Keyed("Marketaux", "https://api.marketaux.com", KeyPage.MARKETAUX),
            "finnhub", new Keyed("Finnhub", "https://finnhub.io", KeyPage.FINNHUB));

    private final ContextSettings settings;
    private final AccessKeyVault vault;
    private final Map<String, PasswordField> keys = new LinkedHashMap<>();
    private final Map<String, CheckBox> boxes = new LinkedHashMap<>();
    private final TextField argos = new TextField();

    /** @param vault where the keys live; it is asked off the UI thread */
    public ContextSourcesPane(ContextSettings settings, AccessKeyVault vault) {
        this.settings = settings;
        this.vault = vault;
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
            Keyed keyed = KEYED.get(provider[0]);
            if (keyed == null) continue;
            PasswordField key = new PasswordField();
            key.setId("context-key-" + provider[0]);
            key.setMaxWidth(520);
            key.setPromptText("Lese KeePass …");
            Hyperlink page = KeyPage.link();
            page.setId("context-key-page-" + provider[0]);
            page.setMaxWidth(520);
            keys.put(provider[0], key);
            getChildren().addAll(key, page);
            background("context-key-read", () -> {
                boolean present;
                try {
                    present = vault.read(keyed.entry()).filter(value -> !value.isBlank()).isPresent();
                } catch (RuntimeException unavailable) {
                    present = false;
                }
                boolean there = present;
                Platform.runLater(() -> {
                    key.setPromptText(there ? "In KeePass vorhanden (leer = unverändert)"
                            : "Schlüssel hier einfügen, er wird in KeePass gespeichert");
                    KeyPage.show(page, there ? java.util.Optional.empty() : java.util.Optional.of(keyed.page()));
                });
            });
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

    /**
     * Store the choice; an invalid address is reported by an {@link IllegalArgumentException} and nothing changes.
     * Keys typed here go to KeePass on a worker, because KeePass is asked; no settings file ever holds one.
     *
     * @param stored called on the UI thread once every typed key is in KeePass, with the reason when one could
     *               not be stored and an empty text otherwise; not called when no key was typed
     */
    public void save(java.util.function.Consumer<String> stored) {
        Map<String, Boolean> enabled = new LinkedHashMap<>();
        boxes.forEach((id, box) -> enabled.put(id, box.isSelected()));
        settings.save(enabled, argos.getText());
        Map<Keyed, String> typed = new LinkedHashMap<>();
        keys.forEach((id, field) -> {
            String key = field.getText() == null ? "" : field.getText().strip();
            if (!key.isEmpty()) typed.put(KEYED.get(id), key);
        });
        if (typed.isEmpty()) return;
        background("context-key-store", () -> {
            StringBuilder problems = new StringBuilder();
            typed.forEach((keyed, key) -> {
                try {
                    vault.store(keyed.entry(), keyed.location(), key);
                } catch (RuntimeException failure) {
                    problems.append(problems.isEmpty() ? "" : "\n").append("Der Schlüssel für ").append(keyed.entry())
                            .append(" wurde nicht gespeichert: ")
                            .append(failure.getMessage() == null ? "KeePass hat ihn nicht angenommen." : failure.getMessage());
                }
            });
            if (stored != null) Platform.runLater(() -> stored.accept(problems.toString()));
        });
    }

    private static void background(String name, Runnable work) {
        Thread thread = new Thread(work, name);
        thread.setDaemon(true);
        thread.start();
    }
}
