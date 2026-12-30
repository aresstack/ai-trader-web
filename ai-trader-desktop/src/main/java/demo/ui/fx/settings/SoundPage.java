package demo.ui.fx.settings;

import demo.ui.fx.header.BellSound;
import demo.ui.fx.sound.SoundDevice;
import demo.ui.fx.sound.SoundSwitch;
import demo.ui.fx.toolwindow.Icons;
import javafx.scene.control.ComboBox;

/** "Ton": the device the application plays on. Applies at once, answered with a bell stroke while sounds are on. */
final class SoundPage extends SettingsPage {
    SoundPage(SoundDevice setting) {
        super("sound", "Ton", Icons.SPEAKER);
        String standard = System.getProperty("os.name", "").startsWith("Windows") ? "Windows-Standardgerät" : "Standardgerät";
        boolean missing = setting.missing();
        ComboBox<String> device = new ComboBox<>();
        device.setId("sound-device");
        device.getItems().add("");
        device.getItems().addAll(setting.available());
        if (missing) device.getItems().add(setting.chosen());
        Controls.named(device, name -> name.isEmpty() ? standard
                : missing && name.equals(setting.chosen()) && setting.missing()
                        ? name + " (fehlt, es spielt das " + standard + ")" : name);
        device.setValue(setting.chosen());
        device.valueProperty().addListener((observable, before, name) -> {
            setting.choose(name);
            if (SoundSwitch.get().on()) BellSound.strike();
        });
        section("Ausgabe").row("Ausgabegerät", "Hier spielen Glocke, Börsenmusik und die Stimme der Berater. Mit dem "
                + standard + " folgt der Ton dem Gerät, das im Betriebssystem gewählt ist. Nach der Wahl schlägt die Glocke einmal, "
                + "wenn die Töne an der Uhr eingeschaltet sind.", device);
    }
}
