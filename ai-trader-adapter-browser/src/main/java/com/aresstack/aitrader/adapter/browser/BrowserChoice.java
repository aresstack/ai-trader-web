package com.aresstack.aitrader.adapter.browser;

import java.util.List;
import java.util.prefs.Preferences;

/**
 * The browser the user wants the program to use, for everything that needs one: the broker login, the Informer
 * pages and the research advisor's Python. A change holds from the next start of a browser on; what is running
 * keeps the one it has.
 */
public final class BrowserChoice {
    private static final String KEY = "browser";
    private static final BrowserChoice INSTANCE = new BrowserChoice(
            Preferences.userNodeForPackage(BrowserChoice.class), List.of(ChannelBrowser.values()));

    private final Preferences store;
    private final List<WebBrowser> offered;
    private volatile WebBrowser chosen;

    /**
     * @param store   where the choice is remembered
     * @param offered the browsers to choose from; the first one is the default
     */
    public BrowserChoice(Preferences store, List<? extends WebBrowser> offered) {
        this.store = store;
        this.offered = List.copyOf(offered);
        String stored = "";
        try {
            stored = store.get(KEY, "");
        } catch (RuntimeException unreadable) {
            // Without a preferences store the program starts with the default.
        }
        String id = stored;
        chosen = this.offered.stream().filter(browser -> browser.id().equals(id)).findFirst().orElse(this.offered.get(0));
    }

    /** The program's setting. */
    public static BrowserChoice get() {
        return INSTANCE;
    }

    /** Everything there is to choose from, installed or not. */
    public List<WebBrowser> offered() {
        return offered;
    }

    /** What the user picked; Edge until then. */
    public WebBrowser chosen() {
        return chosen;
    }

    /** Takes another browser and remembers it. */
    public void choose(WebBrowser browser) {
        if (browser == null || !offered.contains(browser)) return;
        chosen = browser;
        try {
            store.put(KEY, browser.id());
        } catch (RuntimeException unwritable) {
            // The choice then holds until the program closes.
        }
    }

    /**
     * The browser to start now: the chosen one, or one that is there when the chosen one has been removed since.
     * With none of them installed it is still the chosen one, so that the failure names the browser the user knows.
     */
    public WebBrowser current() {
        WebBrowser wanted = GivenBrowser.fromProperty().orElse(chosen);
        if (wanted.installed()) return wanted;
        return offered.stream().filter(WebBrowser::installed).findFirst().orElse(wanted);
    }
}
