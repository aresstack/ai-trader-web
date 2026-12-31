package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.news.story.NewsDesk.Board;
import com.aresstack.aitrader.application.news.story.NewsDesk.Source;
import com.aresstack.aitrader.domain.news.NewsTimePrecision;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * How new the news are, in words for whoever passes them on. A source that does not answer right now takes nothing away
 * of what is there; whoever hears about it must not take it for news that do not exist.
 */
public final class NewsFreshness {
    private NewsFreshness() {
    }

    /** "Stand der Nachrichten: heute, 09:12.", and what may be missing. */
    public static String of(Board board, Instant now, ZoneId zone) {
        String gaps = gaps(board, now, zone);
        if (board.loading() || board.readAt() == null) return gaps;
        return "Stand der Nachrichten: " + moment(board.readAt(), now, zone) + "." + (gaps.isEmpty() ? "" : " " + gaps);
    }

    /** What may be missing: which sources did not answer the last time, or that none did yet; empty when all of them did. */
    public static String gaps(Board board, Instant now, ZoneId zone) {
        List<String> gaps = new ArrayList<>();
        if (board.loading()) gaps.add("Das Programm lädt die Nachrichten gerade noch, es kommen weitere dazu.");
        else if (board.readAt() == null) gaps.add("Seit dem Start hat noch keine Quelle geantwortet.");
        List<String> silent = board.sources().stream().filter(Source::failed).map(source -> source.name() + " (" + source.trouble().replaceAll("[.\\s]+$", "")
                + (source.asOf() == null ? "" : ", zuletzt gelesen " + moment(source.asOf(), now, zone)) + ")").toList();
        if (!silent.isEmpty()) {
            gaps.add("Zuletzt nicht geantwortet: " + String.join("; ", silent) + ". Was geladen ist, gilt trotzdem; von diesen Quellen können nur neuere Meldungen fehlen.");
        }
        return String.join(" ", gaps);
    }

    private static String moment(Instant time, Instant now, ZoneId zone) {
        return StoryTimes.within(StoryTimes.full(time, NewsTimePrecision.EXACT, now, zone));
    }
}
