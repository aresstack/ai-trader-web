package demo.ui.fx.settings;

import com.aresstack.aitrader.application.background.BackgroundModel;
import com.aresstack.aitrader.application.daily.DailyPreferences;
import com.aresstack.aitrader.application.daily.DailySettings;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import demo.ui.fx.toolwindow.Icons;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
import java.util.Map;
import java.util.function.Supplier;

/** "Tagesberichte": whether reports come by themselves and who writes them, which ones and at what time. */
final class ReportsPage extends SettingsPage {
    static final String ID = "daily";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm 'Uhr'");
    private static final int STEP = 15;

    private final DailyPreferences preferences;
    private final Supplier<BackgroundModel.Quote> price;
    private final ComboBox<DailySettings.Automatic> automatic = new ComboBox<>();
    private final Hyperlink cost = new Hyperlink();
    private final Map<DailyKind, CheckBox> wanted = new EnumMap<>(DailyKind.class);
    private final Map<DailyKind, ComboBox<LocalTime>> times = new EnumMap<>(DailyKind.class);
    private final CheckBox windows = new CheckBox("Beim Vorlesen die passenden Fenster zeigen");

    /** @param price what one report of the advisors costs at the most, or why they cannot write; may look up prices, so it is asked in the background */
    ReportsPage(DailyPreferences preferences, Supplier<BackgroundModel.Quote> price) {
        super(ID, "Tagesberichte", Icons.NEWS);
        this.preferences = preferences;
        this.price = price;
        DailySettings now = preferences.current();

        automatic.setId("daily-automatic");
        automatic.getItems().setAll(DailySettings.Automatic.values());
        Controls.named(automatic, DailySettings.Automatic::label);
        automatic.setValue(now.automatic());
        cost.setId("daily-cost");
        cost.getStyleClass().add("settings-link");
        cost.setWrapText(true);
        cost.managedProperty().bind(cost.visibleProperty());
        cost.visibleProperty().bind(automatic.valueProperty().isEqualTo(DailySettings.Automatic.ADVISORS).and(cost.textProperty().isNotEmpty()));
        cost.setOnAction(event -> turnTo(AdvisorsPage.ID + "/background-cents"));
        Label free = new Label();
        free.setId("daily-free");
        free.managedProperty().bind(free.visibleProperty());
        free.visibleProperty().bind(cost.visibleProperty().not());
        free.textProperty().bind(Bindings.createStringBinding(() -> automatic.getValue() == DailySettings.Automatic.ADVISORS ? "werden ermittelt" : "keine", automatic.valueProperty()));
        windows.setId("daily-windows-too");
        windows.setSelected(now.windows());

        SettingsSection section = section("Berichte zur Uhrzeit").help("Die Uhrzeit vor New York gilt für die Eröffnung um 15:30 Uhr. In den Wochen, in denen nur eine Seite "
                        + "des Atlantiks die Uhr umgestellt hat, verschiebt sie sich mit.")
                .row("Von selbst", "Steht hier „Aus“, entsteht ein Bericht erst, wenn du die Tagesberichte öffnest. Aus Daten kostet er nichts. Schreiben ihn die Berater, "
                        + "kostet er Guthaben, zusammen höchstens so viel am Tag, wie unter „Berater“ erlaubt ist. Darüber hinaus entsteht er aus Daten.", automatic)
                .row("Kosten je Bericht", new HBox(free, cost));
        BooleanBinding off = automatic.valueProperty().isEqualTo(DailySettings.Automatic.OFF);
        for (DailyKind kind : DailyKind.values()) {
            DailySettings.Slot slot = now.slot(kind);
            CheckBox box = new CheckBox(kind == DailyKind.WEEK ? "Wochenbericht am Samstag" : kind.noun());
            box.setId("daily-on-" + kind.id());
            box.setSelected(slot.on());
            box.disableProperty().bind(off);
            ComboBox<LocalTime> time = new ComboBox<>();
            time.setId("daily-time-" + kind.id());
            for (int minute = 0; minute < 24 * 60; minute += STEP) time.getItems().add(LocalTime.MIDNIGHT.plusMinutes(minute));
            if (!time.getItems().contains(slot.time())) time.getItems().add(slot.time());
            time.getItems().sort(null);
            Controls.named(time, TIME::format);
            time.setValue(slot.time());
            time.disableProperty().bind(off.or(box.selectedProperty().not()));
            wanted.put(kind, box);
            times.put(kind, time);
            section.choice(box, time);
        }
        section("Vorlesen").check(windows, "Spricht der Bericht über eine Aktie, einen Schein oder einen Termin, kommt dessen Fenster nach vorn. "
                + "Dasselbe schaltet das Fenstersymbol über dem Bericht.");
    }

    @Override protected boolean told() {
        return true;
    }

    @Override protected void shown() {
        Thread.ofVirtual().name("Preis der Berichte").start(() -> {
            BackgroundModel.Quote quote = price.get();
            Platform.runLater(() -> cost.setText(quote.possible() ? quote.words() : quote.obstacle()));
        });
    }

    @Override protected void save() {
        preferences.change(settings -> {
            DailySettings next = settings.withAutomatic(automatic.getValue()).withWindows(windows.isSelected());
            for (DailyKind kind : DailyKind.values()) next = next.withSlot(kind, new DailySettings.Slot(wanted.get(kind).isSelected(), times.get(kind).getValue()));
            return next;
        });
    }
}
