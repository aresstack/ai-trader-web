package demo.ui.fx.settings;

import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.sources.DataSources;
import com.aresstack.aitrader.application.sources.SourceNeed;
import com.aresstack.aitrader.application.sources.Watched;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.research.sources.ProviderKeys;
import demo.ui.fx.research.sources.SourceCatalog;
import demo.ui.fx.setup.access.Access;
import demo.ui.fx.setup.access.Access.Entry;
import demo.ui.fx.setup.access.AccessState;
import demo.ui.fx.setup.access.Accesses;
import demo.ui.fx.setup.access.BrokerAccess;
import demo.ui.fx.setup.access.FakeAccess;
import demo.ui.fx.setup.access.KeePassAccess;
import demo.ui.fx.setup.access.SourceAccess;
import demo.ui.fx.setup.access.TestVault;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.ui.KeyPage;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Dialog;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/** The page "Zugänge" as it is used: a key is pasted and works, or the page says what is in the way. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class AccessPageTest {
    static {
        MemoryPreferences.use();
    }

    private static final String RIGHT = "DEMO-RICHTIG";

    private final TestVault vault = new TestVault();
    private final DataSources sources = new DataSources(Clock.systemUTC());
    private final AtomicBoolean on = new AtomicBoolean(true);
    private final AtomicReference<String> contact = new AtomicReference<>("");
    private final List<String> opened = new ArrayList<>();
    private final ExecutorService worker = Executors.newVirtualThreadPerTaskExecutor();
    private Accesses accesses;
    private Dialog<Void> dialog;

    @BeforeAll static void startToolkit() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    /** Two providers: one with a key and a switch that knows a single right key, one that wants a line of text. */
    @BeforeEach void providers() throws Exception {
        MemoryPreferences.forget();
        ProviderKeys keys = new ProviderKeys(() -> vault);
        String finnhub = SourceCatalog.FINNHUB.id();
        sources.add(SourceCatalog.FINNHUB, () -> on.get() ? keys.need("Finnhub") : new SourceNeed(SourceNeed.Kind.SWITCHED_OFF, "ausgeschaltet"), () -> {
            if (RIGHT.equals(vault.keys.get("Finnhub"))) sources.answered(finnhub, Watched.NEWS, 7, Duration.ZERO);
            else sources.failed(finnhub, Watched.NEWS, "Finnhub lehnt den Schlüssel ab", SourceNeed.Kind.KEY, Duration.ZERO);
        });
        sources.add(SourceCatalog.SEC, null, () -> sources.answered(SourceCatalog.SEC.id(), Watched.FILINGS, 3, Duration.ZERO));
        KeePassAccess keePass = new KeePassAccess(vault.coupling());
        Access withKey = new SourceAccess(new Access.Offer(finnhub, "Finnhub", "Nachrichten", "kostenlos", "Hilfe",
                List.of(new Access.Page("Schlüssel bei Finnhub anlegen", KeyPage.FINNHUB.address()))), sources, keePass,
                Entry.key(key -> {
                    vault.store("Finnhub", "", key);
                    keys.forget();
                }), on::set);
        Access withText = new SourceAccess(new Access.Offer(SourceCatalog.SEC.id(), "SEC", "Meldungen", "kostenlos", "Hilfe", List.of()),
                sources, keePass, Entry.text("Name und E-Mail-Adresse", contact::get, contact::set), null);
        accesses = new Accesses(keePass, List.of(new Accesses.Group(Accesses.LOGIN, "Anmeldung", List.of(keePass)),
                new Accesses.Group(Accesses.DATA, "Daten", List.of(withKey, withText))), worker);
        KeyPage.openWith(opened::add);
    }

    @AfterEach void close() throws Exception {
        KeyPage.openWith(null);
        onFx(() -> {
            if (dialog != null) dialog.close();
            ThemeManager.get().preview(Theme.METAL);
            return null;
        });
        worker.shutdownNow();
    }

    private void open() throws Exception {
        dialog = onFx(() -> {
            Dialog<Void> built = new SettingsWindow(() -> List.of(new AccessPage(accesses))).build(null, "access", new Rectangle2D(0, 0, 1920, 1040));
            built.show();
            return built;
        });
    }

    @Test void aPastedKeyIsKeptAtOnceAndWorks() throws Exception {
        open();
        await("the states load by themselves", () -> state("keepass").equals("funktioniert") && state("finnhub").equals("fehlt"));
        assertTrue(onFx(() -> asksFor("finnhub")));
        assertFalse(onFx(() -> find("access-finnhub-problem").isVisible()), "what was never set up is no trouble");
        onFx(() -> {
            links().getFirst().fire();
            return null;
        });
        assertEquals(List.of(KeyPage.FINNHUB.address()), opened);

        paste("finnhub", "  " + RIGHT + "\n");
        await("it works", () -> state("finnhub").equals("funktioniert"));
        assertEquals(Map.of("Finnhub", RIGHT), vault.keys);
        await("the field is gone", () -> !asksFor("finnhub"));
        assertEquals("", onFx(() -> field("finnhub").getText()), "the key stands nowhere in the window");
        picture("access-page-works");
    }

    @Test void aWrongKeyIsNamedAndReplaced() throws Exception {
        open();
        await("the field is there", () -> state("finnhub").equals("fehlt"));
        paste("finnhub", "DEMO-FALSCH");
        await("the provider refuses it", () -> state("finnhub").equals("Schlüssel abgelehnt"));
        assertEquals("Finnhub lehnt den Schlüssel ab", text("access-finnhub-problem"));
        assertTrue(onFx(() -> asksFor("finnhub") && field("finnhub").getText().isEmpty()), "ready for another one");
        picture("access-page-refused");
        paste("finnhub", RIGHT);
        await("it works", () -> state("finnhub").equals("funktioniert") && !find("access-finnhub-problem").isVisible());

        // Another key for one that works.
        choose("finnhub", "Anderen Schlüssel einfügen");
        await("the field is back", () -> asksFor("finnhub"));
        paste("finnhub", "DEMO-FALSCH");
        await("the provider refuses it", () -> state("finnhub").equals("Schlüssel abgelehnt"));
    }

    /** The usual order of somebody new: the key is copied first, KeePass is coupled afterwards. */
    @Test void aKeyPastedBeforeKeePassIsCoupledIsNotLost() throws Exception {
        vault.uncoupled();
        open();
        await("nothing is there", () -> state("keepass").equals("nicht gekoppelt") && state("finnhub").equals("fehlt"));
        assertEquals("Koppeln", text("access-keepass-act"));
        assertEquals(List.of("KeePass herunterladen", "KeePassRPC herunterladen"),
                onFx(() -> links().stream().limit(2).map(Labeled::getText).toList()));
        paste("finnhub", RIGHT);
        await("the reason is said", () -> text("access-finnhub-problem").equals("KeePass ist nicht gekoppelt."));
        assertEquals(RIGHT, onFx(() -> field("finnhub").getText()));
        assertEquals("Finnhub ist noch nicht gespeichert.", text("settings-message"));
        onFx(() -> {
            button("Speichern").fire();
            return null;
        });
        assertTrue(dialog.isShowing(), "the window does not close over it");
        picture("access-page-uncoupled");

        press("access-keepass-act");
        await("the key went into KeePass by itself", () -> state("finnhub").equals("funktioniert"));
        assertEquals(Map.of("Finnhub", RIGHT), vault.keys);
        await("nothing is in the way any more", () -> !find("settings-message").isVisible());
        onFx(() -> {
            button("Speichern").fire();
            return null;
        });
        assertFalse(dialog.isShowing());
    }

    /** Whoever logs in for the first time learns here what to do meanwhile and why it did not work. */
    @Test void aLoginSaysWhatToDoAndWhyItFailed() throws Exception {
        CountDownLatch refused = new CountDownLatch(1);
        ConnectionController broker = onFx(() -> new ConnectionController(new BrokerSessionPort() {
            @Override public boolean isConnected() {
                return false;
            }

            @Override public void connect() {
                try {
                    refused.await();
                } catch (InterruptedException ended) {
                    Thread.currentThread().interrupt();
                }
                throw new IllegalStateException("comdirect ist nicht erreichbar.");
            }

            @Override public void close() {
            }
        }));
        try {
            Access login = onFx(() -> new BrokerAccess(broker, sources));
            accesses = new Accesses(accesses.keePass(), List.of(new Accesses.Group(Accesses.LOGIN, "Anmeldung", List.of(login))), worker);
            open();
            assertEquals("nicht angemeldet", state(BrokerAccess.ID));
            assertFalse(onFx(() -> find("access-comdirect-problem").isVisible()), "nobody has tried yet");
            press("access-comdirect-act");
            await("what the user has to do", () -> text("access-comdirect-problem").contains("photoTAN"));
            assertEquals("Anmelden", text("access-comdirect-act"));
            assertTrue(onFx(() -> find("access-comdirect-act").isDisabled()), "it is on its way");
            refused.countDown();
            await("the reason", () -> text("access-comdirect-problem").equals("comdirect ist nicht erreichbar."));
            assertEquals("nicht angemeldet", state(BrokerAccess.ID));
            assertFalse(onFx(() -> find("access-comdirect-act").isDisabled()), "it can be tried again");
        } finally {
            onFx(() -> {
                broker.close();
                return null;
            });
        }
    }

    @Test void aProviderIsSwitchedOffAndOn() throws Exception {
        vault.keys.put("Finnhub", RIGHT);
        open();
        await("it works", () -> state("finnhub").equals("funktioniert"));
        choose("finnhub", "Ausschalten");
        await("it is off", () -> state("finnhub").equals("ausgeschaltet"));
        assertFalse(on.get());
        assertEquals("Einschalten", text("access-finnhub-act"));
        assertFalse(onFx(() -> asksFor("finnhub")), "its key is still there");
        press("access-finnhub-act");
        await("it works again", () -> state("finnhub").equals("funktioniert"));
        assertEquals("Prüfen", text("access-finnhub-act"));
    }

    /** The way from a window that lacks an access: its field is in sight and waits for the key, also while the page still grows. */
    @Test void anotherWindowLeadsToExactlyOneAccess() throws Exception {
        List<Access> many = new ArrayList<>();
        for (int i = 0; i < 12; i++) many.add(new FakeAccess("other-" + i, AccessState.Kind.MISSING));
        Access wanted = accesses.find("finnhub").orElseThrow();
        many.add(wanted);
        many.add(new FakeAccess("last", AccessState.Kind.MISSING));
        accesses = new Accesses(accesses.keePass(), List.of(new Accesses.Group(Accesses.DATA, "Daten", many)), worker);
        dialog = onFx(() -> {
            Dialog<Void> built = new SettingsWindow(() -> List.of(new AccessPage(accesses)))
                    .build(null, "access/access-finnhub", new Rectangle2D(0, 0, 1000, 560));
            built.show();
            return built;
        });
        await("the field is in sight", () -> {
            if (!asksFor("finnhub")) return false;
            Node view = dialog.getDialogPane().lookup(".scroll-pane .viewport");
            return view.localToScene(view.getLayoutBounds()).contains(field("finnhub").localToScene(field("finnhub").getLayoutBounds()));
        });
        assertEquals("access-finnhub-field", onFx(() -> dialog.getDialogPane().getScene().getFocusOwner().getId()));
        picture("access-page-led-to");
    }

    /** What is no secret is typed, and holds as soon as the field is left. */
    @Test void aLineOfTextHoldsWhenTheFieldIsLeft() throws Exception {
        open();
        await("the field is there", () -> state("sec-filings").equals("fehlt"));
        onFx(() -> {
            dialog.getDialogPane().getScene().getWindow().requestFocus();
            field("sec-filings").requestFocus();
            field("sec-filings").setText("Erika Beispiel, erika@example.org");
            return null;
        });
        await("the window has the focus", () -> field("sec-filings").isFocused());
        assertEquals("", contact.get());
        onFx(() -> {
            find("access-finnhub-act").requestFocus();
            return null;
        });
        await("it holds", () -> state("sec-filings").equals("funktioniert"));
        assertEquals("Erika Beispiel, erika@example.org", contact.get());

        choose("sec-filings", "Ändern");
        await("the field is back with what holds", () -> asksFor("sec-filings")
                && field("sec-filings").getText().equals("Erika Beispiel, erika@example.org"));
        onFx(() -> {
            field("sec-filings").setText("");
            field("sec-filings").fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
            return null;
        });
        await("it is taken back", () -> state("sec-filings").equals("fehlt"));
        assertEquals("", contact.get());
    }

    private void paste(String access, String text) throws Exception {
        onFx(() -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(text);
            Clipboard.getSystemClipboard().setContent(content);
            TextField field = field(access);
            field.requestFocus();
            // As Ctrl+V and the context menu do it.
            field.paste();
            return null;
        });
    }

    /** Opens the menu of an access and takes the entry with this text. */
    private void choose(String access, String text) throws Exception {
        press("access-" + access + "-more");
        await("the menu is open", () -> menu() != null);
        onFx(() -> {
            MenuItem item = menu().getItems().stream().filter(entry -> text.equals(entry.getText())).findFirst()
                    .orElseThrow(() -> new AssertionError(menu().getItems().stream().map(MenuItem::getText).toList().toString()));
            menu().hide();
            Event.fireEvent(item, new javafx.event.ActionEvent());
            return null;
        });
    }

    private static ContextMenu menu() {
        return Window.getWindows().stream().filter(ContextMenu.class::isInstance).map(ContextMenu.class::cast).filter(Window::isShowing)
                .findFirst().orElse(null);
    }

    private void press(String id) throws Exception {
        onFx(() -> {
            ((Button) find(id)).fire();
            return null;
        });
    }

    private void picture(String name) throws Exception {
        for (Theme theme : Theme.values()) {
            onFx(() -> {
                ThemeManager.get().preview(theme);
                UiPreview.write(dialog.getDialogPane(), name + "-" + theme.name().toLowerCase() + ".png");
                return null;
            });
        }
    }

    private List<Hyperlink> links() {
        return dialog.getDialogPane().lookupAll(".key-page-link").stream().map(Hyperlink.class::cast).filter(link -> link.getParent().isVisible()).toList();
    }

    private Button button(String text) {
        return dialog.getDialogPane().lookupAll(".button").stream().map(Button.class::cast).filter(button -> text.equals(button.getText()))
                .findFirst().orElseThrow();
    }

    /** Whether the field of this access is there to be filled in. */
    private boolean asksFor(String access) {
        Node field = dialog.getDialogPane().lookup("#access-" + access + "-field");
        return field != null && field.getParent().isVisible();
    }

    private TextField field(String access) {
        return (TextField) find("access-" + access + "-field");
    }

    private String state(String access) {
        return ((Labeled) find("access-" + access + "-state")).getText();
    }

    private String text(String id) throws Exception {
        return onFx(() -> ((Labeled) find(id)).getText());
    }

    private Node find(String id) {
        Node node = dialog.getDialogPane().lookup("#" + id);
        if (node == null) throw new AssertionError(id);
        return node;
    }

    private static void await(String what, Callable<Boolean> condition) throws Exception {
        for (int attempt = 0; attempt < 200; attempt++) {
            if (onFx(condition)) return;
            Thread.sleep(50);
        }
        fail(what);
    }

    private static <T> T onFx(Callable<T> work) throws Exception {
        if (Platform.isFxApplicationThread()) return work.call();
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(20, TimeUnit.SECONDS);
    }
}
