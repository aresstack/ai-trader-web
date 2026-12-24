package com.aresstack.aitrader.application.port;

import java.util.Optional;

/**
 * The one place access keys of outside services are kept (export tokens, API keys). Every key the
 * application needs is read from here by the title of its entry; no key is written to a settings
 * file. The broker login has its own port, {@link LoginCredentialSource}, on the same vault.
 * Calls may block and do not belong on the UI thread.
 */
public interface AccessKeyVault {
    /** The key of the entry with this title; empty when the vault is unavailable or has no such entry. */
    Optional<String> read(String entry);

    /**
     * Create or replace the entry.
     *
     * @param location address of the service the key belongs to, shown in the vault
     * @throws IllegalStateException with a message for the user when the vault cannot store the key
     */
    void store(String entry, String location, String key);

    /**
     * The titles of the entries the vault offers, in alphabetical order, for a list to choose from; empty when the
     * vault is unavailable or cannot tell.
     */
    default java.util.List<String> titles() {
        return java.util.List.of();
    }

    /** A vault that holds nothing, for previews and tests. */
    static AccessKeyVault unavailable() {
        return new AccessKeyVault() {
            @Override public Optional<String> read(String entry) {
                return Optional.empty();
            }

            @Override public void store(String entry, String location, String key) {
                throw new IllegalStateException("Kein Schlüsseltresor verfügbar.");
            }
        };
    }
}
