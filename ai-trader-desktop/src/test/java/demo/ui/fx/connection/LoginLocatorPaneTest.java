package demo.ui.fx.connection;

import com.aresstack.aitrader.adapter.comdirect.LoginLocators;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class LoginLocatorPaneTest {
    @Test
    void displaysDefaultsAsPromptsAndPersistsOnlyOverrides() throws Exception {
        FutureTask<Void> verification = new FutureTask<>(() -> {
            var defaults = LoginLocators.defaults();
            var pane = new LoginLocatorPane(defaults);
            var fields = pane.getChildren().stream().filter(TextField.class::isInstance)
                    .map(TextField.class::cast).toList();
            assertEquals(5, fields.size());
            assertTrue(fields.stream().allMatch(field -> field.getText().isEmpty()));
            assertEquals(defaults.username(), fields.get(1).getPromptText());
            assertEquals(defaults, pane.values());

            fields.get(1).setText("#custom-user");
            var overrides = pane.values();
            assertEquals("#custom-user", overrides.username());
            var reopened = new LoginLocatorPane(overrides);
            var reopenedFields = reopened.getChildren().stream().filter(TextField.class::isInstance)
                    .map(TextField.class::cast).toList();
            assertEquals("#custom-user", reopenedFields.get(1).getText());
            assertEquals(defaults.username(), reopenedFields.get(1).getPromptText());
            reopenedFields.get(1).clear();
            assertEquals(defaults, reopened.values());

            fields.get(4).setText("#custom-cookie");
            pane.getChildren().stream().filter(Button.class::isInstance)
                    .map(Button.class::cast).findFirst().orElseThrow().fire();
            assertTrue(fields.stream().allMatch(field -> field.getText().isEmpty()));
            assertEquals(defaults, pane.values());
            return null;
        });
        Platform.startup(() -> Platform.runLater(verification));
        try {
            verification.get(15, TimeUnit.SECONDS);
        } finally {
            Platform.exit();
        }
    }
}
