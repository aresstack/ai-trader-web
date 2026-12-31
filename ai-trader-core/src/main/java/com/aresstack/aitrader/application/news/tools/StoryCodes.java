package com.aresstack.aitrader.application.news.tools;

import com.aresstack.aitrader.application.news.story.NewsDesk.Board;
import com.aresstack.aitrader.application.news.story.NewsStory;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** Finds the story somebody means by the short name it was told with, see {@link NewsStory#code}. */
final class StoryCodes {
    private static final int REMEMBERED = 500;

    /** What was told last, by its short name: a story of older days is not on the board. */
    private final Map<String, NewsStory> told = new LinkedHashMap<>();

    /** The short name of a story that is told to somebody who may ask for it later. */
    synchronized String tell(NewsStory story) {
        String code = story.code();
        told.remove(code);
        told.put(code, story);
        while (told.size() > REMEMBERED) told.remove(told.keySet().iterator().next());
        return code;
    }

    /**
     * The story somebody means with a short name or with the id of a report, as the board has it now, otherwise as it was
     * told.
     */
    Optional<NewsStory> find(String words, Board board) {
        String meant = words.strip().replaceAll("^[\\[(„\"]+|[])“\"]+$", "");
        String code = meant.toLowerCase(Locale.ROOT);
        for (NewsStory story : board.stories()) {
            if (story.holds(meant) || story.reports().stream().anyMatch(report -> report.code().equals(code))) return Optional.of(story);
        }
        synchronized (this) {
            return Optional.ofNullable(told.get(code));
        }
    }
}
