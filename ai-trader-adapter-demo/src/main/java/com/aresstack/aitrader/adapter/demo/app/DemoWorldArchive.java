package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.application.world.CaseArchive;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.WorldNews;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.world.CaseReport;

import java.time.Clock;
import java.util.List;

/**
 * The events of the demo's world as if the program had followed them since they began weeks ago. They move along with the
 * date, so nothing is put away.
 */
public final class DemoWorldArchive implements CaseArchive {
    private final Clock clock;
    private final HeadlinePlaces places;
    private final String source = new DemoWorldNews().label();

    public DemoWorldArchive(Clock clock, HeadlinePlaces places) {
        this.clock = clock;
        this.places = places;
    }

    @Override public List<CaseReport> load() {
        return DemoWorld.headlines(clock.instant()).stream().map(item -> {
            NewsHeadline headline = new NewsHeadline(item.url(), item.publishedAt(), item.title(), item.publisher());
            return new CaseReport(headline.id(), headline.time(), headline.headline(), headline.source(), item.url(), source, List.of(), WorldNews.countries(headline, places));
        }).toList();
    }

    @Override public void save(List<CaseReport> reports) {
    }
}
