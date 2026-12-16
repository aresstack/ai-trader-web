package com.aresstack.aitrader.application.port;

import java.util.Optional;

@FunctionalInterface
public interface LoginCredentialSource {
    Optional<LoginCredentials> load();

    static LoginCredentialSource manual() {
        return Optional::empty;
    }
}
