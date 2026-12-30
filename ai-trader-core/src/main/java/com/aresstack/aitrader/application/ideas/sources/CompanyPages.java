package com.aresstack.aitrader.application.ideas.sources;

import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.ideas.IdeaRun;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * What the window "Aktie auf einen Blick" knows about the few securities that stand out: figures, valuation, analysts,
 * insiders and news. Read once per run, however many sources look at it, and side by side, because every page takes
 * some seconds.
 */
public final class CompanyPages {
    private static final int AT_ONCE = 6;

    /** Reads one page; may take some seconds. Empty when nothing is known about the security. */
    @FunctionalInterface
    public interface Reader {
        Optional<StockBriefing> read(IdeaSecurity security);
    }

    private final Reader reader;
    private IdeaRun run;
    private final Map<String, Optional<StockBriefing>> pages = new HashMap<>();

    public CompanyPages(Reader reader) {
        this.reader = reader;
    }

    /** The pages of these securities by their key; one that could not be read is missing. */
    synchronized Map<String, StockBriefing> of(IdeaRun about, Collection<IdeaSecurity> securities) {
        if (run != about) {
            run = about;
            pages.clear();
        }
        Map<String, IdeaSecurity> missing = new LinkedHashMap<>();
        for (IdeaSecurity security : securities) if (!pages.containsKey(security.key())) missing.put(security.key(), security);
        if (!missing.isEmpty()) read(missing);
        Map<String, StockBriefing> known = new HashMap<>();
        for (IdeaSecurity security : securities) pages.get(security.key()).ifPresent(page -> known.put(security.key(), page));
        return known;
    }

    private void read(Map<String, IdeaSecurity> missing) {
        ExecutorService workers = Executors.newFixedThreadPool(Math.min(AT_ONCE, missing.size()), work -> {
            Thread thread = new Thread(work, "Handelsideen, Firmendaten");
            thread.setDaemon(true);
            return thread;
        });
        try {
            Map<String, Future<Optional<StockBriefing>>> asked = new LinkedHashMap<>();
            missing.forEach((key, security) -> asked.put(key, workers.submit(() -> reader.read(security))));
            for (Map.Entry<String, Future<Optional<StockBriefing>>> one : asked.entrySet()) pages.put(one.getKey(), answer(one.getValue()));
        } finally {
            workers.shutdownNow();
        }
    }

    /** A page that cannot be read costs its security a few reasons, nothing else. */
    private static Optional<StockBriefing> answer(Future<Optional<StockBriefing>> page) {
        try {
            return page.get();
        } catch (ExecutionException unreadable) {
            return Optional.empty();
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }
}
