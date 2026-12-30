package demo.ui.fx.settings;

import demo.ui.fx.present.AdvisorRights;
import demo.ui.fx.toolwindow.Icons;
import javafx.scene.control.ComboBox;

/** "Berater": what advisors may take away in the user's windows. Applies at once. */
final class AdvisorsPage extends SettingsPage {
    AdvisorsPage() {
        super("advisors", "Berater", Icons.CHAT);
        ComboBox<AdvisorRights.Level> erase = new ComboBox<>();
        erase.setId("advisor-erase-drawings");
        erase.getItems().setAll(AdvisorRights.Level.values());
        erase.setValue(AdvisorRights.eraseUserDrawings());
        erase.valueProperty().addListener((observable, before, level) -> AdvisorRights.setEraseUserDrawings(level));
        section("Rechte im Chart").row("Meine Zeichnungen löschen", "Ob ein Berater Zeichnungen löschen darf, die du im Chart "
                + "gemacht hast. Zeichnen, Muster hervorheben, Indikatoren ein- und ausblenden und seine eigenen Zeichnungen wieder "
                + "wegnehmen darf er immer.", erase);
    }
}
