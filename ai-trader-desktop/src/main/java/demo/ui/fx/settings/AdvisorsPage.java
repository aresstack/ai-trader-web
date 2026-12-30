package demo.ui.fx.settings;

import com.aresstack.aitrader.application.advisors.VoiceGenerators;
import com.aresstack.aitrader.application.background.BackgroundModel;
import com.aresstack.aitrader.application.background.Spending;
import com.aresstack.aitrader.application.port.Subscription;
import demo.ui.fx.assistant.ModelSettings;
import demo.ui.fx.assistant.VoiceSettings;
import demo.ui.fx.present.AdvisorRights;
import demo.ui.fx.setup.access.Access;
import demo.ui.fx.setup.access.Accesses;
import demo.ui.fx.setup.access.ModelAccess;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.KeyPage;
import javafx.application.Platform;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;

import java.util.List;

/**
 * "Berater": the language models they answer with, who reads aloud and in which voice, and on a sheet of their own what
 * they may take away in the user's windows and what language models may cost when the program asks them by itself.
 */
final class AdvisorsPage extends SettingsPage {
    static final String ID = "advisors";
    private static final String OPEN_CALL = "Frei sprechen", TURNS_CALL = "Abwechselnd, nach dem Signalton";
    private static final double WIDTH = 360;

    private final BackgroundModel background;
    /** Null where the advisors have no models to choose; their sheets are left out then. */
    private final AdvisorChoices advisors;
    private final Accesses accesses;
    private ModelRows models;
    private final CheckBox outside = new CheckBox("Forschungsberater: Arbeit an Claude übergeben");
    private final TextField address = new TextField();
    private final ComboBox<String> entry = new ComboBox<>();
    /** What the service lacks; a click leads to where it is entered. */
    private final Hyperlink lacking = new Hyperlink();
    private final Label problem = new Label();
    /** What was asked last, so that leaving a field without a change asks nobody. */
    private String askedAddress = "", askedEntry = "";
    private boolean filling;
    private VoiceRows voices;
    private final ComboBox<String> call = new ComboBox<>();
    private GeneratorRows generators;
    private final CheckBox byItself = new CheckBox("Darf von selbst fragen");
    private final ComboBox<Integer> most = new ComboBox<>();
    private SettingsSection costs;
    private Subscription following = () -> { };

    /**
     * @param background what the program asks by itself; null where that is not installed, its cards are left out then
     * @param advisors   the models and voices; null leaves their sheets out
     */
    AdvisorsPage(BackgroundModel background, AdvisorChoices advisors, Accesses accesses) {
        super(ID, "Berater", Icons.CHAT);
        this.background = background;
        this.advisors = advisors;
        this.accesses = accesses;
        if (advisors != null) {
            models();
            voices();
        }
        sheet("Rechte und Kosten");
        ComboBox<AdvisorRights.Level> erase = new ComboBox<>();
        erase.setId("advisor-erase-drawings");
        erase.getItems().setAll(AdvisorRights.Level.values());
        erase.setValue(AdvisorRights.eraseUserDrawings());
        erase.valueProperty().addListener((observable, before, level) -> AdvisorRights.setEraseUserDrawings(level));
        section("Rechte im Chart").row("Meine Zeichnungen löschen", "Ob ein Berater Zeichnungen löschen darf, die du im Chart "
                + "gemacht hast. Zeichnen, Muster hervorheben, Indikatoren ein- und ausblenden und seine eigenen Zeichnungen wieder "
                + "wegnehmen darf er immer.", erase);
        if (background != null) costs();
    }

    // ── Language models ───────────────────────────────────────

    private void models() {
        ModelSettings.Choice now = advisors.models().get();
        models = new ModelRows(advisors, accesses.worker());
        outside.setId("model-outside-research");
        outside.setSelected(now.outsideResearch());
        address.setId("model-address");
        address.setText(now.address());
        address.setMaxWidth(WIDTH);
        address.setPrefWidth(WIDTH);
        address.setOnAction(event -> load());
        address.focusedProperty().addListener((observable, before, focused) -> {
            if (!focused) load();
        });
        entry.setId("model-keepass-entry");
        entry.setEditable(true);
        entry.setMaxWidth(WIDTH);
        entry.setPrefWidth(WIDTH);
        entry.setValue(now.entry());
        entry.valueProperty().addListener((observable, before, title) -> load());
        lacking.setId("model-lacking");
        lacking.getStyleClass().add("settings-link");
        lacking.managedProperty().bind(lacking.visibleProperty());
        lacking.setVisible(false);
        lacking.setOnAction(event -> turnTo(AccessPage.ID + "/access-" + ModelAccess.ID));
        problem.setId("model-problem");
        problem.setWrapText(true);
        problem.managedProperty().bind(problem.textProperty().isNotEmpty());
        problem.visibleProperty().bind(problem.managedProperty());

        sheet("Modelle");
        models.addTo(section("Sprachmodelle").help("Die Berater antworten mit einem Sprachmodell. Bezahlt wird nach Verbrauch, was heute "
                + "zusammenkam, steht unter „Rechte und Kosten“."));
        section("Dienst")
                .row("Adresse", "Jeder Dienst, der das Protokoll von OpenAI spricht, zum Beispiel OpenRouter oder ein eigenes Ollama "
                        + "(http://localhost:11434/v1).", address)
                .row("Eintrag in KeePass", "Sein Passwort ist der Schlüssel des Dienstes. Es geht nur an diese Adresse.", entry)
                .wide(lacking).wide(problem);
        section("Forschung").check(outside, "Alles, was du dem Forschungsberater sagst, geht dann an Claude, das schnelle Modell sagt nur einen "
                + "Satz dazwischen. Claude antwortet nur, solange er im Chat gerade arbeitet.");
    }

    /** Asks the service that stands in the fields, unless that is the one asked last. */
    private void load() {
        if (filling) return;
        String where = address.getText().strip();
        String title = title(entry);
        if (where.equals(askedAddress) && title.equals(askedEntry)) return;
        askedAddress = where;
        askedEntry = title;
        models.load(where, title, answer -> {
            boolean needsKey = KeyPage.ofService(where).isPresent();
            lacking.setText("Der Eintrag „" + title + "“ hat noch keinen Schlüssel");
            lacking.setVisible(needsKey && !answer.key());
            problem.setText(lacking.isVisible() ? "" : answer.problem());
        });
    }

    private static String title(ComboBox<String> entry) {
        String text = entry.getEditor().getText();
        return text == null ? "" : text.strip();
    }

    /** The entries KeePass has; what stands in the field stays. */
    private void entries() {
        accesses.worker().execute(() -> {
            List<String> titles = advisors.models().entries();
            Platform.runLater(() -> {
                if (entry.getItems().equals(titles)) return;
                // Filling the list is not a choice.
                filling = true;
                String chosen = entry.getEditor().getText();
                entry.getItems().setAll(titles);
                entry.setValue(chosen);
                entry.getEditor().setText(chosen);
                filling = false;
            });
        });
    }

    // ── Voices ────────────────────────────────────────────────

    private void voices() {
        voices = new VoiceRows(advisors, accesses.worker(), false);
        sheet("Stimmen");
        SettingsSection card = section("Wer spricht").help("Wer angehakt ist, liest seine neuen Antworten von selbst vor.");
        voices.addTo(card);
        VoiceSettings settings = advisors.voice().settings();
        if (settings != null) {
            call.setId("call-manner");
            call.setPrefWidth(VoiceRows.WIDTH);
            call.getItems().setAll(OPEN_CALL, TURNS_CALL);
            call.setValue(settings.takingTurns() ? TURNS_CALL : OPEN_CALL);
            card.row("Am Telefon", "Frei sprechen: Das Mikrofon bleibt offen, und der Berater hört auf zu reden, sobald du etwas sagst. "
                    + "Geräusche und ein „mhm“ unterbrechen ihn nicht.", call);
        }
        VoiceGenerators more = advisors.voice().generators();
        if (more == null) return;
        generators = new GeneratorRows(more, accesses.worker(), () -> view().getScene() != null, voices::show);
        generators.addTo(section("Weitere Stimmen").help("Diese Stimmen klingen lebendiger. Sie laufen auf der Grafikkarte dieses Rechners "
                + "und werden erst geladen, wenn du es hier sagst."));
    }

    // ── Costs ─────────────────────────────────────────────────

    private void costs() {
        BackgroundModel.Limits limits = background.limits();
        byItself.setId("background-on");
        byItself.setSelected(limits.on());
        most.setId("background-cents");
        most.getItems().addAll(5, 10, 20, 50, 100, 200);
        if (!most.getItems().contains(limits.centsPerDay())) most.getItems().add(limits.centsPerDay());
        most.getItems().sort(null);
        Controls.named(most, cents -> "höchstens " + Spending.words(cents) + " am Tag");
        most.setValue(limits.centsPerDay());
        most.disableProperty().bind(byItself.selectedProperty().not());
        section("KI im Hintergrund").help("Kleine Arbeiten gibt das Programm von selbst an dein Sprachmodell, zum Beispiel Nachrichten "
                        + "übersetzen oder Berichte formulieren. Alle zusammen bleiben unter dieser Grenze. Ohne KI siehst du, was das Programm selbst weiß.")
                .choice(byItself, most);
        costs = section("Kosten heute").help("Gespräche mit den Beratern und alles, was du selbst anklickst, zählen hier mit, werden aber "
                + "nie gestoppt.");
        fill();
        following = background.onChange(() -> Platform.runLater(this::fill));
    }

    private void fill() {
        Spending today = background.today();
        costs.clear();
        if (today.items().isEmpty()) {
            costs.line(new Label("Heute wurde noch kein Sprachmodell gefragt."));
            return;
        }
        for (Spending.Item item : today.dearestFirst()) {
            costs.line(new Label(item.purpose() + (item.byItself() ? " (von selbst)" : "")), new Label(item.words()));
        }
        if (today.items().size() > 1) costs.line(new Label("Zusammen"), new Label(Spending.words(today.cents())));
    }

    @Override protected void shown() {
        if (advisors == null) return;
        entries();
        load();
        if (generators != null) generators.watch();
    }

    @Override protected boolean told() {
        return true;
    }

    @Override protected void save() {
        if (background != null) background.limit(new BackgroundModel.Limits(byItself.isSelected(), most.getValue()));
        if (advisors == null) return;
        voices.save();
        VoiceSettings settings = advisors.voice().settings();
        boolean turns = TURNS_CALL.equals(call.getValue());
        if (settings != null && turns != settings.takingTurns()) settings.setTakingTurns(turns);
        if (models.save(address.getText().strip(), title(entry), outside.isSelected())) {
            // Another service, or a model where there was none: every window that lacked the advisors learns of it.
            accesses.find(ModelAccess.ID).ifPresent(access -> accesses.worker().execute(access::check));
        }
    }

    @Override protected void closed() {
        following.close();
        if (advisors == null) return;
        voices.close();
        if (generators != null) generators.close();
    }
}
