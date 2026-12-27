package com.aresstack.aitrader.adapter.keepass;

import com.aresstack.aitrader.application.port.AccessKeyVault;
import com.aresstack.enterpriseai.adyton.SecretVault;
import com.aresstack.enterpriseai.adyton.VaultEntryDraft;
import com.aresstack.enterpriseai.proasteion.platform.security.keepassrpc.KeePassPairingCallback;
import com.aresstack.enterpriseai.proasteion.platform.security.keepassrpc.KeePassRpcConfig;
import com.aresstack.enterpriseai.proasteion.platform.security.keepassrpc.KeePassRpcSecretProvider;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;

/**
 * Access keys of other services (not the broker login) as KeePass entries, found by their title:
 * the application's central key store. Uses the pairing the login settings established and never opens a pairing dialog itself; the
 * secret is kept nowhere else on disk.
 */
public final class KeePassSecrets implements AccessKeyVault {
    private final OwnerOnlyPairingStore keys;
    private final SecretVault vault;

    /** @param directory the directory of the pairing key, the same the login vault uses */
    public KeePassSecrets(Path directory) {
        keys = new OwnerOnlyPairingStore(directory);
        var config = KeePassRpcConfig.builder().origin("chrome-extension://aitrader")
                .clientId("AiTrader").clientDisplayName("AiTrader").build();
        vault = new KeePassRpcSecretProvider(config, keys, KeePassPairingCallback.unavailable());
    }

    public boolean paired() {
        return keys.paired();
    }

    /** The password of the entry with this title; empty when KeePass is not paired, not open or has no such entry. */
    @Override public Optional<String> read(String title) {
        if (title == null || title.isBlank() || !paired()) return Optional.empty();
        try (VaultEntryDraft entry = vault.read(title.strip())) {
            if (!entry.title().equals(title.strip())) return Optional.empty();
            char[] secret = entry.copyPassword();
            try {
                return secret.length == 0 ? Optional.empty() : Optional.of(new String(secret));
            } finally {
                Arrays.fill(secret, '\0');
            }
        } catch (Exception unavailable) {
            return Optional.empty();
        }
    }

    /** The titles of the entries of the open database; empty when KeePass is not paired or not open. */
    @Override public java.util.List<String> titles() {
        if (!paired()) return java.util.List.of();
        try {
            return vault.list().stream().map(com.aresstack.enterpriseai.adyton.VaultEntry::title)
                    .filter(title -> !title.isBlank()).distinct().sorted(String.CASE_INSENSITIVE_ORDER).toList();
        } catch (Exception unavailable) {
            return java.util.List.of();
        }
    }

    /**
     * Create or replace the entry with this title; the key is its password.
     *
     * @throws IllegalStateException with a message for the user when KeePass is not paired or does not answer
     */
    @Override public void store(String title, String location, String secret) {
        if (!paired()) {
            throw new IllegalStateException("KeePass ist nicht gekoppelt. Bitte zuerst in den Einstellungen unter „Anmeldung / KeePass“ koppeln.");
        }
        char[] characters = secret.toCharArray();
        try (VaultEntryDraft entry = new VaultEntryDraft(title, "", characters, location, Map.of())) {
            vault.save(entry);
        } catch (Exception failure) {
            throw new IllegalStateException("Der Eintrag konnte nicht in KeePass gespeichert werden. Prüfe KeePassRPC und die geöffnete Datenbank.");
        } finally {
            Arrays.fill(characters, '\0');
        }
    }
}
