package com.aresstack.aitrader.application.news;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.news.NewsEntry;
import com.aresstack.aitrader.domain.news.NewsEvidence;
import com.aresstack.aitrader.domain.news.NewsLink;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** The program's news for a test of somebody who reads them: every entry is about what it is tagged with. */
public final class InventedNews implements SecurityNews {
    /** Every question that may have reached a source, e.g. "SCARCE Demo Industrie AG", and "alles" for whoever wants whatever is new. */
    public final List<String> asked = new CopyOnWriteArrayList<>();
    public volatile List<NewsEntry> entries = List.of();
    public volatile List<String> silent = List.of();
    public volatile boolean reached = true;
    /** Thrown at whoever asks; null while all is well. */
    public volatile RuntimeException failure;
    /** How many show the news right now. */
    public volatile int watching;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    /** @param about ids or ISINs of what it is about */
    public static NewsEntry entry(String id, Instant time, String title, String publisher, String... about) {
        return new NewsEntry(new NewsHeadline(id, time, title, publisher, List.of(about)), List.of(new NewsEvidence(NewsMerger.COMDIRECT, id, publisher, title, "", time, null)),
                List.of(), null, null, List.of(NewsLink.company(about.length == 0 ? "" : about[0], true)), "de", null, null);
    }

    /** Something new has come in. */
    public void told(NewsEntry... now) {
        entries = List.of(now);
        listeners.forEach(Runnable::run);
    }

    @Override public List<NewsEntry> known(Instrument security, Instant since) {
        if (failure != null) throw failure;
        List<NewsEntry> found = new ArrayList<>();
        for (NewsEntry entry : entries) {
            NewsHeadline row = entry.headline();
            if (row.time().isBefore(since) || !row.mentions(security.id()) && !row.mentions(security.isin())) continue;
            List<String> about = new ArrayList<>(row.instrumentIds());
            about.add(security.id());
            found.add(new NewsEntry(new NewsHeadline(row.id(), row.time(), row.headline(), row.source(), about), entry.evidence(), entry.similar(), entry.kind(), entry.exclusivity(),
                    entry.links(), entry.language(), entry.firstSeen(), entry.precision()));
        }
        return found;
    }

    @Override public Found read(Instrument security, Instant since, Effort effort) {
        asked.add(effort + " " + security.name());
        return new Found(known(security, since), silent, reached);
    }

    @Override public Found latest(Instant since, Duration enough) {
        asked.add("alles");
        if (failure != null) throw failure;
        return new Found(entries.stream().filter(entry -> !entry.headline().time().isBefore(since)).toList(), silent, reached);
    }

    @Override public Subscription onChange(Runnable changed) {
        listeners.add(changed);
        return () -> listeners.remove(changed);
    }

    @Override public Subscription watch() {
        watching++;
        return () -> watching--;
    }
}
