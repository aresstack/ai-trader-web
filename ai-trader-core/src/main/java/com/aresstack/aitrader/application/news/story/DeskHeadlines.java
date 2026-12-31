package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.news.story.NewsDesk.Board;
import com.aresstack.aitrader.application.news.story.NewsDesk.Source;
import com.aresstack.aitrader.application.world.WorldHeadlines;
import com.aresstack.aitrader.domain.NewsHeadline;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The news of the {@link NewsDesk} report by report, for whoever does not go by stories: the world situation, because two
 * reports of one story may name different countries, and the analyses and scripts that count headlines. No question here
 * asks a source.
 */
public final class DeskHeadlines implements WorldHeadlines {
    /** How long the first answers of the sources may take before the news of the days before are told alone, and how long the disk may. */
    private static final Duration FIRST = Duration.ofSeconds(20), STORED = Duration.ofSeconds(10);
    private static final Comparator<NewsReport> NEWEST_FIRST = Comparator.comparing(NewsReport::time).reversed();

    private final Supplier<NewsDesk> desk;
    private Board told;
    private Reading reading = WorldHeadlines.none().read();

    /** @param desk null inside while the program has none */
    public DeskHeadlines(Supplier<NewsDesk> desk) {
        this.desk = desk;
    }

    @Override public Reading read() {
        NewsDesk news = desk.get();
        if (news == null) return reading;
        await(news.firstReading(), FIRST, null);
        synchronized (this) {
            Board board = news.board();
            if (board != told) {
                List<NewsReport> reports = board.stories().stream().flatMap(story -> story.reports().stream()).toList();
                // As long as no source answered since the start, these are as new as the newest of them.
                Instant at = board.readAt() != null ? board.readAt() : reports.stream().map(NewsReport::seen).max(Comparator.naturalOrder()).orElse(null);
                reading = new Reading(items(news, reports), board.reach().atStartOfDay(news.zone()).toInstant(), board.sources().stream().map(DeskHeadlines::line).toList(),
                        NewsFreshness.of(board, news.clock().instant(), news.zone()), at);
                told = board;
            }
            return reading;
        }
    }

    @Override public List<Item> earlier(Instant from, Instant until) {
        NewsDesk news = desk.get();
        if (news == null) return List.of();
        List<NewsReport> kept = await(news.past(from.atZone(news.zone()).toLocalDate(), until.atZone(news.zone()).toLocalDate()), STORED, List.of());
        return items(news, kept.stream().filter(report -> !report.time().isBefore(from) && report.time().isBefore(until)).toList());
    }

    /**
     * Every headline since then, newest first, for whoever counts or searches them on their own. Besides the ids its source
     * gave it, each names the ISINs of the companies it is about. What is older than the board is read from the disk, so
     * call it from a worker.
     */
    public List<NewsHeadline> since(Instant from) {
        NewsDesk news = desk.get();
        if (news == null) return List.of();
        await(news.firstReading(), FIRST, null);
        Board board = news.board();
        Map<String, NewsReport> found = new HashMap<>();
        board.stories().forEach(story -> story.reports().forEach(report -> found.put(report.id(), report)));
        LocalDate first = from.atZone(news.zone()).toLocalDate();
        if (first.isBefore(board.reach())) await(news.past(first, null), STORED, List.of()).forEach(report -> found.putIfAbsent(report.id(), report));
        return found.values().stream().filter(report -> !report.time().isBefore(from)).sorted(NEWEST_FIRST)
                .map(report -> headline(report, Stream.concat(report.instruments().stream(), news.isins(report).stream()).distinct().toList())).toList();
    }

    private static NewsHeadline headline(NewsReport report, List<String> instruments) {
        return new NewsHeadline(report.id(), report.time(), report.title(), report.publisher(), instruments, report.countries());
    }

    private static List<Item> items(NewsDesk news, Collection<NewsReport> reports) {
        return reports.stream().sorted(NEWEST_FIRST)
                .map(report -> new Item(headline(report, report.instruments()), report.url(), carriers(news, report), report.code())).toList();
    }

    private static String carriers(NewsDesk news, NewsReport report) {
        return report.carriers().stream().map(carrier -> news.sourceName(carrier.provider())).distinct().collect(Collectors.joining(", "));
    }

    private static String line(Source source) {
        String delivered = source.name() + ": " + source.reports() + " Meldungen";
        if (source.trouble().isEmpty()) return delivered;
        return source.off() || source.reports() == 0 ? source.name() + ": " + source.trouble() : delivered + ", letzter gültiger Stand (" + source.trouble() + ")";
    }

    private static <T> T await(CompletableFuture<T> answer, Duration patience, T otherwise) {
        try {
            return answer.get(patience.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return otherwise;
        } catch (ExecutionException | TimeoutException late) {
            return otherwise;
        }
    }
}
