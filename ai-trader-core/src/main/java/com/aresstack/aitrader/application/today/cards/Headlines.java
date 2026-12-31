package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.briefing.NewsRanking;
import com.aresstack.aitrader.application.news.HeadlineLanguage;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.news.story.NewsDesk;
import com.aresstack.aitrader.application.news.story.NewsReport;
import com.aresstack.aitrader.application.news.story.NewsStory;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.news.NewsEntry;
import com.aresstack.aitrader.domain.news.NewsLink;
import com.aresstack.aitrader.domain.news.NewsScope;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * The headlines of the last days for the cards of the page. They come from the one place all news of the program go
 * through ({@link NewsDesk}), so the page asks no source itself and has news without a login, too. A story stands for
 * all reports about it.
 */
public final class Headlines {
    /** Over a weekend the news of Friday still count. */
    static final Duration BACK = Duration.ofDays(4);
    /** The marks agencies put in front of a headline; the page says the headline itself. */
    private static final Pattern MARKS = Pattern.compile("^(dpa-AFX( Überblick)?|dpa|EQS-[\\p{L}-]+|DGAP-[\\p{L}-]+|ROUNDUP( ?\\d+)?|UPDATE( ?\\d+)?|WDH( ?\\d+)?|KORREKTUR|"
            + "AKTIEN? IM FOKUS( ?\\d+)?|IRW-News|IRW-PRESS|PTA-[\\p{L}-]+|OTS|GNW-Adhoc|Presse|Kreise)\\s*[:/]\\s*", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /**
     * What is known at one moment.
     *
     * @param entries one for each story, newest first
     * @param pending the first reading is not over yet
     */
    record News(List<NewsEntry> entries, boolean pending) {
        static final News NONE = new News(List.of(), false);
    }

    /** Where the headlines come from. */
    interface Source {
        News read();

        /** Reads more often until the answer is closed. */
        Subscription watch();
    }

    private final Source source;
    private final Supplier<Instant> now;

    Headlines(Source source, Supplier<Instant> now) {
        this.source = Objects.requireNonNull(source, "source");
        this.now = Objects.requireNonNull(now, "now");
    }

    /**
     * @param desk   empty while the program has no such service
     * @param german what foreign headlines say in German
     */
    public static Headlines of(Supplier<Optional<NewsDesk>> desk, Supplier<NewsInGerman> german, Supplier<Instant> now) {
        return new Headlines(new Source() {
            /** The desk makes a new picture with every change, so the same one gives the same headlines. */
            private NewsDesk.Board board;
            private News news = News.NONE;

            @Override public synchronized News read() {
                NewsDesk.Board newest = desk.get().map(NewsDesk::board).orElse(null);
                if (newest == board) return news;
                Instant since = now.get().minus(BACK);
                news = newest == null ? News.NONE : new News(newest.stories().stream().filter(story -> story.time().isAfter(since)).map(story -> entry(story, german.get())).toList(),
                        newest.loading());
                board = newest;
                return news;
            }

            @Override public Subscription watch() {
                return desk.get().map(NewsDesk::watch).orElse(() -> { });
            }
        }, now);
    }

    /** A story as one entry: its leading report with those of the others behind it, tagged with everything it concerns. */
    static NewsEntry entry(NewsStory story, NewsInGerman german) {
        NewsReport lead = story.lead();
        String title = german.shown(lead.title());
        boolean translated = !title.equals(lead.title());
        List<NewsEntry> others = story.reports().stream().filter(report -> !report.id().equals(lead.id()))
                .map(report -> entry(report, report.title(), language(report), "", List.of(), List.of(), List.of())).toList();
        return entry(lead, title, translated ? "de" : language(lead), story.publishers().stream().findFirst().orElse(""), others,
                story.companies().stream().map(isin -> NewsLink.company(isin, true)).toList(), List.copyOf(story.instruments()));
    }

    private static String language(NewsReport report) {
        return report.language().isEmpty() ? HeadlineLanguage.of(report.title()) : report.language();
    }

    private static NewsEntry entry(NewsReport report, String title, String language, String publisher, List<NewsEntry> others, List<NewsLink> links, List<String> instruments) {
        return new NewsEntry(new NewsHeadline(report.id(), report.time(), title, publisher, instruments, report.countries()), List.of(), others, report.kind(), null,
                links, language, report.seen(), report.precision());
    }

    /** Newest first, none from the future; empty until the first answer is there. */
    public List<NewsEntry> recent() {
        Instant until = now.get();
        return source.read().entries().stream().filter(entry -> !entry.headline().time().isAfter(until)).toList();
    }

    public boolean pending() {
        return source.read().pending();
    }

    /** While somebody looks at the headlines they are read more often. */
    Subscription watch() {
        return source.watch();
    }

    /** Whether an entry is about one company and no other. */
    static boolean single(NewsEntry entry) {
        long companies = entry.links().stream().filter(link -> link.scope() == NewsScope.COMPANY && link.certain()).map(NewsLink::key).distinct().count();
        return companies == 0 ? entry.headline().instrumentIds().size() == 1 : companies == 1;
    }

    /**
     * The headlines about a security, by the ids the sources name for it. All of them then carry the broker's id of
     * the security, whatever their source calls it.
     */
    static List<NewsEntry> about(List<NewsEntry> entries, OwnValues.Own own) {
        Set<String> keys = own.keys();
        String id = own.instrument().id();
        List<NewsEntry> result = new ArrayList<>();
        for (NewsEntry entry : entries) {
            if (entry.headline().mentions(id)) result.add(entry);
            else if (keys.stream().anyMatch(entry.headline()::mentions) || entry.links().stream()
                    .filter(link -> link.scope() == NewsScope.COMPANY && link.certain()).anyMatch(link -> keys.stream().anyMatch(link.key()::equalsIgnoreCase))) {
                result.add(tagged(entry, id));
            }
        }
        return result;
    }

    private static NewsEntry tagged(NewsEntry entry, String id) {
        NewsHeadline headline = entry.headline();
        List<String> ids = new ArrayList<>(headline.instrumentIds());
        ids.add(id);
        return new NewsEntry(new NewsHeadline(headline.id(), headline.time(), headline.headline(), headline.source(), ids, headline.countryIds()),
                entry.evidence(), entry.similar(), entry.kind(), entry.exclusivity(), entry.links(), entry.language(), entry.firstSeen(), entry.precision());
    }

    /** What the user can read without a dictionary: German headlines, by the source's word or by theirs. */
    static boolean german(NewsEntry entry) {
        return entry.language().isBlank() ? NewsRanking.german(entry.headline().headline()) : entry.language().toLowerCase(java.util.Locale.ROOT).startsWith("de");
    }

    /** The headline without the marks of its agency: "ROUNDUP 2/Aktien Frankfurt: …" becomes "Aktien Frankfurt: …". */
    public static String clean(String headline) {
        String text = headline == null ? "" : headline.strip().replaceAll("\\s+", " ");
        while (true) {
            var mark = MARKS.matcher(text);
            if (!mark.find() || mark.end() >= text.length()) return text;
            text = text.substring(mark.end());
        }
    }
}
