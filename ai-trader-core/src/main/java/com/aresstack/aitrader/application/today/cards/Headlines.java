package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.briefing.NewsRanking;
import com.aresstack.aitrader.application.news.CombinedNews;
import com.aresstack.aitrader.application.today.Kept;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.news.NewsEntry;
import com.aresstack.aitrader.domain.news.NewsScope;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/** The headlines of the last days, read once for all cards of the page: the broker's and those of the additional sources. */
public final class Headlines {
    /** Over a weekend the news of Friday still count. */
    static final Duration BACK = Duration.ofDays(4);
    /** The marks agencies put in front of a headline; the page says the headline itself. */
    private static final Pattern MARKS = Pattern.compile("^(dpa-AFX( Überblick)?|dpa|EQS-[\\p{L}-]+|DGAP-[\\p{L}-]+|ROUNDUP( ?\\d+)?|UPDATE( ?\\d+)?|WDH( ?\\d+)?|KORREKTUR|"
            + "AKTIEN? IM FOKUS( ?\\d+)?|IRW-News|IRW-PRESS|PTA-[\\p{L}-]+|OTS|GNW-Adhoc|Presse|Kreise)\\s*[:/]\\s*", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private final Supplier<Instant> now;
    private final Kept<List<NewsEntry>> entries;

    /**
     * @param broker   the broker's feed
     * @param combined the feed together with the additional sources; may answer null
     */
    public Headlines(LiveNews broker, Supplier<CombinedNews> combined, Supplier<Instant> now, Executor worker, LongSupplier nanos) {
        Objects.requireNonNull(broker, "broker");
        this.now = Objects.requireNonNull(now, "now");
        entries = new Kept<>(worker, nanos, Duration.ofSeconds(90), Duration.ofSeconds(30), () -> read(broker, combined.get(), now.get().minus(BACK)));
    }

    private static List<NewsEntry> read(LiveNews broker, CombinedNews combined, Instant since) {
        List<NewsEntry> all = new ArrayList<>(combined == null ? List.of() : combined.load(broker, since, null).entries());
        if (all.isEmpty()) broker.load(since).forEach(headline -> all.add(entry(headline)));
        all.removeIf(entry -> entry.headline().time() == null || entry.headline().time().isBefore(since));
        all.sort(Comparator.comparing((NewsEntry entry) -> entry.headline().time()).reversed());
        return List.copyOf(all);
    }

    private static NewsEntry entry(NewsHeadline headline) {
        return new NewsEntry(headline, List.of(), List.of(), null, null, List.of(), "", null, null);
    }

    /** Newest first, none from the future; empty until the first answer is there. */
    public List<NewsEntry> recent() {
        Instant until = now.get();
        return entries.get().orElse(List.of()).stream().filter(entry -> !entry.headline().time().isAfter(until)).toList();
    }

    public boolean pending() {
        return entries.pending();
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
