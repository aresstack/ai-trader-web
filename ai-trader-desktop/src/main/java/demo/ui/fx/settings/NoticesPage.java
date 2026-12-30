package demo.ui.fx.settings;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.product.ProductMemory;
import demo.ui.fx.notify.NoticeSettings;
import demo.ui.fx.notify.NoticeSound;
import demo.ui.fx.sound.IndicatorSound;
import demo.ui.fx.toolwindow.Icons;
import javafx.beans.binding.Bindings;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/** "Meldungen": how an alarm makes itself heard, the hours in which it keeps quiet, and when the user hears of their products. */
final class NoticesPage extends SettingsPage {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm 'Uhr'");

    private final NoticeSettings settings;
    private final ComboBox<String> sound = new ComboBox<>();
    private final CheckBox repeat = new CheckBox("Klingeln, bis ich bestätige");
    private final CheckBox speak = new CheckBox("Ansage durch");
    private final ComboBox<String> advisor = new ComboBox<>();
    private final CheckBox system = new CheckBox("Windows-Benachrichtigung");
    private final CheckBox exits = new CheckBox("Nach einem Kauf Stopp und Ziel anbieten");
    private final CheckBox quiet = new CheckBox("Von");
    private final ComboBox<LocalTime> from = new ComboBox<>();
    private final ComboBox<LocalTime> until = new ComboBox<>();
    private final ProductReminderFields products;

    /**
     * @param systemProblem why the operating system shows no notices here; empty when it does
     * @param products      null without a depot whose products could be watched
     */
    NoticesPage(NoticeSettings settings, String systemProblem, ProductMemory products) {
        super("notices", "Meldungen", Icons.BELL);
        this.settings = settings;
        NoticeSettings.Choice now = settings.current();

        sound.setId("notice-sound");
        sound.getItems().addAll(NoticeSettings.SILENT, NoticeSettings.BELL);
        for (IndicatorSound instrument : IndicatorSound.values()) sound.getItems().add(instrument.id());
        Controls.named(sound, NoticesPage::name);
        sound.setValue(now.sound());
        // Heard at once, kept only when the window is saved.
        sound.valueProperty().addListener((observable, before, chosen) -> NoticeSound.sample(chosen));

        repeat.setId("notice-repeat");
        repeat.setSelected(now.repeat());

        speak.setId("notice-speak");
        speak.setSelected(now.speak());
        advisor.setId("notice-advisor");
        for (Advisor one : Advisor.staff()) advisor.getItems().add(one.id());
        Controls.named(advisor, id -> Advisor.staff().stream().filter(one -> one.id().equals(id)).map(Advisor::name).findFirst().orElse(id));
        advisor.setValue(now.advisor());
        advisor.disableProperty().bind(speak.selectedProperty().not());

        system.setId("notice-system");
        system.setSelected(now.system() && systemProblem.isEmpty());
        system.setDisable(!systemProblem.isEmpty());

        exits.setId("notice-exits");
        exits.setSelected(now.exits());

        quiet.setId("notice-quiet");
        quiet.setSelected(now.quiet());
        hours(from, "notice-quiet-from", now.from());
        hours(until, "notice-quiet-until", now.until());

        section("Alarme").row("Ton", "Steigt der Kurs, klingt der Ton steigend, fällt er, fallend. Der Schalter an der Uhr stellt alle Töne ab.", sound)
                .check(repeat, "Ein Alarm klingelt in wachsendem Abstand wieder, bis du seine Karte anklickst oder schließt.")
                .choice(speak, advisor)
                .check(system, systemProblem.isEmpty() ? "Erscheint, solange AiTrader nicht im Vordergrund ist. Ein Klick darauf holt das Programm nach vorn."
                        : systemProblem)
                .check(exits, "Kaufst du ohne Stopp oder Ziel, fragt eine Karte, ob das Programm dort Bescheid sagen soll.");
        section("Ruhezeit").help("In dieser Zeit erscheinen nur die Karten im Programm: kein Ton, keine Ansage, keine Windows-Benachrichtigung.")
                .choice(quiet, from, new Label("bis"), until);
        this.products = products == null ? null : new ProductReminderFields(products);
        if (products != null) this.products.addTo(section("Deine Scheine"));
    }

    private void hours(ComboBox<LocalTime> choice, String id, LocalTime chosen) {
        choice.setId(id);
        for (int half = 0; half < 48; half++) choice.getItems().add(LocalTime.MIDNIGHT.plusMinutes(half * 30L));
        if (!choice.getItems().contains(chosen)) choice.getItems().add(chosen);
        choice.getItems().sort(null);
        Controls.named(choice, TIME::format);
        choice.setValue(chosen);
        choice.disableProperty().bind(Bindings.not(quiet.selectedProperty()));
    }

    private static String name(String sound) {
        if (sound.equals(NoticeSettings.SILENT)) return "Kein Ton";
        if (sound.equals(NoticeSettings.BELL)) return "Glocke";
        return IndicatorSound.parse(sound).map(IndicatorSound::label).orElse(sound);
    }

    @Override protected boolean told() {
        return true;
    }

    @Override protected void save() {
        settings.change(choice -> {
            NoticeSettings.Choice next = choice.withSound(sound.getValue()).withRepeat(repeat.isSelected()).withSpeak(speak.isSelected())
                    .withAdvisor(advisor.getValue()).withQuiet(quiet.isSelected(), from.getValue(), until.getValue()).withExits(exits.isSelected());
            // Where the operating system shows none, the wish stays as it was for a computer that does.
            return system.isDisable() ? next : next.withSystem(system.isSelected());
        });
        if (products != null) products.save();
    }
}
