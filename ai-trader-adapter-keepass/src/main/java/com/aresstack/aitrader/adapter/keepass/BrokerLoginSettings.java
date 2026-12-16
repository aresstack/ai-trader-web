package com.aresstack.aitrader.adapter.keepass;

import java.util.prefs.Preferences;

public final class BrokerLoginSettings {
    private final Preferences preferences;

    public BrokerLoginSettings() {
        this(Preferences.userRoot().node("com/aresstack/aitrader/login"));
    }

    BrokerLoginSettings(Preferences preferences) {
        this.preferences = preferences;
    }

    public boolean automatic() { return preferences.getBoolean("automatic", false); }
    public String entryTitle() { return preferences.get("entryTitle", ""); }

    public void save(boolean automatic, String title) {
        String entry = title == null ? "" : title.strip();
        if (automatic && entry.isBlank()) throw new IllegalArgumentException("KeePass-Eintrag angeben.");
        preferences.put("entryTitle", entry);
        preferences.putBoolean("automatic", automatic);
    }
}
