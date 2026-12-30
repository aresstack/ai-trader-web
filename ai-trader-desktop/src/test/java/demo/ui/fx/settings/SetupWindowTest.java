package demo.ui.fx.settings;

import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.Theme;
import demo.ui.fx.setup.FirstStart;
import demo.ui.fx.setup.access.AccessState;
import demo.ui.fx.setup.access.KeePassAccess;
import demo.ui.fx.setup.access.ModelAccess;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.ui.SearchableChoice;
import javafx.application.Platform;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.StackPane;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The setup as somebody goes through it who has just installed the program, and as it is opened again from the settings. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class SetupWindowTest extends PagesOnScreen {
    private SetupWindow setup;
    private SetupWindow.View view;
    private FirstStart start;
    private int finished;

    /** A new installation, as the program finds it. */
    private void begin(Stage owner) throws Exception {
        Path home = directory.resolve("home");
        FirstStart.look(home);
        start = FirstStart.open(home).orElseThrow();
        open(owner, start, LARGE);
    }

    private void open(Stage owner, FirstStart start, Rectangle2D screen) throws Exception {
        onFx(() -> {
            setup = new SetupWindow(stores.pages()::steps, stores.backups);
            view = setup.build(owner, start, () -> finished++, screen);
            dialog = view.dialog;
            dialog.show();
            return null;
        });
        settle();
    }

    private Button next() {
        return control("setup-next");
    }

    /** The step the file names, as the program finds it on its next start. */
    private String keptStep() {
        return FirstStart.open(directory.resolve("home")).map(FirstStart::step).orElse("done");
    }

    @Test void fourStepsAreGoneThroughWithOneButton() throws Exception {
        begin(null);
        assertEquals(List.of("Anmelden", "Nachrichten und Daten", "Berater", "Mein Handel"), pages().stream().map(SettingsPage::title).toList());
        assertEquals("Einrichtung", stage().getTitle());
        assertEquals(Modality.NONE, dialog.getModality(), "KeePass and the browser are used meanwhile");
        assertTrue(next().isFocused(), "Enter goes on");
        assertEquals("Weiter", next().getText(), "the demo's KeePass is coupled");
        assertEquals("login", keptStep());

        act(next()::fire);
        assertEquals("data", nav().chosen().id());
        act(next()::fire);
        assertEquals("advisors", nav().chosen().id());
        assertEquals("advisors", keptStep());
        act(next()::fire);
        assertEquals("trader", nav().chosen().id());
        assertEquals("Fertig", next().getText());
        assertEquals(0, finished);
        assertFalse(stores.trader.chosen());

        act(next()::fire);
        assertFalse(dialog.isShowing());
        assertEquals(1, finished);
        assertTrue(stores.trader.chosen(), "whoever went through it has seen what the program goes by");
        assertEquals(TraderProfile.standard().lossPerTrade(), stores.trader.current().lossPerTrade());
        assertEquals("done", keptStep());
    }

    /** The button says beforehand whether something is kept here or left out. */
    @Test void aStepWithNothingInItIsSkipped() throws Exception {
        KeePassAccess keePass = stores.accesses.keePass();
        keePass.take(keePass.more().getFirst());
        stores.models.save("https://openrouter.ai/api/v1", "Neuer Eintrag", "", "", false, "");
        stores.accesses.find(ModelAccess.ID).orElseThrow().check();
        begin(null);
        assertEquals("Überspringen", next().getText());
        assertFalse(done("login"));
        assertTrue(find("keepass-entry").isDisabled(), "there is no entry to choose without KeePass");
        act(next()::fire);
        assertTrue(find("keys-need-keepass").isVisible(), "a key pasted here could not be kept");
        act(next()::fire);
        assertTrue(find("access-models-act").isDisabled(), "there is no key that could be tried");
        act(this.<Hyperlink>control("keys-need-keepass")::fire);
        assertEquals("login", nav().chosen().id(), "where it is coupled");
        act(() -> this.<Button>control("access-keepass-act").fire());
        assertTrue(keePass.coupled());
        assertFalse(find("keepass-entry").isDisabled());
        assertEquals("Weiter", next().getText());
        assertTrue(done("login"), "its tab shows it");
        act(next()::fire);
        assertFalse(find("keys-need-keepass").isVisible());
        act(next()::fire);
        assertFalse(find("access-models-act").isDisabled(), "the user may have put the key into KeePass by hand");
        act(() -> nav().choose(page("trader")));
        assertFalse(done("trader"));
        act(() -> nav().choose(page("login")));
        assertTrue(done("trader"), "seen and agreed to");
        assertTrue(stores.trader.chosen());
    }

    @Test void whatIsChosenInAStepIsKeptWhenItIsLeft() throws Exception {
        begin(null);
        act(() -> {
            this.<CheckBox>control("login-automatic").setSelected(true);
            this.<ComboBox<String>>control("keepass-entry").getEditor().setText("Mein comdirect-Eintrag");
        });
        assertFalse(stores.login.automatic());
        act(next()::fire);
        assertTrue(stores.login.automatic());
        assertEquals("Mein comdirect-Eintrag", stores.login.entryTitle());

        act(() -> nav().choose(page("trader")));
        act(() -> {
            this.<TextField>control("trader-loss").setText("40");
            view.dialog.close();
        });
        settle();
        assertEquals(Money.eur("40"), stores.trader.current().lossPerTrade(), "closing keeps the last step as well");
        assertEquals(1, finished);
        assertEquals("done", keptStep());
    }

    /** A step that cannot be kept as it stands says so, and is left out when the user goes on all the same. */
    @Test void whatIsIncompleteIsSaidAndLeftOut() throws Exception {
        begin(null);
        act(() -> {
            this.<CheckBox>control("login-automatic").setSelected(true);
            this.<ComboBox<String>>control("keepass-entry").getEditor().setText("");
        });
        Label message = control("settings-message");
        assertEquals("Automatische Anmeldung: Es fehlt der Eintrag aus KeePass.", message.getText());
        assertEquals("Überspringen", next().getText());
        act(next()::fire);
        assertEquals("data", nav().chosen().id());
        assertFalse(message.isVisible());
        assertFalse(stores.login.automatic());
    }

    @Test void theAdvisorsNeedTheirKeyFirst() throws Exception {
        stores.models.save("https://openrouter.ai/api/v1", "Neuer Eintrag", "", "", false, "");
        var access = stores.accesses.find(ModelAccess.ID).orElseThrow();
        access.check();
        begin(null);
        act(() -> nav().choose(page("advisors")));
        assertEquals(AccessState.Kind.MISSING, access.state().kind());
        assertTrue(this.<SearchableChoice>control("model-name").isDisabled());
        assertEquals("Überspringen", next().getText());
        act(() -> {
            TextField key = control("access-models-field");
            key.setText("DEMO-SCHLUESSEL");
            key.getOnAction().handle(null);
        });
        assertFalse(this.<SearchableChoice>control("model-name").isDisabled());
        assertFalse(this.<SearchableChoice>control("model-name").getText().isBlank(), "the recommended one, together with the key");
        assertEquals("Weiter", next().getText());
        assertNull(find("voice-generator-orpheus"), "what has to be fetched first is offered in the settings");
        assertEquals(List.of("", "qwen:Serena", "qwen:Ono_Anna"), this.<ComboBox<VoiceRows.Option>>control("voice-of-handel").getItems().stream()
                .map(VoiceRows.Option::voice).toList(), "only what can be heard right now");
    }

    /** The program is closed while the setup is open: it goes on at the same step the next time. */
    @Test void endingTheProgramLeavesItOpen() throws Exception {
        Stage owner = onFx(() -> {
            Stage window = new Stage();
            window.setScene(new Scene(new StackPane(), 600, 400));
            window.show();
            return window;
        });
        begin(owner);
        act(next()::fire);
        act(owner::close);
        assertFalse(dialog.isShowing());
        assertEquals(0, finished);
        assertEquals("data", keptStep());

        // The next start.
        open(null, FirstStart.open(directory.resolve("home")).orElseThrow(), LARGE);
        assertEquals("data", nav().chosen().id());
    }

    @Test void onlyANewInstallationOffersTheDataOfAnotherComputer() throws Exception {
        begin(null);
        Node restore = control("setup-restore");
        assertTrue(shown(restore));
        Path broken = Files.writeString(directory.resolve("keine-sicherung.zip"), "x");
        act(() -> view.read(broken));
        await(() -> control("settings-message").isVisible());
        assertFalse(restore.isDisabled());
        assertFalse(this.<Label>control("settings-message").getText().isBlank());
        close();

        open(null, null, LARGE);
        assertNull(find("setup-restore"), "who opens it again has data of their own here");
        act(next()::fire);
        act(dialog::close);
        assertEquals("done", keptStep());
    }

    @Test void theSettingsLeadToItAndKeepWhatIsEnteredThere() throws Exception {
        // As the menu does it: the call waits until the window is closed.
        Platform.runLater(() -> new SettingsWindow(stores.pages()::create).show(null, "trader"));
        settle();
        Parent settings = onFx(() -> Window.getWindows().getFirst().getScene().getRoot());
        SettingsNav tabs = (SettingsNav) settings.lookup("#settings-nav");
        act(() -> ((TextField) settings.lookup("#trader-loss")).setText("33"));
        act(() -> tabs.choose(tabs.getItems().getFirst()));
        act(((Button) settings.lookup("#setup-again"))::fire);
        assertEquals(List.of(), onFx(() -> List.copyOf(Window.getWindows())));
        assertEquals(1, stores.setUps);
        assertEquals(Money.eur("33"), stores.trader.current().lossPerTrade());
    }

    @Test void everyStepFitsIntoEveryWindow() throws Exception {
        for (Theme theme : Theme.values()) {
            for (Rectangle2D screen : List.of(LARGE, SMALL)) {
                onFx(() -> {
                    ThemeManager.get().preview(theme);
                    return null;
                });
                FirstStart.look(directory.resolve("home"));
                open(null, start == null ? start = FirstStart.open(directory.resolve("home")).orElseThrow() : start, screen);
                pictures("setup-" + theme.name().toLowerCase(Locale.ROOT) + (screen == LARGE ? "" : "-small"));
                checkEveryPage(screen == LARGE);
                onFx(() -> {
                    stage().setWidth(PagesDialog.MIN_WIDTH);
                    stage().setHeight(PagesDialog.MIN_HEIGHT);
                    return null;
                });
                settle();
                checkEveryPage(false);
                close();
                settle();
            }
        }
    }

    /** Whether the tab of a step says that the program has what it needs from it. */
    private boolean done(String step) {
        return "eingerichtet".equals(find("settings-tab-" + step).getAccessibleHelp());
    }

    private static void await(BooleanSupplier condition) throws Exception {
        long until = System.nanoTime() + 10_000_000_000L;
        while (!onFx(condition::getAsBoolean)) {
            assertTrue(System.nanoTime() < until, "still waiting");
            Thread.sleep(50);
        }
        settle();
    }
}
