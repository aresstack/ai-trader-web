package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.NewsPort;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.NewsHistoryMode;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class LiveNewsTest {
    private static final NewsHeadline HEADLINE = new NewsHeadline("test", Instant.EPOCH, "Test", "Demo");
    private final AtomicInteger asked = new AtomicInteger();
    private volatile String failure = "";
    private volatile Runnable meanwhile = () -> { };
    private final NewsPort port = () -> {
        asked.incrementAndGet();
        meanwhile.run();
        if (!failure.isEmpty()) throw new IllegalStateException(failure);
        return List.of(HEADLINE);
    };

    @Test void delegatesNewsWithoutControllingSession() {
        var source = new ArrayList<>(List.of(HEADLINE));
        var news = new LiveNews(() -> source);
        var result = news.load();
        source.clear();
        assertEquals(List.of(HEADLINE), result);
        assertThrows(UnsupportedOperationException.class, result::clear);
    }

    @Test void passesPeriodOnlyToProvidersWithServerHistory() {
        var since = new ArrayList<Instant>();
        var snapshot = new LiveNews(() -> List.of());
        assertEquals(NewsHistoryMode.SNAPSHOT, snapshot.historyMode());
        assertTrue(snapshot.load(Instant.EPOCH).isEmpty());
        var server = new LiveNews(new NewsPort() {
            @Override public List<NewsHeadline> loadNews() { since.add(null); return List.of(); }
            @Override public List<NewsHeadline> loadNews(Instant value) { since.add(value); return List.of(); }
            @Override public NewsHistoryMode historyMode() { return NewsHistoryMode.SERVER_HISTORY; }
        });
        server.load(Instant.EPOCH);
        server.load(null);
        assertEquals(Arrays.asList(Instant.EPOCH, null), since);
    }

    @Test void oneAnswerIsEnoughForEverybodyForAMoment() {
        LiveNews news = new LiveNews(port);
        assertSame(news.load(), news.load(Instant.EPOCH));
        assertEquals(1, asked.get());
        news.fresh();
        assertEquals(2, asked.get(), "whoever looks for something new asks");
        news.load();
        assertEquals(2, asked.get(), "and the others have it as well");

        LiveNews exact = new LiveNews(port, Duration.ZERO);
        exact.load();
        exact.load();
        assertEquals(4, asked.get());
    }

    @Test void whoAsksWhileAQuestionIsOnItsWayWaitsForThatAnswer() throws Exception {
        CountDownLatch reading = new CountDownLatch(1), go = new CountDownLatch(1);
        meanwhile = () -> {
            reading.countDown();
            pause(go);
        };
        LiveNews news = new LiveNews(port);
        CompletableFuture<List<NewsHeadline>> desk = CompletableFuture.supplyAsync(news::fresh);
        assertTrue(reading.await(10, TimeUnit.SECONDS));
        CompletableFuture<List<NewsHeadline>> alarm = CompletableFuture.supplyAsync(news::load), report = CompletableFuture.supplyAsync(news::fresh);
        Thread.sleep(50);
        go.countDown();
        assertEquals(List.of(HEADLINE), desk.get(10, TimeUnit.SECONDS));
        assertEquals(List.of(HEADLINE), alarm.get(10, TimeUnit.SECONDS));
        assertEquals(List.of(HEADLINE), report.get(10, TimeUnit.SECONDS));
        assertEquals(1, asked.get());
    }

    @Test void aFailureIsToldToThoseWhoWaitedAndNotKept() throws Exception {
        CountDownLatch reading = new CountDownLatch(1), go = new CountDownLatch(1);
        meanwhile = () -> {
            reading.countDown();
            pause(go);
        };
        failure = "keine Sitzung";
        LiveNews news = new LiveNews(port);
        CompletableFuture<List<NewsHeadline>> first = CompletableFuture.supplyAsync(news::load);
        assertTrue(reading.await(10, TimeUnit.SECONDS));
        CompletableFuture<List<NewsHeadline>> second = CompletableFuture.supplyAsync(news::load);
        Thread.sleep(50);
        go.countDown();
        for (CompletableFuture<List<NewsHeadline>> waited : List.of(first, second)) {
            Throwable reason = assertThrows(CompletionException.class, () -> waited.orTimeout(10, TimeUnit.SECONDS).join()).getCause();
            assertEquals("keine Sitzung", assertInstanceOf(IllegalStateException.class, reason).getMessage());
        }
        assertEquals(1, asked.get());

        failure = "";
        assertEquals(List.of(HEADLINE), news.load());
        failure = "wieder weg";
        assertEquals(List.of(HEADLINE), news.load(), "what was read a moment ago still holds");
        assertThrows(IllegalStateException.class, news::fresh);
        assertEquals(List.of(HEADLINE), news.load());
    }

    private static void pause(CountDownLatch go) {
        try {
            go.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
