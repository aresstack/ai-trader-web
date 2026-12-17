package demo.ui.fx.design;

import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Render the design preview in both themes to build/ui-preview for visual review. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class DesignPreviewRenderTest {
    @Test void rendersBothThemes() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        try {
            for (Theme theme : Theme.values()) {
                FutureTask<Boolean> task = new FutureTask<>(() -> {
                    Parent root = DesignPreviewApp.build(theme);
                    Stage stage = new Stage();
                    Scene scene = new Scene(root, 1500, 900);
                    theme.apply(scene);
                    stage.setScene(scene);
                    stage.show();
                    root.applyCss();
                    root.layout();
                    UiPreview.write(root, "design-" + theme.name().toLowerCase() + ".png");
                    boolean hasRails = root.lookupAll(".tool-button").size() >= 8;
                    stage.close();
                    return hasRails;
                });
                Platform.runLater(task);
                assertTrue(task.get(15, TimeUnit.SECONDS), "rails must show the registered tools");
            }
        } finally {
            Platform.exit();
        }
    }
}
