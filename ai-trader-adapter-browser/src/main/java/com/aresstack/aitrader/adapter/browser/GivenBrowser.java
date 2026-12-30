package com.aresstack.aitrader.adapter.browser;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * A Chromium at a given place, for development on a machine that has neither Edge nor Chrome: start with
 * {@code -Daitrader.browser.path=/path/to/chromium}. The program itself never sets this.
 */
public record GivenBrowser(Path program) implements WebBrowser {
    static final String PROPERTY = "aitrader.browser.path";

    static Optional<WebBrowser> fromProperty() {
        String path = System.getProperty(PROPERTY, "");
        return path.isBlank() ? Optional.empty() : Optional.of(new GivenBrowser(Path.of(path)));
    }

    @Override public String id() {
        return "given";
    }

    @Override public String label() {
        return "Chromium";
    }

    @Override public boolean installed() {
        return Files.isExecutable(program);
    }

    @Override public Browser start(Playwright playwright, BrowserType.LaunchOptions options) {
        return playwright.chromium().launch(options.setExecutablePath(program));
    }
}
