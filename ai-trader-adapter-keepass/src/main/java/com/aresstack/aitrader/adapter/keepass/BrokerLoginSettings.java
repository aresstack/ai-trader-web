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
    public boolean headless() { return automatic() && preferences.getBoolean("headless", false); }
    public String entryTitle() { return preferences.get("entryTitle", ""); }

    /** Keep the comdirect web session alive while the application runs; on by default. */
    public boolean keepAlive() { return preferences.getBoolean("keepAlive", true); }

    /** Minutes between keep-alive requests; the server idles sessions out after about ten. */
    public int keepAliveMinutes() { return Math.max(1, Math.min(9, preferences.getInt("keepAliveMinutes", 4))); }

    /** Days after which stored Informer snapshots are refreshed automatically when shown; 0 = manual only. */
    public int informerRefreshDays() { return Math.max(0, Math.min(365, preferences.getInt("informerRefreshDays", 7))); }

    public void saveInformerRefreshDays(int days) {
        preferences.putInt("informerRefreshDays", Math.max(0, Math.min(365, days)));
    }

    public void saveKeepAlive(boolean enabled, int minutes) {
        preferences.putBoolean("keepAlive", enabled);
        preferences.putInt("keepAliveMinutes", Math.max(1, Math.min(9, minutes)));
    }

    public void save(boolean automatic, String title) {
        save(automatic, title, headless());
    }

    public void save(boolean automatic, String title, boolean headless) {
        String entry = title == null ? "" : title.strip();
        if (automatic && entry.isBlank()) throw new IllegalArgumentException("KeePass-Eintrag angeben.");
        preferences.put("entryTitle", entry);
        preferences.putBoolean("automatic", automatic);
        preferences.putBoolean("headless", automatic && headless);
    }
}
