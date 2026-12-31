package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.NewsPort;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.NewsHistoryMode;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The broker's headlines, asked for once for everybody: an answer holds for a moment, and whoever asks while a question
 * is on its way waits for that answer. So the windows, the alarms and the reports that want the same list at the same
 * time cost one request. A failure is told to those who waited for it and not kept, the next one asks again.
 */
public final class LiveNews {
    private static final Duration HOLDS = Duration.ofMinutes(1);

    private final NewsPort news;
    private final long holds;
    private final AtomicReference<CompletableFuture<List<NewsHeadline>>> onItsWay = new AtomicReference<>();
    private volatile Answer last;

    private record Answer(List<NewsHeadline> headlines, long at) {
        boolean holds(long nanos) {
            return System.nanoTime() - at < nanos;
        }
    }

    public LiveNews(NewsPort news) {
        this(news, HOLDS);
    }

    /** @param holds how old an answer may be for the next one who asks */
    public LiveNews(NewsPort news, Duration holds) {
        this.news = news;
        this.holds = holds.toNanos();
    }

    public List<NewsHeadline> load() {
        return load(holds);
    }

    /** The list as it is now, for whoever looks for something new; it is what everybody else gets for the next moment. */
    public List<NewsHeadline> fresh() {
        return load(0);
    }

    private List<NewsHeadline> load(long enough) {
        Answer known = last;
        if (known != null && known.holds(enough)) return known.headlines();
        CompletableFuture<List<NewsHeadline>> mine = new CompletableFuture<>(), other = onItsWay.compareAndExchange(null, mine);
        if (other != null) return told(other);
        try {
            // Between the look above and this one an answer may have come in.
            known = last;
            List<NewsHeadline> read = known != null && known.holds(enough) ? known.headlines() : ask();
            mine.complete(read);
            return read;
        } catch (RuntimeException | Error failure) {
            mine.completeExceptionally(failure);
            throw failure;
        } finally {
            onItsWay.set(null);
        }
    }

    private List<NewsHeadline> ask() {
        List<NewsHeadline> read = List.copyOf(news.loadNews());
        last = new Answer(read, System.nanoTime());
        return read;
    }

    private static List<NewsHeadline> told(CompletableFuture<List<NewsHeadline>> answer) {
        try {
            return answer.join();
        } catch (CompletionException failed) {
            throw failed.getCause() instanceof RuntimeException reason ? reason : failed;
        }
    }

    /**
     * Load for a period starting at {@code since} (null for everything). Only a provider with server
     * history receives the bound; a snapshot provider is asked for its full snapshot, which is then
     * filtered locally, so the two cases stay distinguishable.
     */
    public List<NewsHeadline> load(Instant since) {
        if (since == null || historyMode() != NewsHistoryMode.SERVER_HISTORY) return load();
        return List.copyOf(news.loadNews(since));
    }

    /** The headlines on one security, also older ones than the general list holds; empty when the provider keeps no such list. */
    public List<NewsHeadline> about(String instrumentId) {
        return List.copyOf(news.about(instrumentId));
    }

    public NewsHistoryMode historyMode() {
        NewsHistoryMode mode = news.historyMode();
        return mode == null ? NewsHistoryMode.SNAPSHOT : mode;
    }
}
