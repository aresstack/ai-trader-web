package demo.ui.fx.research.screener;

import com.aresstack.aitrader.adapter.finviz.shared.FinvizAccess;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** The token is synthetic. */
class FinvizAccessSettingsTest {
    @TempDir Path directory;

    private static final class Vault implements com.aresstack.aitrader.application.port.AccessKeyVault {
        final Map<String, String> entries = new HashMap<>();
        boolean available = true;

        @Override public Optional<String> read(String entry) {
            return available ? Optional.ofNullable(entries.get(entry)) : Optional.empty();
        }

        @Override public void store(String entry, String location, String token) {
            if (!available) throw new IllegalStateException("KeePass ist nicht gekoppelt.");
            entries.put(entry, token);
        }
    }

    @Test void tokenGoesToTheVaultAndNeverIntoTheFile() throws Exception {
        Path file = directory.resolve("a/finviz-access.json");
        Vault vault = new Vault();
        FinvizAccessSettings settings = new FinvizAccessSettings(file, vault);
        assertFalse(settings.refresh().available());
        settings.save("", "", "synthetic-token");
        assertEquals("synthetic-token", vault.entries.get(FinvizAccessSettings.DEFAULT_ENTRY));
        assertFalse(Files.readString(file).contains("synthetic-token"));
        assertTrue(settings.refresh().available());
        assertEquals("synthetic-token", new FinvizAccessSettings(file, vault).get().token(), "another reader of the same file sees it");
        assertEquals(FinvizAccess.DEFAULT_EXPORT, settings.refresh().exportAddress());
    }

    @Test void entryCreatedByHandInTheVaultIsReadByItsTitle() {
        Path file = directory.resolve("b/finviz-access.json");
        Vault vault = new Vault();
        vault.entries.put("Mein Finviz", "synthetic-other");
        FinvizAccessSettings settings = new FinvizAccessSettings(file, vault);
        settings.save("https://elite.finviz.com/export.ashx", "Mein Finviz", "");
        assertEquals("synthetic-other", settings.refresh().token());
        assertEquals("Mein Finviz", settings.entry());
    }

    @Test void withoutTheVaultNothingIsSavedAndTheUserIsTold() {
        Path file = directory.resolve("c/finviz-access.json");
        Vault vault = new Vault();
        vault.available = false;
        FinvizAccessSettings settings = new FinvizAccessSettings(file, vault);
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> settings.save("", "", "synthetic-token"));
        assertTrue(failure.getMessage().contains("KeePass"));
        assertFalse(Files.exists(file));
        assertFalse(settings.refresh().available());
    }

    @Test void tokenOfAnEarlierVersionMovesToTheVaultAndLeavesTheFile() throws Exception {
        Path file = directory.resolve("d/finviz-access.json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "{\"exportAddress\":\"https://elite.finviz.com/export.ashx\",\"token\":\"synthetic-old\"}");
        Vault vault = new Vault();
        FinvizAccessSettings settings = new FinvizAccessSettings(file, vault);
        assertEquals("synthetic-old", settings.refresh().token());
        assertEquals("synthetic-old", vault.entries.get(FinvizAccessSettings.DEFAULT_ENTRY));
        assertFalse(Files.readString(file).contains("synthetic-old"));
    }

    @Test void tokenOfAnEarlierVersionIsRemovedFromTheFileEvenWithoutTheVault() throws Exception {
        Path file = directory.resolve("e/finviz-access.json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "{\"exportAddress\":\"\",\"token\":\"synthetic-old\"}");
        Vault vault = new Vault();
        vault.available = false;
        assertFalse(new FinvizAccessSettings(file, vault).refresh().available());
        assertFalse(Files.readString(file).contains("synthetic-old"));
    }

    @Test void vaultUnlockedLaterIsPickedUpWithoutWaitingOnTheCaller() throws Exception {
        Path file = directory.resolve("f/finviz-access.json");
        Vault vault = new Vault();
        vault.available = false;
        vault.entries.put(FinvizAccessSettings.DEFAULT_ENTRY, "synthetic-token");
        FinvizAccessSettings settings = new FinvizAccessSettings(file, vault);
        java.util.concurrent.CountDownLatch changed = new java.util.concurrent.CountDownLatch(1);
        assertFalse(settings.refresh().available());
        settings.onChange(changed::countDown);
        vault.available = true;
        assertFalse(settings.get().available(), "the caller gets the last known state at once");
        settings.refresh();
        assertTrue(changed.await(60, java.util.concurrent.TimeUnit.SECONDS));
        assertTrue(settings.get().available());
    }
}
