package demo.ui.fx.settings;

import com.aresstack.aitrader.application.background.BackgroundModel;
import com.aresstack.aitrader.application.background.Spending;
import com.aresstack.aitrader.application.port.Subscription;
import demo.ui.fx.present.AdvisorRights;
import demo.ui.fx.toolwindow.Icons;
import javafx.application.Platform;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;

/**
 * "Berater": what advisors may take away in the user's windows, and what language models may cost when the program
 * asks them by itself.
 */
final class AdvisorsPage extends SettingsPage {
    private final BackgroundModel background;
    private final CheckBox byItself = new CheckBox("Darf von selbst fragen");
    private final ComboBox<Integer> most = new ComboBox<>();
    private SettingsSection costs;
    private Subscription following = () -> { };

    /** @param background what the program asks by itself; null where that is not installed, its cards are left out then */
    AdvisorsPage(BackgroundModel background) {
        super("advisors", "Berater", Icons.CHAT);
        this.background = background;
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

    @Override protected void save() {
        if (background != null) background.limit(new BackgroundModel.Limits(byItself.isSelected(), most.getValue()));
    }

    @Override protected void closed() {
        following.close();
    }
}
