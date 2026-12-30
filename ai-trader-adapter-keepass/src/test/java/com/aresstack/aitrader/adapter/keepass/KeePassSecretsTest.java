package com.aresstack.aitrader.adapter.keepass;

import com.aresstack.aitrader.application.port.AccessKeyVault.Finding;
import com.aresstack.aitrader.application.port.AccessKeyVault.Missing;
import com.aresstack.enterpriseai.adyton.SecretUnavailableException.Reason;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Without a key the user has to learn which of three things is missing; each asks for another step. */
class KeePassSecretsTest {
    @Test void aProgramThatWasNeverPairedSaysSoWithoutAskingKeePass(@TempDir Path directory) {
        KeePassSecrets secrets = new KeePassSecrets(directory);
        assertEquals(Missing.NOT_PAIRED, secrets.find("Finnhub").missing());
        assertTrue(secrets.read("Finnhub").isEmpty());
        assertEquals(Missing.NO_ENTRY, secrets.find(" ").missing());
    }

    @Test void theReasonsOfTheVaultBecomeTheStepOfTheUser() {
        assertEquals(Missing.NO_ENTRY, KeePassSecrets.reason(Reason.NOT_FOUND));
        assertEquals(Missing.NOT_PAIRED, KeePassSecrets.reason(Reason.ACCESS_DENIED));
        assertEquals(Missing.CLOSED, KeePassSecrets.reason(Reason.NOT_AVAILABLE));
        assertEquals(Missing.CLOSED, KeePassSecrets.reason(Reason.CANCELLED));
    }

    @Test void aFoundKeyNeverShowsInAText() {
        assertFalse(Finding.of("geheim").toString().contains("geheim"));
    }
}
