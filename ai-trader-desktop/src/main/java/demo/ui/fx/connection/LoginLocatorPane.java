package demo.ui.fx.connection;

import com.aresstack.aitrader.adapter.comdirect.LoginLocators;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

final class LoginLocatorPane extends VBox {
    private final LoginLocators defaults = LoginLocators.defaults();
    private final TextField form = new TextField();
    private final TextField username = new TextField();
    private final TextField pin = new TextField();
    private final TextField submit = new TextField();
    private final TextField cookie = new TextField();

    LoginLocatorPane(LoginLocators values) {
        setSpacing(6);
        setPadding(new Insets(10));
        Label help = new Label("Leere Felder verwenden den angezeigten Standard. Änderungen gelten ab der nächsten Anmeldung.");
        help.setWrapText(true);
        Button reset = new Button("Standardwerte wiederherstellen");
        reset.setOnAction(event -> populate(defaults));
        getChildren().addAll(help, new Label("Loginformular"), form,
                new Label("Zugangsnummer"), username, new Label("PIN"), pin,
                new Label("Anmeldeschaltfläche"), submit, new Label("Cookie-Dialog: Ablehnen"), cookie, reset);
        configurePrompts();
        populate(values);
    }

    private void configurePrompts() {
        form.setPromptText(defaults.form());
        username.setPromptText(defaults.username());
        pin.setPromptText(defaults.pin());
        submit.setPromptText(defaults.submit());
        cookie.setPromptText(defaults.cookieReject());
    }

    private void populate(LoginLocators values) {
        showOverride(form, values.form());
        showOverride(username, values.username());
        showOverride(pin, values.pin());
        showOverride(submit, values.submit());
        showOverride(cookie, values.cookieReject());
    }

    private void showOverride(TextField field, String value) {
        field.setText(value.equals(field.getPromptText()) ? "" : value);
    }

    LoginLocators values() {
        return new LoginLocators(effectiveValue(form), effectiveValue(username),
                effectiveValue(pin), effectiveValue(submit), effectiveValue(cookie));
    }

    private String effectiveValue(TextField field) {
        String text = field.getText();
        return text == null || text.isBlank() ? field.getPromptText() : text.strip();
    }
}
