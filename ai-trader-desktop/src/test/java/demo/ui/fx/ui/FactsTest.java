package demo.ui.fx.ui;

import demo.ui.fx.theme.ThemeManager;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Names and values move with the width of the window, and no value is ever cut. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class FactsTest {
    @BeforeAll static void start() {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
    }

    private static <T> T onFx(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }

    @Test void inANarrowColumnTheValuesMoveToTheRightAndStayWhole() throws Exception {
        onFx(() -> {
            Facts facts = new Facts();
            List<Label> values = new ArrayList<>();
            for (String[] pair : new String[][] {{"Verlust", "−290,40 € (−83 %)"}, {"Gewinnschwelle", "78,74 €"}, {"Hebel", "22,5"}}) {
                Label value = facts.add(pair[0]);
                value.setText(pair[1]);
                values.add(value);
            }
            StackPane place = new StackPane(facts);
            ThemeManager.get().style(new Scene(place, 600, 300));
            place.applyCss();
            double least = Math.ceil(facts.minWidth(-1));

            facts.resize(least, 100);
            facts.layout();
            for (Label value : values) {
                assertTrue(value.getWidth() >= value.prefWidth(-1) - 0.5, value.getText() + " is cut");
                assertEquals(least, value.getLayoutX() + value.getWidth(), 1, value.getText() + " stands at the right edge");
            }
            List<Label> names = facts.getChildrenUnmodifiable().stream().map(Label.class::cast).filter(label -> !values.contains(label)).toList();
            for (int k = 0; k < names.size(); k++) assertTrue(names.get(k).getLayoutX() + names.get(k).getWidth() < values.get(k).getLayoutX(), "a name and its value do not touch");

            facts.resize(least + 60, 100);
            facts.layout();
            assertEquals(1, values.stream().mapToDouble(Label::getLayoutX).distinct().count(), "with room for it they stand in one line");
            return null;
        });
    }
}
