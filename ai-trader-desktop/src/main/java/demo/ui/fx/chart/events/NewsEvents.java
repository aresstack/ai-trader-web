package demo.ui.fx.chart.events;

import com.aresstack.aitrader.application.chart.ChartEvents.Event;
import com.aresstack.aitrader.application.chart.ChartEvents.Kind;
import com.aresstack.aitrader.application.chart.ChartEvents.Query;
import com.aresstack.aitrader.application.chart.ChartEvents.Source;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.news.story.HeadlineReader;
import com.aresstack.aitrader.application.news.story.NewsDesk;
import com.aresstack.aitrader.application.news.story.NewsStory;
import com.aresstack.aitrader.application.news.story.StoryFilter;
import com.aresstack.aitrader.application.news.story.StoryFilter.Focus;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.news.NewsTimePrecision;
import demo.ui.fx.DemoMode;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * News about the charted security itself, not those that only mention it. A chart of a few days shows all of them, a
 * longer one only what matters for the price, otherwise the marks would stand side by side. An index has no news of its
 * own: it follows what matters for its market.
 */
final class NewsEvents implements Source {
    private static final String ID = "news-";
    private static final Duration FEW_DAYS = Duration.ofDays(4);
    /** So many older pages about one security are read for a longer chart, as long as each brings something new. */
    private static final int OLDER_PAGES = 2;

    /** How many older pages were asked for, and how far the news went back at that time. */
    private record Reached(int pages, Instant oldest) {
    }

    private final Supplier<NewsDesk> news;
    private final NewsInGerman german;
    private final Subject subject;
    private final Function<Instrument, Focus> focus;
    private final Settled settled;
    private final Opening opening;
    private final Clock clock;
    private final Map<String, Reached> reached = new ConcurrentHashMap<>();

    /**
     * @param news  the news of the program; null inside while there are none
     * @param focus what the news of a security are about, the same as in the news window
     */
    NewsEvents(Supplier<NewsDesk> news, NewsInGerman german, Subject subject, Function<Instrument, Focus> focus, Settled settled, Opening opening, Clock clock) {
        this.news = news;
        this.german = german;
        this.subject = subject;
        this.focus = focus;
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
        Instrument charted = query.instrument();
        Instrument about = subject.of(charted);
        settled.read(charted, ID + about.id(), () -> desk.about(about));
        LocalDate from = EventTime.dayOf(query.from());
        NewsDesk.Board board = desk.board();
        Focus wanted = focus.apply(charted);
        if (from.isBefore(board.reach())) settled.read(charted, ID + "since " + from, () -> desk.reachBack(wanted, from));

        List<NewsStory> own = own(board, wanted);
        if (query.daily() || Duration.between(query.from(), clock.instant()).compareTo(FEW_DAYS) > 0) {
            older(desk, charted, about, own, query.from());
            own = own.stream().filter(NewsStory::important).toList();
        }
        LocalDate today = LocalDate.now(clock.withZone(EventTime.ZONE));
        return own.stream().filter(story -> !story.time().isBefore(query.from())).map(story -> event(story, today)).toList();
    }

    private List<NewsStory> own(NewsDesk.Board board, Focus wanted) {
        if (!wanted.set()) return List.of();
        // A share is found by its ISIN and its names; an index, gold or a currency by what the news window shows for it.
        if (wanted.name().isEmpty()) return board.stories().stream().filter(story -> story.about(wanted.instrumentId(), wanted.isin())).toList();
        List<NewsStory> found = StoryFilter.of(StoryFilter.Scope.THIS).apply(board.stories(), wanted, german, clock.instant(), EventTime.ZONE);
        return wanted.country().isEmpty() ? found : found.stream().filter(NewsStory::important).toList();
    }

    /** The first page about a security may end after a day; a longer chart asks for a little more. */
    private void older(NewsDesk desk, Instrument charted, Instrument about, List<NewsStory> known, Instant from) {
        Instant oldest = known.stream().map(NewsStory::time).min(Instant::compareTo).orElse(null);
        if (oldest == null || !oldest.isAfter(from)) return;
        Reached last = reached.getOrDefault(about.id(), new Reached(0, Instant.MAX));
        if (last.pages() >= OLDER_PAGES || !oldest.isBefore(last.oldest())) return;
        settled.read(charted, ID + about.id() + " page " + last.pages(), () -> {
            reached.put(about.id(), new Reached(last.pages() + 1, oldest));
            desk.olderAbout(about);
        });
    }

    private Event event(NewsStory story, LocalDate today) {
        List<String> publishers = story.publishers();
        String who = publishers.isEmpty() ? "" : " · " + publishers.getFirst() + (publishers.size() == 1 ? "" : " und " + (publishers.size() - 1) + " weitere");
        Instant at = story.time();
        boolean timed = story.reports().stream().anyMatch(report -> report.precision() == NewsTimePrecision.EXACT);
        String title = german.headline(story.lead().title()).map(HeadlineReader::plain).filter(said -> !said.isBlank()).orElse(story.title());
        // A foreign teaser below a German title would be two languages in one box.
        String text = title.equals(story.title()) && !story.teaser().equalsIgnoreCase(title) ? story.teaser() : "";
        // On a picture of the demo a headline would look real, unless its names say that it is made up.
        if (DemoMode.active() && !title.contains("Demo")) title = "Demo: " + title;
        return new Event(ID + story.id(), Kind.NEWS, "", at, (timed ? EventTime.when(at, today) : EventTime.day(EventTime.dayOf(at), today)) + who, title,
                text, story.important(), "Nachricht öffnen");
    }

    @Override public void looked(Event event) {
        NewsDesk desk = news.get();
        if (desk != null) desk.board().story(event.id().substring(ID.length())).ifPresent(story -> german.wish(List.of(story.lead().title())));
    }

    @Override public void open(Event event, Instrument instrument, Listing listing) {
        opening.article(event.id().substring(ID.length()));
    }
}
