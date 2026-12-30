package com.aresstack.aitrader.adapter.browser;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;

/**
 * A browser the program can work with. The broker login, the Informer pages and the research advisor's Python ask
 * for one and never say which: a further browser is one more implementation of this interface.
 */
public interface WebBrowser {
    /** Stable name under which the user's choice is remembered. */
    String id();

    /** The name the user knows it by. */
    String label();

    /** Whether it is installed on this computer. */
    boolean installed();

    /**
     * Starts it. The options say how it shall run (hidden, arguments, sandbox); which program that is belongs to
     * this class alone, so the caller leaves channel and path untouched.
     */
    Browser start(Playwright playwright, BrowserType.LaunchOptions options);
}
