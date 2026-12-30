package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.ReadNewsArticle;
import com.aresstack.aitrader.application.context.ArticleReader.Article;
import com.aresstack.aitrader.application.news.story.NewsReport;
import com.aresstack.aitrader.application.news.story.NewsStory;
import javafx.application.Platform;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Fetches the text of a story: the broker's own article, otherwise the publisher's page through the user's own Argos.
 * One text at a time, and only the one that is open now; whoever pages on quickly asks for no text in between. A text
 * is remembered while the program runs, never stored.
 *
 * <p>A request is never broken off: a broken off question can cost the connection to the broker.
 */
final class ArticleTexts implements AutoCloseable {
    private static final int REMEMBERED = 60;

    /**
     * @param text   the readable text; empty when there is none
     * @param note   what the reader has to know about it, e.g. why there is none; may be empty
     * @param report the report it belongs to; null without a text
     */
    record Text(String text, String note, NewsReport report) {
        static final Text NONE = new Text("", "", null);
    }

    private record Wish(NewsStory story, Consumer<Text> then) {
    }

    private final ReadNewsArticle broker;
    private final BooleanSupplier connected;
    private final Function<String, Article> publisher;
    private final BooleanSupplier reachesPublishers;
    private final Map<String, Text> known = new LinkedHashMap<>();
    private Wish wanted;
    private boolean busy;
    private volatile boolean closed;

    /**
     * @param broker            null when there is no broker
     * @param connected         whether the broker answers right now
     * @param publisher         reads the page behind a link; throws {@link IllegalStateException} with the reason when it cannot
     * @param reachesPublishers whether the user has set up what {@code publisher} needs
     */
    ArticleTexts(ReadNewsArticle broker, BooleanSupplier connected, Function<String, Article> publisher, BooleanSupplier reachesPublishers) {
        this.broker = broker;
        this.connected = connected;
        this.publisher = publisher;
        this.reachesPublishers = reachesPublishers;
    }

    /**
     * Asks for the text of the story that is open now; the answer comes on the interface thread, at once when it is known.
     *
     * @return true when it is on its way, false when it was given already
     */
    boolean read(NewsStory story, Consumer<Text> then) {
        Text text = known.get(story.lead().id());
        if (text != null) {
            wanted = null;
            then.accept(text);
            return false;
        }
        if (ways(story).isEmpty()) {
            wanted = null;
            then.accept(Text.NONE);
            return false;
        }
        wanted = new Wish(story, then);
        if (!busy) next();
        return true;
    }

    /** Nothing is open any more. */
    void forget() {
        wanted = null;
    }

    private void next() {
        Wish wish = wanted;
        if (closed || wish == null) return;
        busy = true;
        List<Way> ways = ways(wish.story());
        Thread.ofVirtual().name("news-article").start(() -> {
            Text text = fetch(ways);
            Platform.runLater(() -> finished(wish, text));
        });
    }

    private void finished(Wish wish, Text text) {
        busy = false;
        if (closed) return;
        if (!text.text().isEmpty()) {
            known.put(wish.story().lead().id(), text);
            while (known.size() > REMEMBERED) known.remove(known.keySet().iterator().next());
        }
        if (wanted == wish) {
            wanted = null;
            wish.then().accept(text);
        } else {
            next();
        }
    }

    /** One place the text of a report can be read at. */
    private record Way(NewsReport report, String item, String url) {
    }

    /** The leading report first; the broker's article before a page on the web. */
    private List<Way> ways(NewsStory story) {
        List<NewsReport> reports = new ArrayList<>(List.of(story.lead()));
        story.reports().stream().filter(report -> report != story.lead()).forEach(reports::add);
        List<Way> ways = new ArrayList<>();
        if (broker != null && connected.getAsBoolean()) {
            for (NewsReport report : reports) report.atBroker().ifPresent(item -> ways.add(new Way(report, item, "")));
        }
        if (reachesPublishers.getAsBoolean()) {
            for (NewsReport report : reports) if (!report.url().isEmpty()) ways.add(new Way(report, "", report.url()));
        }
        // More than a few attempts only make the reader wait.
        return ways.subList(0, Math.min(3, ways.size()));
    }

    private Text fetch(List<Way> ways) {
        String reason = "";
        for (Way way : ways) {
            try {
                if (way.url().isEmpty()) {
                    String text = broker.load(way.item()).strip();
                    if (!text.isEmpty()) return new Text(text, "", way.report());
                } else {
                    Article article = publisher.apply(way.url());
                    if (!article.text().isEmpty()) return new Text(article.text(), article.note(), way.report());
                }
            } catch (RuntimeException failure) {
                if (reason.isEmpty() && failure.getMessage() != null) reason = failure.getMessage();
            }
        }
        return new Text("", reason, null);
    }

    @Override public void close() {
        closed = true;
        wanted = null;
    }
}
