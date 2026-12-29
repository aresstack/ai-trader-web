package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.port.AccessKeyVault;
import demo.ui.fx.ui.KeyPage;
import javafx.application.Platform;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.PasswordField;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** A provider without a key shows where to get one and takes a typed key into the vault, never into a file. */
class ContextSourcesPaneTest {
    @EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
    @Test void theSourcesShowTheLinkUntilTheKeyIsThereAndStoreATypedKeyInTheVault(@TempDir Path folder) throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test started the toolkit.
        }
        Map<String, String> kept = new ConcurrentHashMap<>(Map.of("Marketaux", "there"));
        AccessKeyVault vault = new AccessKeyVault() {
            @Override public Optional<String> read(String entry) { return Optional.ofNullable(kept.get(entry)); }
            @Override public void store(String entry, String location, String key) { kept.put(entry, key); }
        };
        List<String> opened = new ArrayList<>();
        KeyPage.openWith(opened::add);
        try {
            Path file = folder.resolve("context.json");
            ContextSourcesPane pane = onFx(() -> new ContextSourcesPane(new ContextSettings(file), vault));
            Hyperlink finnhub = (Hyperlink) pane.lookup("#context-key-page-finnhub");
            Hyperlink marketaux = (Hyperlink) pane.lookup("#context-key-page-marketaux");
            for (int tries = 0; tries < 100 && !onFx(finnhub::isVisible); tries++) Thread.sleep(50);

            assertTrue(onFx(finnhub::isVisible) && onFx(finnhub::isManaged));
            assertTrue(onFx(finnhub::getText).contains("https://finnhub.io/register"));
            assertFalse(onFx(marketaux::isVisible));
            PasswordField key = (PasswordField) pane.lookup("#context-key-finnhub");
            assertTrue(onFx(key::getPromptText).contains("KeePass"));
            onFx(() -> { finnhub.fire(); return null; });
            assertEquals(List.of("https://finnhub.io/register"), opened);

            CountDownLatch stored = new CountDownLatch(1);
            List<String> problems = new ArrayList<>();
            onFx(() -> {
                key.setText("  secret-1  ");
                pane.save(problem -> { problems.add(problem); stored.countDown(); });
                return null;
            });
            assertTrue(stored.await(5, TimeUnit.SECONDS));
            assertEquals(List.of(""), problems);
            assertEquals("secret-1", kept.get("Finnhub"));
            assertEquals("there", kept.get("Marketaux"));
            assertFalse(Files.readString(file).contains("secret-1"));
        } finally {
            KeyPage.openWith(null);
        }
    }

    private static <T> T onFx(java.util.concurrent.Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
