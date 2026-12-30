package demo.ui.fx.settings;

import com.aresstack.aitrader.adapter.comdirect.LoginLocators;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;

import java.util.List;

/** The locators of comdirect's login page. An empty field stands for the default, which it shows as its prompt. */
final class LocatorFields {
    private final LoginLocators defaults = LoginLocators.defaults();
    private final TextField form = field("locator-form", defaults.form());
    private final TextField username = field("locator-username", defaults.username());
    private final TextField pin = field("locator-pin", defaults.pin());
    private final TextField submit = field("locator-submit", defaults.submit());
    private final TextField cookie = field("locator-cookie", defaults.cookieReject());
    private final Button reset = new Button("Standardwerte wiederherstellen");

    LocatorFields(LoginLocators values) {
        reset.setId("locator-reset");
        reset.setOnAction(event -> show(defaults));
        show(values);
    }

    void addTo(SettingsSection section) {
        section.row("Loginformular", form).row("Zugangsnummer", username).row("PIN", pin)
                .row("Anmeldeschaltfläche", submit).row("Cookie-Dialog: Ablehnen", cookie).buttons(reset);
    }

    /** In the order of the page: form, access number, PIN, button, cookie dialog. */
    List<TextField> fields() {
        return List.of(form, username, pin, submit, cookie);
    }

    Button resetButton() {
        return reset;
    }

    LoginLocators values() {
        return new LoginLocators(value(form), value(username), value(pin), value(submit), value(cookie));
    }

    private void show(LoginLocators values) {
        showOverride(form, values.form());
        showOverride(username, values.username());
        showOverride(pin, values.pin());
        showOverride(submit, values.submit());
        showOverride(cookie, values.cookieReject());
    }

    private static TextField field(String id, String standard) {
        TextField field = new TextField();
        field.setId(id);
        field.setPromptText(standard);
        return field;
    }

    private static void showOverride(TextField field, String value) {
        field.setText(value.equals(field.getPromptText()) ? "" : value);
    }

    private static String value(TextField field) {
        String text = field.getText();
        return text == null || text.isBlank() ? field.getPromptText() : text.strip();
    }
}
