package com.aresstack.aitrader.adapter.python;

import com.aresstack.aitrader.adapter.browser.WebBrowser;
import com.aresstack.aitrader.application.python.PythonData;
import com.aresstack.aitrader.application.python.PythonReport;
import com.aresstack.aitrader.application.python.PythonRoom;
import com.aresstack.aitrader.application.python.PythonScript;
import com.microsoft.playwright.PlaywrightException;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Python in an invisible browser: {@link Interpreter} holds the browser, this class decides when there is one. All of
 * it happens on one thread of its own, because Playwright's objects belong to the thread that made them. The browser
 * starts with the first use, or a little earlier with {@link #warmUp}, and goes when nobody calculated for a while.
 */
public final class BrowserPythonRoom implements PythonRoom {
    private static final System.Logger LOG = System.getLogger(BrowserPythonRoom.class.getName());

    private final Supplier<WebBrowser> browser;
    private final PythonData data;
    private final PythonLimits limits;
    private final BlockingQueue<Consumer<Interpreter>> jobs = new LinkedBlockingQueue<>();
    private Thread thread;
    private boolean closed;
    /** Rises with every script and every wish to stop, so that a late wish never hits the next script. */
    private volatile StopWish wish = new StopWish();

    /** The user's wish to end one certain script. */
    static final class StopWish {
        private volatile boolean stop;

        boolean stop() {
            return stop;
        }
    }

    /**
     * @param browser the browser to use, asked anew for every start
     * @param data    what the scripts may ask for
     */
    public BrowserPythonRoom(Supplier<WebBrowser> browser, PythonData data) {
        this(browser, data, PythonLimits.STANDARD);
    }

    BrowserPythonRoom(Supplier<WebBrowser> browser, PythonData data, PythonLimits limits) {
        this.browser = browser;
        this.data = data;
        this.limits = limits;
    }

    @Override public Optional<String> obstacle() {
        return browser.get().installed() ? Optional.empty()
                : Optional.of("Für Python braucht das Programm Microsoft Edge oder Google Chrome. Keiner von beiden ist installiert.");
    }

    @Override public void warmUp() {
        if (obstacle().isPresent()) return;
        submit(interpreter -> {
            try {
                interpreter.begin();
            } catch (RuntimeException failure) {
                LOG.log(System.Logger.Level.WARNING, "Python: Start im Voraus fehlgeschlagen.", failure);
                interpreter.close();
            }
        });
    }

    @Override public PythonReport run(PythonScript script) {
        Optional<String> obstacle = obstacle();
        if (obstacle.isPresent()) return PythonReport.broken(obstacle.get());
        StopWish mine = new StopWish();
        wish = mine;
        CompletableFuture<PythonReport> answer = new CompletableFuture<>();
        boolean taken = submit(interpreter -> {
            try {
                answer.complete(run(interpreter, script, mine));
            } catch (Throwable failure) {
                // Whoever waits for the answer must get one, also when the computer has no memory left.
                answer.completeExceptionally(failure);
                throw failure;
            }
        });
        if (!taken) return PythonReport.broken("Das Programm wird gerade beendet.");
        try {
            return answer.get();
        } catch (InterruptedException interrupted) {
            mine.stop = true;
            Thread.currentThread().interrupt();
            return stopped();
        } catch (ExecutionException failure) {
            return PythonReport.broken(String.valueOf(failure.getCause()));
        }
    }

    /** A browser that has died since the last script, e.g. in the computer's sleep, is replaced without a word. */
    private static PythonReport run(Interpreter interpreter, PythonScript script, StopWish wish) {
        for (int attempt = 1; ; attempt++) {
            try {
                interpreter.begin();
            } catch (RuntimeException failure) {
                interpreter.close();
                if (attempt < 2) continue;
                LOG.log(System.Logger.Level.WARNING, "Python startet nicht.", failure);
                return PythonReport.broken("Python konnte nicht starten. " + reason(failure));
            }
            if (wish.stop()) return stopped();
            try {
                return interpreter.run(script, wish);
            } catch (RuntimeException failure) {
                interpreter.close();
                LOG.log(System.Logger.Level.WARNING, "Python ist während einer Auswertung ausgefallen.", failure);
                return PythonReport.broken("Python ist während der Auswertung ausgefallen. " + reason(failure));
            }
        }
    }

    private static PythonReport stopped() {
        return new PythonReport(PythonReport.End.STOPPED, "", List.of(), List.of(), List.of(), List.of(), 0, false);
    }

    private static String reason(RuntimeException failure) {
        String text = failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
        if (failure instanceof PlaywrightException) text = text.lines().map(String::strip).filter(line -> line.length() > 2).findFirst().orElse(text);
        return text.length() > 300 ? text.substring(0, 300) + "…" : text;
    }

    @Override public void stop() {
        wish.stop = true;
    }

    private synchronized boolean submit(Consumer<Interpreter> job) {
        if (closed) return false;
        jobs.add(job);
        if (thread == null) {
            thread = new Thread(this::work, "python-room");
            thread.setDaemon(true);
            thread.start();
        }
        return true;
    }

    private void work() {
        try (Interpreter interpreter = new Interpreter(browser, data, limits)) {
            while (true) {
                Consumer<Interpreter> job = jobs.poll(limits.idle().toMillis(), TimeUnit.MILLISECONDS);
                if (job != null) {
                    try {
                        job.accept(interpreter);
                    } catch (RuntimeException | Error failure) {
                        LOG.log(System.Logger.Level.WARNING, "Python: unerwarteter Fehler.", failure);
                        interpreter.close();
                    }
                    continue;
                }
                synchronized (this) {
                    if (!jobs.isEmpty()) continue;
                    thread = null;
                    return;
                }
            }
        } catch (InterruptedException end) {
            // Closed with the program.
        } catch (RuntimeException failure) {
            LOG.log(System.Logger.Level.WARNING, "Python: der Browser ließ sich nicht sauber beenden.", failure);
        }
    }

    @Override public void close() {
        Thread working;
        synchronized (this) {
            closed = true;
            working = thread;
            thread = null;
        }
        stop();
        if (working == null) return;
        working.interrupt();
        try {
            working.join(Duration.ofSeconds(5));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
