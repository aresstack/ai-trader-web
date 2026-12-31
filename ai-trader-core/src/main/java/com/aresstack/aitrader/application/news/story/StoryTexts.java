package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.ReadNewsArticle;
import com.aresstack.aitrader.application.context.ArticleReader.Article;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * The texts behind the headlines: the broker's own article, otherwise the publisher's page as far as this program may read
 * it. Whoever wants a text asks here, a window as well as an advisor, so a text is fetched once however many want it. It
 * is remembered while the program runs, never stored, because it belongs to its publisher.
 *
 * <p>A request is never broken off: a broken off question can cost the connection to the broker.
 */
public final class StoryTexts {
    /** So many texts are remembered. */
    private static final int REMEMBERED = 200;
    /** More than a few attempts only make the reader wait. */
    private static final int ATTEMPTS = 3;
    private static final String LOGIN = "Artikel von comdirect gibt es nach der Anmeldung.";

    /**
     * @param text   the readable text; empty when there is none
     * @param note   what the reader has to know about it, e.g. why there is none; may be empty
     * @param report the report it belongs to; null without a text and for an article nobody has the report of
     */
    public record Text(String text, String note, NewsReport report) {
        public static final Text NONE = new Text("", "", null);

        public boolean empty() {
            return text.isEmpty();
        }
    }

    /** Pages on the web, as far as the program is set up to read them. */
    public interface Pages {
        /** Why the page behind a link cannot be read here, in a few words; empty when it can. */
        String obstacle(String url);

        /** @throws IllegalStateException with the reason for the reader when it could not be read after all */
        Article read(String url);

        /** A program that reads no page. */
        static Pages none(String reason) {
            return new Pages() {
                @Override public String obstacle(String url) { return reason; }
                @Override public Article read(String url) { throw new IllegalStateException(reason); }
            };
        }
    }

    /** One place the text of a report can be read at; an article of which only the broker's id is known has no report. */
    private record Way(NewsReport report, String item, String url) {
        private String id() {
            return report == null ? item : report.id();
        }
    }

    private final ReadNewsArticle broker;
    private final BooleanSupplier connected;
    private final Pages pages;
    /** By the id of the report a text belongs to. */
    private final Map<String, Text> known = new LinkedHashMap<>();
    private final Map<String, CompletableFuture<Text>> underWay = new ConcurrentHashMap<>();

    /**
     * @param broker    null when there is no broker
     * @param connected whether the broker answers right now
     */
    public StoryTexts(ReadNewsArticle broker, BooleanSupplier connected, Pages pages) {
        this.broker = broker;
        this.connected = Objects.requireNonNull(connected, "connected");
        this.pages = Objects.requireNonNull(pages, "pages");
    }

    /** The text that was read of this story before; empty when there was none. */
    public Optional<Text> known(NewsStory story) {
        synchronized (known) {
            return reports(story).stream().map(report -> known.get(report.id())).filter(Objects::nonNull).findFirst();
        }
    }

    /** Whether there is a place its text can be tried to be read at right now. */
    public boolean reachable(NewsStory story) {
        return !ways(story).isEmpty();
    }

    /**
     * The text of a story, read now unless it is known. It takes as long as the broker or the publisher does, so never call
     * it on the interface thread. Whoever asks for a story whose text is on its way waits for the same answer.
     */
    public Text read(NewsStory story) {
        Optional<Text> before = known(story);
        if (before.isPresent()) return before.get();
        List<Way> ways = ways(story);
        return ways.isEmpty() ? Text.NONE : once(story.lead().id(), () -> known(story), ways);
    }

    /** The broker's article with this id, for whoever kept only that of a report; otherwise like {@link #read(NewsStory)}. */
    public Text article(String item) {
        Supplier<Optional<Text>> before = () -> {
            synchronized (known) {
                return Optional.ofNullable(known.get(item));
            }
        };
        Optional<Text> text = before.get();
        if (text.isPresent()) return text.get();
        if (broker == null || !connected.getAsBoolean()) return new Text("", LOGIN, null);
        return once(item, before, List.of(new Way(null, item, "")));
    }

    /** @param before what is known of it by now */
    private Text once(String key, Supplier<Optional<Text>> before, List<Way> ways) {
        CompletableFuture<Text> mine = new CompletableFuture<>();
        CompletableFuture<Text> other = underWay.putIfAbsent(key, mine);
        if (other != null) return other.join();
        Text text = Text.NONE;
        try {
            // Between the first look and here the one who was asked before may have come back with it.
            text = before.get().orElseGet(() -> fetch(ways));
            return text;
        } finally {
            underWay.remove(key, mine);
            mine.complete(text);
        }
    }

    /** One page by its address, for a link that belongs to no story; read anew every time. */
    public Article page(String url) {
        return pages.read(url);
    }

    /** Why no text of these stories is {@link #reachable}, in whole sentences. */
    public String whyNot(Collection<NewsStory> stories) {
        List<NewsReport> reports = stories.stream().flatMap(story -> story.reports().stream()).toList();
        List<String> reasons = new ArrayList<>();
        if (broker != null && !connected.getAsBoolean() && reports.stream().anyMatch(report -> report.atBroker().isPresent())) {
            reasons.add(LOGIN);
        }
        List<String> obstacles = reports.stream().map(NewsReport::url).filter(url -> !url.isEmpty()).map(pages::obstacle).filter(reason -> !reason.isEmpty()).distinct().toList();
        if (!obstacles.isEmpty()) reasons.add("Die Seiten der Herausgeber kann das Programm nicht lesen: " + String.join("; ", obstacles) + ".");
        return reasons.isEmpty() ? "Die Quelle liefert nicht mehr." : String.join(" ", reasons);
    }

    /** The leading report first, because the headline is its own. */
    private static List<NewsReport> reports(NewsStory story) {
        List<NewsReport> reports = new ArrayList<>(List.of(story.lead()));
        story.reports().stream().filter(report -> report != story.lead()).forEach(reports::add);
        return reports;
    }

    /** The broker's article before a page on the web. */
    private List<Way> ways(NewsStory story) {
        List<NewsReport> reports = reports(story);
        List<Way> ways = new ArrayList<>();
        if (broker != null && connected.getAsBoolean()) {
            for (NewsReport report : reports) report.atBroker().ifPresent(item -> ways.add(new Way(report, item, "")));
        }
        for (NewsReport report : reports) if (!report.url().isEmpty() && pages.obstacle(report.url()).isEmpty()) ways.add(new Way(report, "", report.url()));
        return ways.subList(0, Math.min(ATTEMPTS, ways.size()));
    }

    private Text fetch(List<Way> ways) {
        String reason = "";
        for (Way way : ways) {
            try {
                if (way.url().isEmpty()) {
                    String text = broker.load(way.item()).strip();
                    if (!text.isEmpty()) return remember(way, new Text(text, "", way.report()));
                } else {
                    Article article = pages.read(way.url());
                    if (!article.text().isEmpty()) return remember(way, new Text(article.text(), article.note(), way.report()));
                }
            } catch (RuntimeException failure) {
                if (reason.isEmpty() && failure.getMessage() != null) reason = failure.getMessage();
            }
        }
        return new Text("", reason, null);
    }

    private Text remember(Way way, Text text) {
        synchronized (known) {
            known.put(way.id(), text);
            while (known.size() > REMEMBERED) known.remove(known.keySet().iterator().next());
        }
        return text;
    }
}
