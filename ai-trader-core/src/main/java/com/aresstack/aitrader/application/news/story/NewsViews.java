package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.news.story.StoryFilter.Focus;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

/**
 * What the windows with news show right now. Each of them tells it here by itself, with every change, so whoever answers
 * questions on the news, e.g. an advisor, reads what the user sees: the same stories in the same order, with the filters
 * that are set and the story that is open. Nobody has to look into a window for that.
 */
public final class NewsViews {
    /**
     * One window with news.
     *
     * @param window   the id windows are called by; empty for news that are a part of another window
     * @param filter   what narrows the list, with the scope that counts right now
     * @param security whether the news are those of one security, see {@code focus}
     * @param topics   the followed topics on screen by name; empty unless the list shows those
     * @param page     the whole list, also what the user would have to scroll to
     * @param onScreen the rows the user has before their eyes, from the top; empty as long as the list moves or is hidden by an article
     * @param open     the story that is open for reading; null for none
     * @param instead  whether that story takes the place of the list
     * @param marked   the story marked in the list; null for none
     * @param visible  whether the user sees the window; it goes on in the background, e.g. in another perspective
     */
    public record View(String window, StoryFilter filter, boolean security, Focus focus, List<String> topics, StoryPage page, List<NewsStory> onScreen,
                       NewsStory open, boolean instead, NewsStory marked, boolean visible) {
        public View {
            window = window == null ? "" : window;
            Objects.requireNonNull(filter, "filter");
            Objects.requireNonNull(focus, "focus");
            Objects.requireNonNull(page, "page");
            topics = List.copyOf(topics);
            onScreen = List.copyOf(onScreen);
        }
    }

    /** The place of one window; it is gone once it is closed. */
    public final class Place implements AutoCloseable {
        private volatile View view;
        private volatile long used = turns.incrementAndGet();

        private Place() {
        }

        /** Takes the place of what the window told before. */
        public void show(View now) {
            view = now;
        }

        /** The user did something in this window: of several it is the one they mean from now on. */
        public void used() {
            used = turns.incrementAndGet();
        }

        @Override public void close() {
            synchronized (places) {
                places.remove(this);
            }
        }
    }

    private final List<Place> places = new ArrayList<>();
    private final AtomicLong turns = new AtomicLong();

    /** A place for a window that opens. */
    public Place open() {
        Place place = new Place();
        synchronized (places) {
            places.add(place);
        }
        return place;
    }

    /** Every window that told something, those the user sees first, and among them the one used last. */
    public List<View> all() {
        List<Place> known;
        synchronized (places) {
            known = new ArrayList<>(places);
        }
        record Told(View view, long used) {
        }
        return known.stream().map(place -> new Told(place.view, place.used)).filter(told -> told.view() != null)
                .sorted(Comparator.comparing((Told told) -> !told.view().visible()).thenComparing(Comparator.comparingLong(Told::used).reversed())).map(Told::view).toList();
    }

    /** The window the user means when they say "the news": the one they see and used last; empty while there is none. */
    public Optional<View> front() {
        return all().stream().findFirst();
    }

    /** The window with this id. */
    public Optional<View> window(String id) {
        return all().stream().filter(view -> view.window().equalsIgnoreCase(id)).findFirst();
    }
}
