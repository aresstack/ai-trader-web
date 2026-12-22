package com.aresstack.aitrader.domain.trading.marketdata;

import java.time.LocalDate;
import java.util.Objects;

/**
 * Whether a provider may be read by a program, as far as its published terms say, and what the
 * application does about it. Shown to the user so a missing source is explained, not silent.
 *
 * @param basis     what the verdict rests on, in a sentence
 * @param checkedOn day the terms were read
 */
public record ProviderAccess(String id, String label, Verdict verdict, String basis, String termsUrl, LocalDate checkedOn,
                             String handling) {
    public enum Verdict {
        /** Read through the user's own broker session. */
        IN_USE("genutzt"),
        /** Read with the provider's consent, which the user obtained. */
        CONSENTED("mit Zustimmung des Anbieters genutzt"),
        /** The terms forbid automated access; nothing is fetched. */
        FORBIDDEN("automatisierter Abruf untersagt"),
        /** The terms do not allow it expressly or restrict reuse; nothing is fetched without consent. */
        NOT_CLEARED("nicht freigegeben"),
        /** Belongs to another part of the application. */
        ELSEWHERE("anderes Modul");

        private final String label;

        Verdict(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public ProviderAccess {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(verdict, "verdict");
        basis = basis == null ? "" : basis;
        termsUrl = termsUrl == null ? "" : termsUrl;
        handling = handling == null ? "" : handling;
    }
}
