package demo.ui.fx.chart.events;

import com.aresstack.aitrader.application.chart.ChartEvents.Event;
import com.aresstack.aitrader.application.chart.ChartEvents.Kind;
import com.aresstack.aitrader.application.chart.ChartEvents.Query;
import com.aresstack.aitrader.application.chart.ChartEvents.Source;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.news.story.NewsDesk;
import com.aresstack.aitrader.application.news.story.NewsStory;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * News about the charted security. A chart of a few days shows all of it, a longer one only what matters for the price;
 * otherwise the marks would stand side by side.
 */
final class NewsEvents implements Source {
    private static final Duration ALL = Duration.ofDays(4);

    private final Supplier<NewsDesk> news;
    private final Supplier<NewsInGerman> german;
    private final Subject subject;
    private final Settled settled;
    private final Opening opening;
    private final Clock clock;

    /** @param news the news of the program; null inside while there are none */
    NewsEvents(Supplier<NewsDesk> news, Supplier<NewsInGerman> german, Subject subject, Settled settled, Opening opening, Clock clock) {
        this.news = news;
        this.german = german;
        this.subject = subject;
        this.settled = settled;
        this.opening = opening;
        this.clock = clock;
    }

    @Override public Set<Kind> kinds() {
        return Set.of(Kind.NEWS);
    }

    @Override public String missing(Kind kind, Instrument instrument) {
        return news.get() == null ? "Es sind gerade keine Nachrichten da." : "";
    }

    @Override public List<Event> events(Query query) {
        NewsDesk desk = news.get();
        if (desk == null) return List.of();
        Instrument about = subject.of(query.instrument());
        settled.read(query.instrument(), "news " + about.id(), () -> desk.about(about));
        LocalDate from = EventTime.dayOf(query.from());
        if (from.isBefore(desk.board().reach())) desk.reachBack(from);
        LocalDate today = LocalDate.now(clock.withZone(EventTime.ZONE));
        boolean few = query.daily() || Duration.between(query.from(), clock.instant()).compareTo(ALL) > 0;
        return desk.board().stories().stream().filter(story -> !story.time().isBefore(query.from()) && (!few || story.important()))
                .filter(story -> story.concerns(about.id(), about.isin())).map(story -> event(story, today)).toList();
    }

    private Event event(NewsStory story, LocalDate today) {
        List<String> publishers = story.publishers();
        String who = publishers.isEmpty() ? "" : " · " + publishers.getFirst() + (publishers.size() == 1 ? "" : " und " + (publishers.size() - 1) + " weitere");
        Instant at = story.time();
        return new Event("news-" + story.id(), Kind.NEWS, "", at, EventTime.when(at, today) + who, german.get().shown(story.title()), story.teaser(), story.important(),
                "Nachricht öffnen");
    }

    @Override public void open(Event event, Instrument instrument, Listing listing) {
        opening.article(event.id().substring("news-".length()));
    }
}
