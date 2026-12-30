package com.aresstack.aitrader.adapter.comdirect.informer;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Questions in a row share one browser; it ends by itself, with the program, or when it stopped working. */
class KeptBrowserTest {
    private final List<Browser> started = new ArrayList<>();

    private static final class Browser implements BrowserBridge {
        boolean gone;
        volatile boolean closed;

        @Override public void navigate(String url) {
            if (gone || closed) throw new IllegalStateException("Browser beendet");
        }

        @Override public String evaluate(String expression) {
            return "";
        }

        @Override public void close() {
            closed = true;
        }
    }

    private KeptBrowser browser(Duration idle) {
        return new KeptBrowser(() -> {
            Browser browser = new Browser();
            started.add(browser);
            return browser;
        }, idle);
    }

    private static BrowserBridge visit(BrowserBridge browser) {
        browser.navigate("https://example.com");
        return browser;
    }

    @Test void questionsInARowShareOneBrowserAndItEndsWithTheProgram() {
        KeptBrowser kept = browser(Duration.ofMinutes(1));
        assertSame(kept.ask(KeptBrowserTest::visit), kept.ask(KeptBrowserTest::visit));
        assertEquals(1, started.size());
        assertFalse(started.getFirst().closed);
        kept.close();
        assertTrue(started.getFirst().closed);
        // A late question is still answered, but nothing stays open behind it.
        kept.ask(KeptBrowserTest::visit);
        assertEquals(2, started.size());
        assertTrue(started.getLast().closed);
    }

    @Test void nobodyAskedForAWhile() throws InterruptedException {
        KeptBrowser kept = browser(Duration.ofMillis(60));
        kept.ask(KeptBrowserTest::visit);
        for (int i = 0; i < 200 && !started.getFirst().closed; i++) Thread.sleep(10);
        assertTrue(started.getFirst().closed);
        kept.ask(KeptBrowserTest::visit);
        assertEquals(2, started.size());
        kept.close();
    }

    @Test void aBrowserThatIsGoneIsReplacedOnce() {
        KeptBrowser kept = browser(Duration.ofMinutes(1));
        kept.ask(KeptBrowserTest::visit);
        started.getFirst().gone = true;
        BrowserBridge second = kept.ask(KeptBrowserTest::visit);
        assertEquals(2, started.size());
        assertSame(started.getLast(), second);
        assertTrue(started.getFirst().closed);
        // A failure in a new browser is a failure.
        KeptBrowser broken = new KeptBrowser(() -> {
            Browser browser = new Browser();
            browser.gone = true;
            started.add(browser);
            return browser;
        }, Duration.ofMinutes(1));
        assertThrows(IllegalStateException.class, () -> broken.ask(KeptBrowserTest::visit));
        assertEquals(3, started.size());
        assertTrue(started.getLast().closed);
        kept.close();
    }

    @Test void whoComesMeanwhileDoesNotWait() {
        KeptBrowser kept = browser(Duration.ofMinutes(1));
        BrowserBridge first = kept.ask(browser -> {
            List<BrowserBridge> other = new ArrayList<>();
            Thread meanwhile = new Thread(() -> other.add(kept.ask(KeptBrowserTest::visit)));
            meanwhile.start();
            try {
                meanwhile.join(5000);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            assertNotSame(browser, other.getFirst());
            return browser;
        });
        assertFalse(((Browser) first).closed);
        assertTrue(started.getLast().closed, "the extra one was only for that question");
        kept.close();
    }
}
