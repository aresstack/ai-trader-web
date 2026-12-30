package com.aresstack.aitrader.adapter.browser;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import static org.junit.jupiter.api.Assertions.*;

class BrowserChoiceTest {
    private final Some first = new Some("first", true);
    private final Some second = new Some("second", true);
    private Preferences store;

    @BeforeEach void emptyStore() {
        store = Preferences.userRoot().node("aitrader-test-browser-" + System.nanoTime());
    }

    @AfterEach void dropStore() throws BackingStoreException {
        store.removeNode();
    }

    @Test void startsWithEdgeAndOffersChrome() {
        assertEquals(List.of("Microsoft Edge", "Google Chrome"),
                BrowserChoice.get().offered().stream().map(WebBrowser::label).toList());
        BrowserChoice fresh = new BrowserChoice(store, BrowserChoice.get().offered());
        assertEquals("msedge", fresh.chosen().id());
    }

    @Test void remembersTheChoice() {
        new BrowserChoice(store, List.of(first, second)).choose(second);
        BrowserChoice later = new BrowserChoice(store, List.of(first, second));
        assertSame(second, later.chosen());
        assertSame(second, later.current());
    }

    @Test void ignoresABrowserThatIsNotOffered() {
        BrowserChoice choice = new BrowserChoice(store, List.of(first, second));
        choice.choose(new Some("stranger", true));
        choice.choose(null);
        assertSame(first, choice.chosen());
    }

    @Test void startsWithTheDefaultWhenTheStoredBrowserIsNoLongerOffered() {
        new BrowserChoice(store, List.of(first, second)).choose(second);
        assertSame(first, new BrowserChoice(store, List.of(first)).chosen());
    }

    @Test void takesOneThatIsThereWhenTheChosenOneIsGone() {
        BrowserChoice choice = new BrowserChoice(store, List.of(first, second));
        choice.choose(second);
        second.installed = false;
        assertSame(first, choice.current());
        assertSame(second, choice.chosen(), "the wish itself stays, the browser may come back");
        second.installed = true;
        assertSame(second, choice.current());
    }

    @Test void namesTheChosenOneWhenNoneIsInstalled() {
        first.installed = false;
        second.installed = false;
        assertSame(first, new BrowserChoice(store, List.of(first, second)).current());
    }

    @Test void looksWherePlaywrightLooks() {
        Map<String, String> windows = Map.of("LOCALAPPDATA", "C:\\Users\\x\\AppData\\Local", "ProgramFiles", "C:\\Program Files",
                "ProgramFiles(x86)", "C:\\Program Files (x86)", "HOMEDRIVE", "C:");
        assertEquals(List.of("C:\\Users\\x\\AppData\\Local/Microsoft/Edge/Application/msedge.exe",
                "C:\\Program Files/Microsoft/Edge/Application/msedge.exe",
                "C:\\Program Files (x86)/Microsoft/Edge/Application/msedge.exe",
                "C:/Program Files/Microsoft/Edge/Application/msedge.exe",
                "C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe"),
                ChannelBrowser.EDGE.places("Windows 11", windows));
        assertEquals(List.of("/opt/google/chrome/chrome"), ChannelBrowser.CHROME.places("Linux", Map.of()));
        assertTrue(ChannelBrowser.EDGE.places("Mac OS X", Map.of()).get(0).startsWith("/Applications/"));
    }

    private static final class Some implements WebBrowser {
        private final String id;
        private boolean installed;

        private Some(String id, boolean installed) {
            this.id = id;
            this.installed = installed;
        }

        @Override public String id() {
            return id;
        }

        @Override public String label() {
            return id;
        }

        @Override public boolean installed() {
            return installed;
        }

        @Override public Browser start(Playwright playwright, BrowserType.LaunchOptions options) {
            throw new UnsupportedOperationException();
        }
    }
}
