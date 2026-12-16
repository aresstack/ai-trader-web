package com.aresstack.aitrader.adapter.comdirect;

import java.util.prefs.Preferences;

public final class LoginLocatorSettings {
    private final Preferences preferences;

    public LoginLocatorSettings() {
        this(Preferences.userRoot().node("com/aresstack/aitrader/comdirect/locators"));
    }

    LoginLocatorSettings(Preferences preferences) {
        this.preferences = preferences;
    }

    public LoginLocators load() {
        LoginLocators defaults = LoginLocators.defaults();
        return new LoginLocators(read("form", defaults.form()), read("username", defaults.username()),
                read("pin", defaults.pin()), read("submit", defaults.submit()),
                read("cookieReject", defaults.cookieReject()));
    }

    public void save(LoginLocators values) {
        LoginLocators defaults = LoginLocators.defaults();
        saveOverride("form", values.form(), defaults.form());
        saveOverride("username", values.username(), defaults.username());
        saveOverride("pin", values.pin(), defaults.pin());
        saveOverride("submit", values.submit(), defaults.submit());
        saveOverride("cookieReject", values.cookieReject(), defaults.cookieReject());
    }

    private String read(String key, String defaultValue) {
        String value = preferences.get(key, defaultValue);
        return value.isBlank() ? defaultValue : value;
    }

    private void saveOverride(String key, String value, String defaultValue) {
        if (value.equals(defaultValue)) preferences.remove(key);
        else preferences.put(key, value);
    }
}
