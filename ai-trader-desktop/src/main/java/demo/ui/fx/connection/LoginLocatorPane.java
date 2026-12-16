package demo.ui.fx.connection;

import com.aresstack.aitrader.adapter.comdirect.LoginLocators;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

final class LoginLocatorPane extends VBox {
    private final TextField form = new TextField();
    private final TextField username = new TextField();
    private final TextField pin = new TextField();
    private final TextField submit = new TextField();
    private final TextField cookie = new TextField();

    LoginLocatorPane(LoginLocators values) {
        setSpacing(6);
        setPadding(new Insets(10));
        Label help = new Label("Playwright-Locatoren. Änderungen gelten ab der nächsten Anmeldung.");
        help.setWrapText(true);
        Button reset = new Button("Standardwerte wiederherstellen");
        reset.setOnAction(event -> populate(LoginLocators.defaults()));
        getChildren().addAll(help, new Label("Loginformular"), form,
                new Label("Zugangsnummer"), username, new Label("PIN"), pin,
                new Label("Anmeldeschaltfläche"), submit, new Label("Cookie-Dialog: Ablehnen"), cookie, reset);
        populate(values);
    }

    private void populate(LoginLocators values) {
        form.setText(values.form());
        username.setText(values.username());
        pin.setText(values.pin());
        submit.setText(values.submit());
        cookie.setText(values.cookieReject());
    }

    LoginLocators values() {
        return new LoginLocators(form.getText(), username.getText(), pin.getText(), submit.getText(), cookie.getText());
    }
}
