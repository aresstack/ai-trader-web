package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.application.news.story.NewsArchive;
import com.aresstack.aitrader.application.news.story.NewsReport;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Invented news of the months before, as if the program had collected them: the headlines of {@link DemoPublicNews} from
 * before the feed begins. They move along with the date, so nothing is put away.
 */
public final class DemoNewsArchive implements NewsArchive {
    private final Clock clock;
    private final ZoneId zone;
    private final DemoPublicNews pages;
    private Map<LocalDate, List<NewsReport>> days = Map.of();
    private LocalDate today;

    public DemoNewsArchive(Clock clock, ZoneId zone) {
        this.clock = clock;
        this.zone = zone;
        this.pages = new DemoPublicNews(clock);
    }

    @Override public synchronized List<NewsReport> read(LocalDate day) {
        LocalDate now = clock.instant().atZone(zone).toLocalDate();
        if (!now.equals(today)) {
            days = pages.kept(zone);
            today = now;
        }
        return List.copyOf(days.getOrDefault(day, List.of()));
    }

    @Override public void add(LocalDate day, Collection<NewsReport> reports) {
    }

    @Override public void forgetBefore(LocalDate day) {
    }
}
