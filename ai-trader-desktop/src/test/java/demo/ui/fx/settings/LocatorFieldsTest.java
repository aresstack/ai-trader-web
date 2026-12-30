package demo.ui.fx.settings;

import com.aresstack.aitrader.adapter.comdirect.LoginLocators;
import javafx.application.Platform;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An empty field stands for the default and shows it as its prompt; only what differs stands in the field. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class LocatorFieldsTest {
    @Test void showsDefaultsAsPromptsAndKeepsOnlyWhatDiffers() throws Exception {
        FutureTask<Void> verification = new FutureTask<>(() -> {
            LoginLocators defaults = LoginLocators.defaults();
            LocatorFields fresh = new LocatorFields(defaults);
            assertEquals(5, fresh.fields().size());
            assertTrue(fresh.fields().stream().allMatch(field -> field.getText().isEmpty()));
            assertEquals(defaults.username(), fresh.fields().get(1).getPromptText());
            assertEquals(defaults, fresh.values());

            fresh.fields().get(1).setText("  #custom-user ");
            assertEquals("#custom-user", fresh.values().username());
            LocatorFields reopened = new LocatorFields(fresh.values());
            assertEquals("#custom-user", reopened.fields().get(1).getText());
            assertEquals(defaults.username(), reopened.fields().get(1).getPromptText());
            reopened.fields().get(1).clear();
            assertEquals(defaults, reopened.values());

            fresh.fields().get(4).setText("#custom-cookie");
            fresh.resetButton().fire();
            assertTrue(fresh.fields().stream().allMatch(field -> field.getText().isEmpty()));
            assertEquals(defaults, fresh.values());
            return null;
        });
        Platform.startup(verification);
        verification.get(15, TimeUnit.SECONDS);
    }
}
