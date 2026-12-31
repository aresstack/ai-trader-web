package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.news.story.StoryFilter.Focus;
import com.aresstack.aitrader.application.news.story.StoryFilter.Scope;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Which window the user means when they say "the news". */
class NewsViewsTest {
    private final NewsViews views = new NewsViews();

    private static NewsViews.View view(String window, boolean visible) {
        return new NewsViews.View(window, StoryFilter.of(Scope.ALL), false, Focus.none(), List.of(), new StoryPage(List.of()), List.of(), null, false, null, visible);
    }

    private List<String> all() {
        return views.all().stream().map(NewsViews.View::window).toList();
    }

    @Test void theOneTheySeeAndUsedLast() {
        assertEquals(Optional.empty(), views.front());
        NewsViews.Place first = views.open(), second = views.open(), third = views.open();
        assertEquals(List.of(), all(), "a window that told nothing yet is not there");
        first.show(view("news-1", true));
        second.show(view("news-2", true));
        third.show(view("news-3", false));
        assertEquals(List.of("news-2", "news-1", "news-3"), all(), "the newest, and what is hidden at the end");
        first.used();
        third.used();
        assertEquals(List.of("news-1", "news-2", "news-3"), all());
        assertEquals("news-1", views.front().orElseThrow().window());

        // The user goes to the other perspective.
        first.show(view("news-1", false));
        second.show(view("news-2", false));
        third.show(view("news-3", true));
        assertEquals(List.of("news-3", "news-1", "news-2"), all());

        third.close();
        assertEquals(List.of("news-1", "news-2"), all());
        assertEquals(Optional.empty(), views.window("news-3"));
        assertEquals("news-2", views.window("NEWS-2").orElseThrow().window());
    }
}
