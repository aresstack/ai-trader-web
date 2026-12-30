package demo.ui.fx.settings;

import com.aresstack.aitrader.adapter.browser.BrowserChoice;
import com.aresstack.aitrader.adapter.comdirect.LoginLocatorSettings;
import com.aresstack.aitrader.adapter.keepass.BrokerLoginSettings;
import demo.ui.fx.setup.access.Accesses;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;

/**
 * "Anmeldung": whether the program logs in by itself and with which entry of KeePass, its browser and how long the
 * web session is kept, and on a sheet of their own the locators of the login page, which only matter when comdirect
 * changes it. KeePass itself is coupled on the page of the accesses.
 */
final class LoginPage extends SettingsPage {
    /** A key, its ring on the left. */
    static final String KEY = "M8 7.5 A4.5 4.5 0 1 0 8 16.5 A4.5 4.5 0 1 0 8 7.5 Z M12.5 12 H21 V15.5 M17 12 V14.5";

    private final BrokerLoginSettings settings;
    private final Accesses accesses;
    private final LoginLocatorSettings locatorSettings;
    private final AutomaticLogin login;
    private final BrowserChoiceBox browser = new BrowserChoiceBox(BrowserChoice.get());
    private final CheckBox headless = new CheckBox("Ohne Browserfenster anmelden");
    private final CheckBox keepAlive = new CheckBox("Sitzung aktiv halten, solange AiTrader läuft");
    private final Spinner<Integer> keepAliveMinutes;
    private final LocatorFields locators;

    LoginPage(BrokerLoginSettings settings, Accesses accesses, LoginLocatorSettings locatorSettings) {
        super("login", "Anmeldung", KEY);
        this.settings = settings;
        this.accesses = accesses;
        this.locatorSettings = locatorSettings;
        locators = new LocatorFields(locatorSettings.load());
        login = new AutomaticLogin(settings, accesses, () -> turnTo(AccessPage.ID), this::tell);

        headless.setId("login-headless");
        headless.setSelected(settings.headless());
        headless.disableProperty().bind(login.on().not());
        login.on().addListener((observable, before, enabled) -> {
            if (!enabled) headless.setSelected(false);
        });
        keepAlive.setId("keep-alive");
        keepAlive.setSelected(settings.keepAlive());
        keepAliveMinutes = Controls.number(1, 9, settings.keepAliveMinutes(), 1);
        keepAliveMinutes.setId("keep-alive-minutes");
        keepAliveMinutes.disableProperty().bind(keepAlive.selectedProperty().not());

        sheet("Anmeldung");
        login.addTo(section("Automatische Anmeldung"));
        section("Browser")
                .row("Browser", "Er öffnet die Anmeldung und die Firmendaten von comdirect, und unsichtbar rechnet in ihm der Python-Code "
                        + "des Forschungsberaters. Was nicht installiert ist, ist grau. Eine laufende Sitzung behält ihren Browser.", browser)
                .check(headless, "Der Browser der Anmeldung bleibt unsichtbar. Möglich ist das nur zusammen mit der "
                        + "automatischen Anmeldung.");
        section("Sitzung")
                .check(keepAlive, "comdirect beendet die Sitzung nach etwa zehn Minuten ohne Anfrage. AiTrader sendet dann in diesem "
                        + "Abstand eine Anfrage mit der angemeldeten Sitzung; die Verbindungsdiagnose protokolliert jede Antwort.")
                .row("Anfrage alle", keepAliveMinutes, new Label("Minuten"));

        sheet("Anmeldeseite");
        locators.addTo(section("Felder der Anmeldeseite").help("Woran das Programm die Felder auf der Seite von comdirect erkennt. "
                + "Das braucht nur, wer die automatische Anmeldung nach einer Änderung dieser Seite reparieren will. "
                + "Leere Felder verwenden den angezeigten Standard. Änderungen gelten ab der nächsten Anmeldung."));
        tell();
    }

    private void tell() {
        problem(login.problem());
    }

    /** KeePass is asked for its entries when the page is looked at, not whenever the settings open. */
    @Override protected void shown() {
        accesses.look();
    }

    @Override protected void closed() {
        login.close();
    }

    @Override protected void save() {
        var values = locators.values();
        login.save(headless.isSelected());
        settings.saveKeepAlive(keepAlive.isSelected(), Controls.commit(keepAliveMinutes));
        browser.save();
        locatorSettings.save(values);
    }
}
