package demo.ui.fx;

import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import demo.ui.fx.settings.MemoryPreferences;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextArea;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static demo.ui.fx.DemoDesk.press;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** "Etwas stimmt nicht" in the running program: from the menu to the file, in which nothing says who the user is and what they hold. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ProblemReportInTheProgramTest {
    static {
        MemoryPreferences.use();
    }

    @TempDir Path home;
    @TempDir Path user;
    private DemoDesk desk;

    @BeforeEach void start() throws Exception {
        desk = DemoDesk.open(home);
        // Restored with the other properties when the desk closes.
        System.setProperty("user.home", Files.createDirectories(user.resolve("Mustermann")).toString());
        Files.createDirectories(user.resolve("Mustermann").resolve("Downloads"));
        desk.run(new WorkspaceCommand.ActivatePerspective("trading"));
        await("the depot is there", () -> onFx(() -> desk.context().accountOverview().portfolioProperty().get() != null));
    }

    @AfterEach void stop() throws Exception {
        onFx(() -> {
            for (Window window : List.copyOf(Window.getWindows())) if (window != desk.stage()) window.hide();
            return null;
        });
        desk.close();
    }

    @Test void fromTheMenuToTheFile() throws Exception {
        onFx(() -> {
            // The main menu, as it opens with a click.
            Button menu = (Button) desk.stage().getScene().getRoot().lookupAll(".icon-button").stream()
                    .filter(found -> found instanceof Button button && button.getTooltip() != null && button.getTooltip().getText().equals("Menü")).findFirst().orElseThrow();
            menu.fire();
            ContextMenu shown = Window.getWindows().stream().filter(ContextMenu.class::isInstance).map(ContextMenu.class::cast).findFirst().orElseThrow();
            MenuItem entry = shown.getItems().stream().filter(item -> "Etwas stimmt nicht …".equals(item.getText())).findFirst().orElseThrow();
            assertEquals("Hilfe", shown.getItems().get(shown.getItems().indexOf(entry) + 1).getText());
            shown.hide();
            entry.fire();
            return null;
        });
        await("the texts are read", () -> onFx(() -> control("report-save", Button.class).filter(save -> !save.isDisabled()).isPresent()));
        desk.shot("report-in-the-program.png");
        press("report-save");
        await("the file is there", () -> onFx(() -> control("report-file", Hyperlink.class).isPresent()));
        Map<String, byte[]> inside = unpacked();
        assertEquals(List.of("bild-1.png", "zustand.txt", "protokoll.txt"), List.copyOf(inside.keySet()));

        // The log names the exchanges. One of the demo's begins like a security of the watchlist, "DEMO-G", and is nobody's secret.
        String told = (text(inside, "zustand.txt") + text(inside, "protokoll.txt")).replace("DEMO-GTX", "gettex");
        assertTrue(told.contains("Demo-Modus"), told);
        assertTrue(told.contains("Trading"), told);
        // The code of a venue is nothing of the user's; that of Demo gettex begins like the id of a share.
        String withoutVenue = told.replace("[DEMO-GTX]", "[]");
        for (String own : own()) assertFalse(withoutVenue.contains(own), () -> own + " stands in the report:\n" + lines(withoutVenue, own));
        assertFalse(told.contains("Mustermann"), "the user's name in a path");

        BufferedImage picture = ImageIO.read(new java.io.ByteArrayInputStream(inside.get("bild-1.png")));
        assertEquals(1500, picture.getWidth());
        assertTrue(greyIn(picture) > 40, "the depot, the watchlist and the status bar are covered");
    }

    /** What nobody else should learn: accounts, and what the user holds and watches. */
    private Set<String> own() throws Exception {
        return onFx(() -> {
            Set<String> own = new LinkedHashSet<>();
            desk.context().accountOverview().accounts().stream().filter(account -> !PracticeAccounts.isPractice(account)).forEach(account -> own.add(account.value()));
            for (AccountPosition position : desk.context().accountOverview().portfolioProperty().get().positions()) own.add(position.instrumentId());
            desk.context().watchlists().all().stream().filter(list -> list.index().isEmpty()).flatMap(list -> list.entries().stream()).forEach(entry -> {
                own.add(entry.instrumentName());
                own.add(entry.isin());
                own.add(entry.wkn());
            });
            // What the user has subscribed to; the invented ones of the demo.
            own.addAll(List.of("Zölle Halbleiter", "Demo-Weltnachrichten"));
            own.removeIf(String::isBlank);
            assertTrue(own.size() > 5, own.toString());
            return own;
        });
    }

    private static String lines(String told, String own) {
        return String.join("\n", told.lines().filter(line -> line.contains(own)).limit(5).toList());
    }

    /** In how many of the rows of the picture a longer piece is covered. */
    private static int greyIn(BufferedImage picture) {
        int rows = 0;
        for (int y = 0; y < picture.getHeight(); y++) {
            int run = 0, longest = 0;
            for (int x = 0; x < picture.getWidth(); x++) {
                run = (picture.getRGB(x, y) & 0xFFFFFF) == 0x808080 ? run + 1 : 0;
                longest = Math.max(longest, run);
            }
            if (longest > 20) rows++;
        }
        return rows;
    }

    private static String text(Map<String, byte[]> inside, String name) {
        return new String(inside.get(name), StandardCharsets.UTF_8);
    }

    private Map<String, byte[]> unpacked() throws IOException {
        Path file;
        try (Stream<Path> files = Files.list(user.resolve("Mustermann").resolve("Downloads"))) {
            file = files.findFirst().orElseThrow();
        }
        Map<String, byte[]> inside = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(file))) {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) inside.put(entry.getName(), zip.readAllBytes());
        }
        return inside;
    }

    @Test void anErrorNobodyExpectedLeadsToTheReport() throws Exception {
        Notifications notices = desk.services().find(Notifications.class).orElseThrow();
        onFx(() -> {
            Thread.getDefaultUncaughtExceptionHandler().uncaughtException(Thread.currentThread(), new IllegalStateException("Konto 7000123456"));
            return null;
        });
        await("it is told", () -> notices.recent().stream().anyMatch(notice -> notice.id().equals("unexpected-error")));
        Notice notice = notices.recent().stream().filter(told -> told.id().equals("unexpected-error")).findFirst().orElseThrow();
        assertFalse(notice.text().contains("7000123456"));
        desk.shot("unexpected-error.png");
        onFx(() -> {
            notice.actions().getFirst().run().run();
            return null;
        });
        await("the report is open", () -> onFx(() -> control("report-words", TextArea.class).isPresent()));
        assertTrue(onFx(() -> control("report-veiled", CheckBox.class).orElseThrow().isSelected()));
        // A second one does not open above the first.
        onFx(() -> {
            notice.actions().getFirst().run().run();
            return null;
        });
        assertEquals(1, onFx(() -> Window.getWindows().stream().filter(window -> window.isShowing() && window.getScene() != null
                && window.getScene().getRoot().lookup("#report-words") != null).count()));
        press("report-close");
        await("it is closed", () -> onFx(() -> control("report-words", TextArea.class).isEmpty()));
    }
}
