package demo.ui.fx.theme;

import demo.ui.fx.Theme;
import demo.ui.fx.settings.MemoryPreferences;
import javafx.application.Platform;
import javafx.css.CssMetaData;
import javafx.css.Styleable;
import javafx.scene.Scene;
import javafx.scene.control.Control;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** What is selected in a field can be read in every look. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class SelectedTextTest {
    static {
        MemoryPreferences.use();
    }

    @Test void selectedTextStandsOutFromTheColourBehindIt() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        TextField field = run(() -> new TextField("72"));
        TextArea area = run(() -> new TextArea("72"));
        Stage stage = run(() -> {
            Stage made = new Stage();
            made.setScene(new Scene(new VBox(field, area), 300, 200));
            ThemeManager.get().style(made.getScene());
            made.show();
            return made;
        });
        Theme before = run(() -> ThemeManager.get().theme());
        try {
            for (Theme theme : Theme.values()) {
                for (TextInputControl input : new TextInputControl[] {field, area}) {
                    run(() -> {
                        ThemeManager.get().select(theme);
                        input.requestFocus();
                        input.selectAll();
                        input.applyCss();
                        return null;
                    });
                    String where = theme + ", " + input.getClass().getSimpleName();
                    assertTrue(run(input::isFocused), where);
                    Color paper = run(() -> (Color) field.getBackground().getFills().getLast().getFill());
                    Color behind = over((Color) styled(input, "-fx-highlight-fill"), paper);
                    double contrast = contrast((Color) styled(input, "-fx-highlight-text-fill"), behind);
                    assertTrue(contrast >= 3, where + ": contrast " + contrast);
                }
            }
        } finally {
            run(() -> {
                ThemeManager.get().select(before);
                stage.close();
                return null;
            });
        }
    }

    @SuppressWarnings("unchecked")
    private static Object styled(Control control, String property) throws Exception {
        return run(() -> control.getCssMetaData().stream().filter(data -> data.getProperty().equals(property)).findFirst()
                .map(data -> ((CssMetaData<Styleable, Object>) data).getStyleableProperty(control).getValue()).orElseThrow());
    }

    private static Color over(Color colour, Color paper) {
        return paper.interpolate(Color.color(colour.getRed(), colour.getGreen(), colour.getBlue()), colour.getOpacity());
    }

    /** From 1, not to be told apart, to 21, black on white. */
    private static double contrast(Color one, Color other) {
        double first = luminance(one), second = luminance(other);
        return (Math.max(first, second) + 0.05) / (Math.min(first, second) + 0.05);
    }

    private static double luminance(Color colour) {
        return 0.2126 * linear(colour.getRed()) + 0.7152 * linear(colour.getGreen()) + 0.0722 * linear(colour.getBlue());
    }

    private static double linear(double part) {
        return part <= 0.03928 ? part / 12.92 : Math.pow((part + 0.055) / 1.055, 2.4);
    }

    private static <T> T run(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(30, TimeUnit.SECONDS);
    }
}
