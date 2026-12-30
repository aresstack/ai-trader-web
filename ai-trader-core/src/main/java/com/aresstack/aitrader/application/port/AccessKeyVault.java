package com.aresstack.aitrader.application.port;

import java.util.Optional;

/**
 * The one place access keys of outside services are kept (export tokens, API keys). Every key the
 * application needs is read from here by the title of its entry; no key is written to a settings
 * file. The broker login has its own port, {@link LoginCredentialSource}, on the same vault.
 * Calls may block and do not belong on the UI thread.
 */
public interface AccessKeyVault {
    /** Why there is no key; each asks for another step of the user. */
    enum Missing {
        /** The program was never paired with the vault, or the pairing is no longer valid. */
        NOT_PAIRED,
        /** The vault does not answer: not running, or its database is locked. */
        CLOSED,
        /** The vault answers and has no key under this title. */
        NO_ENTRY
    }

    /** @param missing why there is no key; null when there is one */
    record Finding(Optional<String> key, Missing missing) {
        public static Finding of(String key) {
            return new Finding(Optional.of(key), null);
        }

        public static Finding none(Missing reason) {
            return new Finding(Optional.empty(), reason);
        }

        @Override public String toString() {
            return key.isPresent() ? "Finding[key present]" : "Finding[" + missing + "]";
        }
    }

    /** The key of the entry with this title; empty when the vault is unavailable or has no such entry. */
    Optional<String> read(String entry);

    /** The same with the reason when there is no key. A vault that cannot tell reports a missing entry. */
    default Finding find(String entry) {
        return read(entry).filter(key -> !key.isBlank()).map(Finding::of).orElseGet(() -> Finding.none(Missing.NO_ENTRY));
    }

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
