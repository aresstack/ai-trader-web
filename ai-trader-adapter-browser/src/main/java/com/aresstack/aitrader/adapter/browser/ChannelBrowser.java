package com.aresstack.aitrader.adapter.browser;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A browser of the Chromium family, installed by the user or with Windows, which Playwright starts by the name of
 * its channel. Playwright looks for it at fixed places; {@link #installed} looks at the same ones.
 */
enum ChannelBrowser implements WebBrowser {
    EDGE("msedge", "Microsoft Edge", "Microsoft/Edge/Application/msedge.exe", "/opt/microsoft/msedge/msedge",
            "/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge"),
    CHROME("chrome", "Google Chrome", "Google/Chrome/Application/chrome.exe", "/opt/google/chrome/chrome",
            "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome");

    private final String channel;
    private final String label;
    private final String windows;
    private final String linux;
    private final String mac;

    ChannelBrowser(String channel, String label, String windows, String linux, String mac) {
        this.channel = channel;
        this.label = label;
        this.windows = windows;
        this.linux = linux;
        this.mac = mac;
    }

    @Override public String id() {
        return channel;
    }

    @Override public String label() {
        return label;
    }

    @Override public boolean installed() {
        return places(System.getProperty("os.name", ""), System.getenv()).stream().anyMatch(ChannelBrowser::present);
    }

    @Override public Browser start(Playwright playwright, BrowserType.LaunchOptions options) {
        return playwright.chromium().launch(options.setChannel(channel));
    }

    /** Where Playwright looks for this browser, in its order. */
    List<String> places(String system, Map<String, String> environment) {
        String name = system.toLowerCase(Locale.ROOT);
        if (name.startsWith("mac")) return List.of(mac);
        if (!name.startsWith("windows")) return List.of(linux);
        List<String> roots = new ArrayList<>();
        for (String variable : List.of("LOCALAPPDATA", "PROGRAMFILES", "PROGRAMFILES(X86)")) {
            String root = value(environment, variable);
            if (root != null) roots.add(root);
        }
        String drive = value(environment, "HOMEDRIVE");
        if (drive != null) {
            roots.add(drive + "/Program Files");
            roots.add(drive + "/Program Files (x86)");
        }
        return roots.stream().map(root -> root + "/" + windows).toList();
    }

    /** Windows does not care how the name of a variable is written ("ProgramFiles"), a Java map does. */
    private static String value(Map<String, String> environment, String variable) {
        return environment.entrySet().stream().filter(entry -> entry.getKey().equalsIgnoreCase(variable))
                .map(Map.Entry::getValue).filter(text -> text != null && !text.isBlank()).findFirst().orElse(null);
    }

    private static boolean present(String place) {
        try {
            return Files.isRegularFile(Path.of(place));
        } catch (InvalidPathException | SecurityException unreadable) {
            return false;
        }
    }
}
