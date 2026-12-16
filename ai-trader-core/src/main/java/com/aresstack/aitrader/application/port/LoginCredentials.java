package com.aresstack.aitrader.application.port;

import java.util.Arrays;
import java.util.Objects;

public final class LoginCredentials implements AutoCloseable {
    private final String username;
    private final char[] password;

    public LoginCredentials(String username, char[] password) {
        this.username = Objects.requireNonNull(username);
        this.password = Objects.requireNonNull(password).clone();
    }

    public String username() { return username; }
    public char[] copyPassword() { return password.clone(); }

    @Override public void close() {
        Arrays.fill(password, '\0');
    }

    @Override public String toString() { return "LoginCredentials[redacted]"; }
}
