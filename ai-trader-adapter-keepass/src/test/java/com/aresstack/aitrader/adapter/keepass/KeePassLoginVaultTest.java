package com.aresstack.aitrader.adapter.keepass;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class KeePassLoginVaultTest {
    @TempDir Path temp;

    @Test void acceptsOnlyRecognizedHttpsBankLocations() {
        assertTrue(KeePassLoginVault.isComdirectLocation("https://kunde.comdirect.de/"));
        assertTrue(KeePassLoginVault.isComdirectLocation("https://www.comdirect.de"));
        assertFalse(KeePassLoginVault.isComdirectLocation("https://comdirect.de.example.org"));
        assertFalse(KeePassLoginVault.isComdirectLocation("http://comdirect.de"));
        assertFalse(KeePassLoginVault.isComdirectLocation(""));
    }

    @Test void storesPairingKeyWithoutBankCredentialsAndClearsIt() {
        var store = new OwnerOnlyPairingStore(temp.resolve("keepass"));
        assertFalse(store.paired());
        char[] synthetic = "test-pairing-key".toCharArray();
        store.save(synthetic);
        assertArrayEquals(synthetic, store.load());
        store.clear();
        assertFalse(store.paired());
    }
}
