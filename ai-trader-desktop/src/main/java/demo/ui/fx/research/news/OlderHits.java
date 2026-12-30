package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.news.story.NewsDesk;
import com.aresstack.aitrader.application.news.story.NewsDesk.Board;
import com.aresstack.aitrader.application.news.story.NewsStory;
import com.aresstack.aitrader.application.port.Subscription;
import javafx.application.Platform;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * What the search of a news window finds in the days before those the desk holds in full. The desk looks through them on
 * a thread of its own; everything here belongs to the interface thread.
 */
final class OlderHits {
    /** A single letter stands in every headline. */
    private static final int LETTERS = 2;

    private final NewsDesk desk;
    private final Runnable changed;
    private String words = "";
    private LocalDate from;
    private NewsDesk.Found found;
    private Subscription search;

    /** @param changed told on the interface thread whenever more was found, and once at the end */
    OlderHits(NewsDesk desk, Runnable changed) {
        this.desk = desk;
        this.changed = changed;
    }

    /**
     * Looks for these words; the same question again changes nothing, another one takes the place of the one before.
     *
     * @param typed what stands in the search field
     * @param day   the first day that counts; null for as far back as anything is kept
     */
    void look(String typed, LocalDate day) {
        String asked = typed.strip();
        if (asked.equals(words) && Objects.equals(day, from)) return;
        close();
        words = asked;
        from = day;
        if (asked.length() < LETTERS) return;
        Subscription[] mine = new Subscription[1];
        mine[0] = desk.search(asked, day, answer -> Platform.runLater(() -> {
            if (search == null || search != mine[0]) return;
            found = answer;
            changed.run();
        }));
        search = mine[0];
    }

    /** Whether older days are still being looked through. */
    boolean running() {
        return search != null && (found == null || !found.done());
    }

    /** The oldest day with news that was looked through; empty while nobody searches, or when nothing older is kept. */
    Optional<LocalDate> first() {
        return Optional.ofNullable(found).map(NewsDesk.Found::first);
    }

    /** What was found so far. */
    List<NewsStory> stories() {
        return found == null ? List.of() : found.stories();
    }

    /** Everything a search chooses from: what the desk has, and what was found of the days before. */
    static List<NewsStory> together(Board board, List<NewsStory> older) {
        if (older.isEmpty()) return board.stories();
        // The desk may have some of it as well, because somebody asked for the news of one security.
        Set<String> known = new HashSet<>();
        older.forEach(story -> story.reports().forEach(report -> known.add(report.id())));
        return Stream.concat(board.stories().stream().filter(story -> story.reports().stream().noneMatch(report -> known.contains(report.id()))), older.stream()).toList();
    }

    /** Gives the search up. */
    void close() {
        if (search != null) search.close();
        search = null;
        found = null;
        words = "";
        from = null;
    }
}
