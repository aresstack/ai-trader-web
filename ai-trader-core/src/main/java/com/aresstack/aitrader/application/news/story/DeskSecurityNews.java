package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.news.HeadlineLanguage;
import com.aresstack.aitrader.application.news.NewsMerger;
import com.aresstack.aitrader.application.news.SecurityNews;
import com.aresstack.aitrader.application.news.story.NewsDesk.Board;
import com.aresstack.aitrader.application.news.story.NewsDesk.Source;
import com.aresstack.aitrader.application.news.story.StoryFilter.Focus;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.news.NewsEntry;
import com.aresstack.aitrader.domain.news.NewsEvidence;
import com.aresstack.aitrader.domain.news.NewsLink;
import com.aresstack.aitrader.domain.news.NewsScope;
import com.aresstack.aitrader.domain.news.NewsTimePrecision;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * The news of a security as the {@link NewsDesk} has them: what the news window shows under "Dieser Wert" is what every
 * other part of the program is told as well.
 */
public final class DeskSecurityNews implements SecurityNews {
    /** How long somebody waits for the sources, for what a warrant follows, and for the disk. What comes later is there for the next question. */
    private static final Duration PATIENCE = Duration.ofSeconds(20), BEHIND = Duration.ofSeconds(8), STORED = Duration.ofSeconds(10);

    private final NewsDesk news;
    private final Supplier<ProductLinks> links;
    private final Function<Instrument, Focus> focus;

    /** @param focus what the news of a security are, for a warrant those of its underlying */
    public DeskSecurityNews(NewsDesk news, Supplier<ProductLinks> links, Function<Instrument, Focus> focus) {
        this.news = news;
        this.links = links;
        this.focus = focus;
    }

    @Override public List<NewsEntry> known(Instrument security, Instant since) {
        return security == null ? List.of() : entries(news.board().stories(), wanted(security), since);
    }

    @Override public Found read(Instrument security, Instant since, Effort effort) {
        if (security == null) return Found.nothing();
        links.get().await(security, BEHIND);
        Instrument subject = links.get().subject(security);
        await(CompletableFuture.allOf(news.firstReading(), news.about(subject, effort)), PATIENCE, null);
        Wanted wanted = wanted(security);
        LocalDate from = since.atZone(news.zone()).toLocalDate();
        List<NewsStory> older = List.of();
        if (from.isBefore(news.board().reach())) {
            // What the user looks at is on the board from then on; for a whole list of securities that would be too much.
            if (effort == Effort.FULL) await(news.reachBack(wanted.focus(), from), STORED, null);
            else older = await(news.past(wanted.focus(), "", from, null).thenApply(NewsDesk.Found::stories), STORED, List.of());
        }
        Board board = news.board();
        return new Found(entries(board.and(older), wanted, since), news.silent(subject, effort), reached(board));
    }

    @Override public Found latest(Instant since, Duration enough) {
        await(news.read(enough), PATIENCE, null);
        Board board = news.board();
        List<NewsEntry> found = new ArrayList<>();
        for (NewsStory story : board.stories()) {
            if (story.reports().getLast().time().isBefore(since)) continue;
            for (List<NewsReport> alike : wordings(story)) {
                NewsReport first = alike.getFirst();
                if (first.time().isBefore(since)) continue;
                Set<String> about = new TreeSet<>();
                for (NewsReport report : alike) {
                    about.addAll(report.instruments());
                    about.addAll(news.isins(report));
                }
                found.add(entry(first, first.time(), first.precision(), publisher(first), about, first.links(), alike));
            }
        }
        found.sort(Comparator.comparing((NewsEntry entry) -> entry.headline().time()).reversed());
        return new Found(found, board.sources().stream().filter(Source::failed).map(source -> source.name() + ": " + source.trouble()).toList(), reached(board));
    }

    @Override public Subscription onChange(Runnable changed) {
        return news.onChange(changed);
    }

    @Override public Subscription watch() {
        return news.watch();
    }

    private static boolean reached(Board board) {
        return board.sources().stream().anyMatch(source -> !source.off() && !source.failed());
    }

    /** The reports of a story, those that say the same together; the first of each and the first ones come first. */
    private static List<List<NewsReport>> wordings(NewsStory story) {
        List<List<NewsReport>> wordings = new ArrayList<>();
        for (NewsReport report : story.reports()) {
            wordings.stream().filter(alike -> NewsMerger.alike(alike.getFirst().title(), report.title())).findFirst()
                    .ifPresentOrElse(alike -> alike.add(report), () -> wordings.add(new ArrayList<>(List.of(report))));
        }
        return wordings;
    }

    // --- A story about a security ----------------------------------------------------------------------

    /** A security as its news are found, and every id and ISIN whoever asks may know it by. */
    private record Wanted(Focus focus, Set<String> ids) {
        private boolean tagged(NewsReport report) {
            return report.instruments().stream().anyMatch(ids::contains);
        }

        /** How sure it is that the story is about it. */
        private NewsLink link(NewsStory story) {
            if (!focus.relates(story)) return NewsLink.market(focus.country());
            List<NewsReport> tagged = story.reports().stream().filter(this::tagged).toList();
            // Without a tag the headline names it. A source that looked for its name may have found somebody else of that name.
            boolean certain = tagged.isEmpty() || tagged.stream().anyMatch(report -> report.links().stream().noneMatch(link -> link.scope() == NewsScope.COMPANY && !link.certain()));
            return NewsLink.company(focus.isin().isEmpty() ? focus.instrumentId() : focus.isin(), certain);
        }
    }

    private Wanted wanted(Instrument security) {
        Focus about = focus.apply(security);
        Instrument subject = links.get().subject(security);
        Set<String> ids = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        Stream.of(security.id(), security.isin(), subject.id(), subject.isin(), about.instrumentId(), about.isin()).filter(id -> id != null && !id.isBlank()).forEach(ids::add);
        return new Wanted(about, ids);
    }

    private static List<NewsEntry> entries(Collection<NewsStory> stories, Wanted wanted, Instant since) {
        return stories.stream().filter(story -> !story.reports().getLast().time().isBefore(since)).filter(wanted.focus()::holds).map(story -> entry(story, wanted)).toList();
    }

    private static NewsEntry entry(NewsStory story, Wanted wanted) {
        Set<String> about = new TreeSet<>(wanted.ids());
        about.addAll(story.instruments());
        about.addAll(story.companies());
        NewsReport lead = story.lead();
        String publisher = lead.publisher().isEmpty() ? story.publishers().stream().findFirst().orElse("") : lead.publisher();
        // A story is as old as its first report, whichever stands for it.
        NewsTimePrecision precision = story.reports().stream().anyMatch(report -> report.precision() == NewsTimePrecision.EXACT) ? NewsTimePrecision.EXACT
                : story.reports().getFirst().precision();
        return entry(lead, story.time(), precision, publisher, about, List.of(wanted.link(story)), story.reports());
    }

    /** @param reports those that belong together, the leading one among them */
    private static NewsEntry entry(NewsReport lead, Instant time, NewsTimePrecision precision, String publisher, Collection<String> about, List<NewsLink> links,
                                   List<NewsReport> reports) {
        List<NewsEntry> others = reports.stream().filter(report -> !report.id().equals(lead.id()))
                .map(report -> entry(report, report.time(), report.precision(), publisher(report), report.instruments(), report.links(), List.of())).toList();
        return new NewsEntry(new NewsHeadline(lead.id(), time, lead.title(), publisher, List.copyOf(about), lead.countries()), evidence(lead), others, lead.kind(), null, links,
                lead.language().isEmpty() ? HeadlineLanguage.of(lead.title()) : lead.language(), lead.seen(), precision);
    }

    private static List<NewsEvidence> evidence(NewsReport report) {
        // What the broker has can be read in the program, wherever else it was published.
        boolean inside = report.atBroker().isPresent();
        return report.carriers().stream().map(place -> new NewsEvidence(place.provider(), place.item(), place.publisher(), report.title(), inside ? "" : place.url(),
                report.precision() == NewsTimePrecision.EXACT ? report.time() : null, report.kind(), report.teaser())).toList();
    }

    /** The broker's public pages do not say who wrote a report. */
    private static String publisher(NewsReport report) {
        return report.publisher().isEmpty() && report.fromPages() ? NewsMerger.COMDIRECT : report.publisher();
    }

    private static <T> T await(CompletableFuture<T> answer, Duration patience, T otherwise) {
        try {
            return answer.get(patience.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return otherwise;
        } catch (ExecutionException | TimeoutException late) {
            return otherwise;
        }
    }
}
