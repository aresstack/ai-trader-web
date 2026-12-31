package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.news.story.NewsStory;
import com.aresstack.aitrader.application.news.story.StoryTexts;
import com.aresstack.aitrader.application.news.story.StoryTexts.Text;
import javafx.application.Platform;

import java.util.Optional;
import java.util.function.Consumer;

/**
 * Fetches the text of the story that is open in one window. One text at a time, and only the one that is open now; whoever
 * pages on quickly asks for no text in between.
 */
final class ArticleTexts implements AutoCloseable {
    private record Wish(NewsStory story, Consumer<Text> then) {
    }

    private final StoryTexts texts;
    private Wish wanted;
    private boolean busy;
    private volatile boolean closed;

    ArticleTexts(StoryTexts texts) {
        this.texts = texts;
    }

    /**
     * Asks for the text of the story that is open now; the answer comes on the interface thread, at once when it is known.
     *
     * @return true when it is on its way, false when it was given already
     */
    boolean read(NewsStory story, Consumer<Text> then) {
        Optional<Text> known = texts.known(story);
        if (known.isPresent() || !texts.reachable(story)) {
            wanted = null;
            then.accept(known.orElse(Text.NONE));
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
        Thread.ofVirtual().name("news-article").start(() -> {
            Text text = texts.read(wish.story());
            Platform.runLater(() -> finished(wish, text));
        });
    }

    private void finished(Wish wish, Text text) {
        busy = false;
        if (closed) return;
        if (wanted == wish) {
            wanted = null;
            wish.then().accept(text);
        } else {
            next();
        }
    }

    @Override public void close() {
        closed = true;
        wanted = null;
    }
}
