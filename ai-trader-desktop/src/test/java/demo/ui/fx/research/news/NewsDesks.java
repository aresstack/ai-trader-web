package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.impact.Companies;
import com.aresstack.aitrader.application.impact.Industries;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.news.story.HeadlineReader;
import com.aresstack.aitrader.application.news.story.NewsArchive;
import com.aresstack.aitrader.application.news.story.NewsDesk;
import com.aresstack.aitrader.application.news.story.NewsLook;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.WorldTopics;

import java.time.Clock;
import java.util.Map;
import java.util.function.UnaryOperator;

/** A desk for tests of other parts of the program that only need the news window to have something in it. */
public final class NewsDesks {
    private NewsDesks() {
    }

    /** Reads this feed and nothing else, keeps nothing, and asks nobody outside. */
    public static NewsDesk of(LiveNews feed) {
        return of(feed, Clock.systemDefaultZone());
    }

    /** The same at a time of the test's own. */
    public static NewsDesk of(LiveNews feed, Clock clock) {
        return new NewsDesk(() -> feed, () -> null, new HeadlineReader(WorldTopics.bundled(), HeadlinePlaces.bundled(), Companies.bundled(Industries.bundled())),
                UnaryOperator.identity(), NewsArchive.none(), new NewsLook(NewsLook.Store.inMemory(NewsLook.State.none())), Map::of, NewsInGerman::none,
                clock, clock.getZone()).start();
    }
}
