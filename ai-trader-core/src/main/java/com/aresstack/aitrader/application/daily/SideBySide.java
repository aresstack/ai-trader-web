package com.aresstack.aitrader.application.daily;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * Asks many sources at the same time and has one patience for all of them. A source that fails or takes too long costs the
 * report its own part and nothing else; {@link #gaps} says in a sentence what is missing.
 *
 * <p>A question must not wait for another one asked here: the readers are few.
 */
final class SideBySide implements AutoCloseable {
    private static final System.Logger LOG = System.getLogger(SideBySide.class.getName());
    private static final int READERS = 8;

    private final ExecutorService readers = Executors.newFixedThreadPool(READERS, run -> {
        Thread thread = new Thread(run, "daily-report-reader");
        thread.setDaemon(true);
        return thread;
    });
    private final long end;
    private final List<String> gaps = Collections.synchronizedList(new ArrayList<>());

    SideBySide(Duration patience) {
        end = System.nanoTime() + patience.toNanos();
    }

    /**
     * Starts reading at once.
     *
     * @param gap     what the report lacks when nothing comes of it, as a sentence; empty when nobody has to know
     * @param instead the answer in that case
     * @return waits for the answer; ask from the thread that started the reading
     */
    <T> Supplier<T> ask(String gap, T instead, Callable<T> question) {
        Future<T> answer = readers.submit(question);
        return () -> {
            try {
                return answer.get(Math.max(1, end - System.nanoTime()), TimeUnit.NANOSECONDS);
            } catch (ExecutionException failed) {
                LOG.log(System.Logger.Level.INFO, "Daily report without: " + gap, failed.getCause());
            } catch (TimeoutException late) {
                answer.cancel(true);
                LOG.log(System.Logger.Level.INFO, "Daily report did not wait any longer for: " + gap);
            } catch (InterruptedException stopped) {
                answer.cancel(true);
                Thread.currentThread().interrupt();
            }
            missing(gap);
            return instead;
        };
    }

    void missing(String gap) {
        if (!gap.isEmpty() && !gaps.contains(gap)) gaps.add(gap);
    }

    List<String> gaps() {
        synchronized (gaps) {
            return List.copyOf(gaps);
        }
    }

    @Override public void close() {
        readers.shutdownNow();
    }
}
