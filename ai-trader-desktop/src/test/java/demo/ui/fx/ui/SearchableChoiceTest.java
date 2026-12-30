package demo.ui.fx.ui;

import javafx.application.Platform;
import javafx.event.Event;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A long list is opened into a search; marked names stand first; nothing is chosen by accident. */
class SearchableChoiceTest {
    private static final List<String> MODELS = List.of("aion-labs/aion-2.0", "amazon/ergo-1.0",
            "anthropic/claude-haiku-5.5", "deepseek/deepseek-chat", "deepseek/deepseek-r1", "mistralai/mistral-5-flash",
            "openai/gpt-6.3-astra", "tngtech/DeepSeek-r1t-chimera");

    @Test void findsTheTypedWordsAnywhereInTheNameWhateverTheCase() {
        assertEquals(List.of("deepseek/deepseek-chat", "deepseek/deepseek-r1", "tngtech/DeepSeek-r1t-chimera"),
                SearchableChoice.matching(MODELS, " DeepSeek "));
        assertEquals(List.of("deepseek/deepseek-r1", "tngtech/DeepSeek-r1t-chimera"),
                SearchableChoice.matching(MODELS, "r1 deep"));
        assertEquals(MODELS, SearchableChoice.matching(MODELS, ""));
        assertEquals(List.of(), SearchableChoice.matching(MODELS, "nirgends"));
    }

    @Test void markedNamesStandFirstInAlphabeticalOrderAndTheOthersKeepTheirPlaces() {
        assertEquals(List.of("amazon/ergo-1.0", "openai/gpt-6.3-astra", "aion-labs/aion-2.0",
                        "anthropic/claude-haiku-5.5", "deepseek/deepseek-chat", "deepseek/deepseek-r1",
                        "mistralai/mistral-5-flash", "tngtech/DeepSeek-r1t-chimera"),
                SearchableChoice.favouritesFirst(MODELS, Set.of("openai/gpt-6.3-astra", "amazon/ergo-1.0", "not/offered")));
        assertEquals(MODELS, SearchableChoice.favouritesFirst(MODELS, Set.of()));
    }

    @EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
    @Test void openingTurnsTheFieldIntoASearchAndOnlyEnterOrAClickChooses() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // another test of this run started the toolkit
        }
        onFx(() -> {
            SearchableChoice choice = new SearchableChoice("Modell suchen");
            choice.setId("model-name");
            choice.setItems(MODELS);
            choice.setText("anthropic/claude-haiku-5.5");
            List<Set<String>> heard = new ArrayList<>();
            choice.setFavourites(List.of("mistralai/mistral-5-flash"));
            choice.enableFavourites(heard::add);
            VBox box = new VBox(8, new Label("Modell für das Gespräch (schnell)"), choice);
            box.setPadding(new Insets(12));
            Stage stage = new Stage();
            Scene scene = new Scene(box, 460, 420);
            demo.ui.fx.theme.ThemeManager.get().style(scene);
            stage.setScene(scene);
            stage.show();

            assertEquals("anthropic/claude-haiku-5.5", choice.textField().getText());
            press(choice, KeyCode.DOWN);
            assertTrue(choice.isSearching());
            assertEquals("", choice.textField().getText(), "the search starts empty");
            assertEquals("Modell suchen", choice.textField().getPromptText());
            assertEquals("mistralai/mistral-5-flash", choice.listed().get(0), "the marked model first");
            assertEquals(MODELS.size(), choice.listed().size());
            assertEquals("anthropic/claude-haiku-5.5", choice.getText(), "still what was chosen");

            choice.textField().setText("deepseek");
            assertEquals(3, choice.listed().size());
            snapshot(scene, "model-search-open");

            // A star marks without choosing and without closing the list.
            choice.toggleFavourite("tngtech/DeepSeek-r1t-chimera");
            assertTrue(choice.isSearching());
            assertEquals("tngtech/DeepSeek-r1t-chimera", choice.listed().get(0));
            assertEquals(Set.of("mistralai/mistral-5-flash", "tngtech/DeepSeek-r1t-chimera"), heard.get(heard.size() - 1));
            choice.toggleFavourite("tngtech/DeepSeek-r1t-chimera");
            assertEquals("deepseek/deepseek-chat", choice.listed().get(0), "back at its alphabetical place");

            press(choice, KeyCode.ESCAPE);
            assertFalse(choice.isSearching());
            assertEquals("anthropic/claude-haiku-5.5", choice.textField().getText(), "Escape keeps the choice");

            press(choice, KeyCode.DOWN);
            choice.textField().setText("SEEK r1");
            press(choice, KeyCode.DOWN);
            press(choice, KeyCode.ENTER);
            assertFalse(choice.isSearching());
            assertEquals("tngtech/DeepSeek-r1t-chimera", choice.getText());

            // A name the service does not list can still be entered: in the search and in the closed field.
            press(choice, KeyCode.DOWN);
            choice.textField().setText("local/my-model");
            assertEquals(List.of(), choice.listed());
            press(choice, KeyCode.ENTER);
            assertEquals("local/my-model", choice.getText());
            choice.textField().setText("typed/by-hand");
            assertEquals("typed/by-hand", choice.getText());
            stage.close();
            return null;
        });
    }

    @EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
    @Test void withOnlyListedNamesNothingElseCanBeChosenAndGreyOnesAreSkipped() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // another test of this run started the toolkit
        }
        onFx(() -> {
            SearchableChoice choice = new SearchableChoice("Suchen");
            choice.setItems(List.of("Hammer", "Bullisches Harami", "Bärisches Harami", "Doji"));
            choice.setText("Hammer");
            choice.setOnlyListed();
            choice.setOnOpening(() -> choice.setUnavailable(java.util.Map.of("Bullisches Harami", "nur im Tageschart")));
            List<String> heard = new ArrayList<>();
            choice.setOnChosen(heard::add);
            Stage stage = new Stage();
            Scene scene = new Scene(new VBox(8, choice), 300, 300);
            demo.ui.fx.theme.ThemeManager.get().style(scene);
            stage.setScene(scene);
            stage.show();
            assertFalse(choice.textField().isEditable(), "closed, it is a drop-down");

            press(choice, KeyCode.DOWN);
            assertTrue(choice.textField().isEditable());
            choice.textField().setText("harami");
            assertEquals(List.of("Bullisches Harami", "Bärisches Harami"), choice.listed(), "what is not possible stays in sight");
            press(choice, KeyCode.ENTER);
            assertEquals("Bärisches Harami", choice.getText(), "the first that can be chosen");
            assertEquals(List.of("Bärisches Harami"), heard);

            press(choice, KeyCode.DOWN);
            press(choice, KeyCode.UP);
            press(choice, KeyCode.ENTER);
            assertEquals("Hammer", choice.getText(), "the arrows pass over the grey one");

            press(choice, KeyCode.DOWN);
            choice.textField().setText("gibt es nicht");
            press(choice, KeyCode.ENTER);
            assertTrue(choice.isSearching(), "nothing to choose");
            press(choice, KeyCode.ESCAPE);
            assertEquals("Hammer", choice.getText());
            assertEquals(List.of("Bärisches Harami", "Hammer"), heard);
            stage.close();
            return null;
        });
    }

    private static void press(SearchableChoice choice, KeyCode code) {
        Event.fireEvent(choice.textField(), new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
    }

    private static void snapshot(Scene scene, String name) throws Exception {
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        WritableImage image = scene.snapshot(null);
        int width = (int) image.getWidth(), height = (int) image.getHeight();
        BufferedImage copy = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) copy.setRGB(x, y, image.getPixelReader().getArgb(x, y));
        }
        File directory = new File("build/ui-preview");
        directory.mkdirs();
        ImageIO.write(copy, "png", new File(directory, name + ".png"));
    }

    private static <T> T onFx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
