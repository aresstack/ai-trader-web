package demo.ui.fx.settings;

import com.aresstack.aitrader.adapter.browser.BrowserChoice;
import com.aresstack.aitrader.adapter.browser.WebBrowser;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;
import javafx.application.Platform;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.prefs.Preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class BrowserChoiceBoxTest {
    static {
        MemoryPreferences.use();
    }

    private static final WebBrowser FIRST = browser("first", "Erster", true);
    private static final WebBrowser MISSING = browser("missing", "Fehlender", false);
    private static final WebBrowser THIRD = browser("third", "Dritter", true);

    private final Preferences store = Preferences.userRoot().node("browser-choice-box-test");

    @BeforeAll static void startToolkit() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @Test void whatIsNotInstalledIsGreyAndCannotBeTaken() throws Exception {
        BrowserChoice choice = new BrowserChoice(store, List.of(FIRST, MISSING, THIRD));
        onFx(() -> {
            BrowserChoiceBox box = new BrowserChoiceBox(choice);
            assertEquals(FIRST, box.getValue());
            assertEquals(List.of("Erster", "Fehlender (nicht installiert)", "Dritter"),
                    List.of(cell(box, 0).getText(), cell(box, 1).getText(), cell(box, 2).getText()));
            assertFalse(cell(box, 0).isDisabled());
            assertTrue(cell(box, 1).isDisabled());
            assertFalse(cell(box, 2).isDisabled());

            // As the arrow keys do it, which pass over a grey entry without asking.
            box.setValue(MISSING);
            assertEquals(FIRST, box.getValue());
            return null;
        });
    }

    @Test void aChoiceHoldsOnceItIsSaved() throws Exception {
        BrowserChoice choice = new BrowserChoice(store, List.of(FIRST, MISSING, THIRD));
        onFx(() -> {
            BrowserChoiceBox box = new BrowserChoiceBox(choice);
            box.setValue(THIRD);
            assertEquals(FIRST, choice.chosen(), "not before „Speichern“");
            box.save();
            assertEquals(THIRD, choice.chosen());
            return null;
        });
        assertEquals(THIRD, new BrowserChoice(store, List.of(FIRST, MISSING, THIRD)).chosen(), "also after a restart");
        choice.choose(FIRST);
    }

    private static ListCell<WebBrowser> cell(BrowserChoiceBox box, int index) {
        ListView<WebBrowser> list = new ListView<>(box.getItems());
        ListCell<WebBrowser> cell = box.getCellFactory().call(list);
        cell.updateListView(list);
        cell.updateIndex(index);
        return cell;
    }

    private static WebBrowser browser(String id, String label, boolean installed) {
        return new WebBrowser() {
            @Override public String id() {
                return id;
            }

            @Override public String label() {
                return label;
            }

            @Override public boolean installed() {
                return installed;
            }

            @Override public Browser start(Playwright playwright, BrowserType.LaunchOptions options) {
                throw new AssertionError("a setting starts nothing");
            }
        };
    }

    private static void onFx(java.util.concurrent.Callable<Void> action) throws Exception {
        FutureTask<Void> task = new FutureTask<>(action);
        Platform.runLater(task);
        task.get(60, TimeUnit.SECONDS);
    }
}
