package com.aresstack.aitrader.application.news;

import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import com.aresstack.aitrader.domain.news.NewsComparison;
import com.aresstack.aitrader.domain.news.NewsEntry;
import com.aresstack.aitrader.domain.news.NewsEvidence;
import com.aresstack.aitrader.domain.news.NewsExclusivity;
import com.aresstack.aitrader.domain.news.NewsKind;
import com.aresstack.aitrader.domain.news.NewsLink;
import com.aresstack.aitrader.domain.news.NewsTimePrecision;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Combines the comdirect headlines with the items of one additional source.
 *
 * <ol>
 *   <li>Items with the same article address (tracking parameters removed) are one article.</li>
 *   <li>Items with the same title and a publication time within {@link #agencyWindow} are the same
 *       agency report: one entry that keeps every source.</li>
 *   <li>Reports of different publishers with similar titles within {@link #storyWindow} are bundled
 *       under the earliest one; each keeps its sources. Reports of the same publisher are never
 *       bundled, so updates stay visible.</li>
 *   <li>An article only the additional source carried counts as additional only when the comdirect
 *       feed was loaded and covers that time; otherwise it is marked as not comparable.</li>
 * </ol>
 * The comparison works on titles and addresses. comdirect mostly carries German agency reports, so
 * an English article about the same event is additional in this sense.
 */
public final class NewsMerger {
    public static final String COMDIRECT = "comdirect";
    /** Where a day begins that a source states without a time: the ones that do are American. */
    public static final ZoneId DAYS = ZoneId.of("America/New_York");
    /** Two headlines with so many words in common say the same. */
    private static final double SAME = 0.6;
    private static final Set<String> STOP_WORDS = Set.of("the", "a", "an", "of", "to", "in", "on", "for", "and", "or",
            "as", "at", "by", "with", "from", "is", "are", "its", "after", "der", "die", "das", "und", "im",
            "auf", "mit", "von", "zu", "für", "nach", "ein", "eine", "update", "roundup");

    private final Duration agencyWindow;
    private final Duration storyWindow;
    private final double similarity;
    private final ZoneId sourceZone;

    /** Two hours for the same agency report, twelve hours and 60 % common words for a bundled story. */
    public NewsMerger() {
        this(Duration.ofHours(2), Duration.ofHours(12), SAME, DAYS);
    }

    /**
     * @param sourceZone zone in which the additional source states a publication day without time
     */
    public NewsMerger(Duration agencyWindow, Duration storyWindow, double similarity, ZoneId sourceZone) {
        this.agencyWindow = agencyWindow;
        this.storyWindow = storyWindow;
        this.similarity = similarity;
        this.sourceZone = sourceZone;
    }

    /** Input of one additional source. */
    public record External(String provider, String label, List<ExternalNewsItem> items, NewsSourceState state) {
        public External {
            items = items == null ? List.of() : List.copyOf(items);
        }
    }

    /** Result: the combined list, newest first, and the trial-run figures. */
    public record Result(List<NewsEntry> entries, NewsComparison comparison) {
        public Result {
            entries = List.copyOf(entries);
        }
    }

    public Result merge(List<NewsHeadline> comdirect, NewsSourceState comdirectState, External external) {
        List<NewsHeadline> headlines = comdirect == null ? List.of() : comdirect;
        List<Article> articles = new ArrayList<>();
        int comdirectDuplicates = 0;
        Set<String> seenIds = new HashSet<>();
        for (NewsHeadline headline : headlines) {
            // comdirect headlines stay as delivered, so updates remain visible; only a repeated id is dropped.
            if (!seenIds.add(headline.id())) {
                comdirectDuplicates++;
                continue;
            }
            Article article = new Article(headline.headline(), headline.time(), null);
            article.add(headline);
            articles.add(article);
        }
        Map<String, Article> byUrl = new LinkedHashMap<>();
        int externalDuplicates = 0;
        for (ExternalNewsItem item : external.items()) {
            Article match = byUrl.get(item.canonicalUrl());
            if (match == null) match = sameReport(articles, item.title(), item.publishedAt(), item.publishedDay());
            if (match == null) articles.add(match = new Article(item.title(), item.publishedAt(), item.publishedDay()));
            else externalDuplicates++;
            match.add(item);
            byUrl.put(item.canonicalUrl(), match);
        }

        Instant oldest = headlines.stream().map(NewsHeadline::time).min(Comparator.naturalOrder()).orElse(null);
        String incomplete = incompleteReason(comdirectState, headlines, external);
        List<NewsEntry> single = new ArrayList<>();
        for (Article article : articles) {
            single.add(article.entry(exclusivity(article, incomplete.isEmpty(), oldest)));
        }
        List<NewsEntry> entries = bundle(single);
        entries.sort(Comparator.comparing((NewsEntry entry) -> entry.headline().time()).reversed());

        int additional = count(entries, NewsExclusivity.ADDITIONAL);
        int unverified = count(entries, NewsExclusivity.UNVERIFIED);
        int comdirectOnly = incomplete.isEmpty() && external.state().ok() ? count(entries, NewsExclusivity.COMDIRECT_ONLY) : 0;
        Instant newestExternal = external.items().stream().map(ExternalNewsItem::publishedAt)
                .filter(java.util.Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);
        NewsComparison comparison = new NewsComparison(List.of(
                new NewsComparison.SourceLine(COMDIRECT, "comdirect", headlines.size(), comdirectDuplicates,
                        comdirectOnly, 0, comdirectState.ok() ? "" : failure(comdirectState)),
                new NewsComparison.SourceLine(external.provider(), external.label(), external.items().size(),
                        externalDuplicates, additional, unverified, external.state().ok() ? "" : failure(external.state()))),
                incomplete.isEmpty(), incomplete, incomplete.isEmpty() ? oldest : null,
                incomplete.isEmpty() ? newestExternal : null);
        return new Result(entries, comparison);
    }

    private static String failure(NewsSourceState state) {
        return switch (state.status()) {
            case STALE -> "letzter gültiger Stand" + (state.message().isBlank() ? "" : " (" + state.message() + ")");
            case FAILED -> state.message().isBlank() ? "nicht geladen" : state.message();
            case OFF -> state.message().isBlank() ? "nicht abgefragt" : state.message();
            case OK -> "";
        };
    }

    /** Empty when the additional source can be compared against the comdirect feed. */
    private static String incompleteReason(NewsSourceState comdirect, List<NewsHeadline> headlines, External external) {
        if (!comdirect.ok()) return "comdirect-Nachrichten nicht geladen";
        if (headlines.isEmpty()) return "comdirect lieferte keine Meldungen";
        if (external.state().status() == NewsSourceState.Status.FAILED
                || external.state().status() == NewsSourceState.Status.OFF) {
            return external.label() + " nicht geladen";
        }
        return "";
    }

    private static NewsExclusivity exclusivity(Article article, boolean comparable, Instant comdirectOldest) {
        if (article.comdirect != null) return article.external > 0 ? NewsExclusivity.SHARED : NewsExclusivity.COMDIRECT_ONLY;
        if (!comparable || article.time == null || comdirectOldest == null) return NewsExclusivity.UNVERIFIED;
        // comdirect delivers one snapshot: nothing older than its oldest headline can be compared.
        return article.time.isBefore(comdirectOldest) ? NewsExclusivity.UNVERIFIED : NewsExclusivity.ADDITIONAL;
    }

    private Article sameReport(List<Article> articles, String title, Instant time, LocalDate day) {
        String key = normalized(title);
        if (key.isEmpty()) return null;
        for (Article article : articles) {
            if (!article.key.equals(key)) continue;
            if (time != null && article.time != null) {
                if (Duration.between(time, article.time).abs().compareTo(agencyWindow) <= 0) return article;
            } else {
                LocalDate left = day != null ? day : time == null ? null : time.atZone(sourceZone).toLocalDate();
                LocalDate right = article.day != null ? article.day
                        : article.time == null ? null : article.time.atZone(sourceZone).toLocalDate();
                if (left != null && left.equals(right)) return article;
            }
        }
        return null;
    }

    /** Bundle similar reports of different publishers under the earliest one. */
    private List<NewsEntry> bundle(List<NewsEntry> entries) {
        List<NewsEntry> ordered = new ArrayList<>(entries);
        ordered.sort(Comparator.comparing(entry -> entry.headline().time()));
        List<NewsEntry> leads = new ArrayList<>();
        List<List<NewsEntry>> members = new ArrayList<>();
        List<Set<String>> words = new ArrayList<>();
        for (NewsEntry entry : ordered) {
            Set<String> tokens = tokens(entry.headline().headline());
            int target = -1;
            for (int index = 0; index < leads.size() && target < 0; index++) {
                NewsEntry lead = leads.get(index);
                if (Duration.between(lead.headline().time(), entry.headline().time()).compareTo(storyWindow) > 0) continue;
                if (jaccard(tokens, words.get(index)) < similarity) continue;
                List<NewsEntry> group = new ArrayList<>(members.get(index));
                group.add(lead);
                if (group.stream().noneMatch(other -> samePublisher(other, entry))) target = index;
            }
            if (target < 0) {
                leads.add(entry);
                members.add(new ArrayList<>());
                words.add(tokens);
            } else {
                members.get(target).add(entry);
            }
        }
        List<NewsEntry> result = new ArrayList<>();
        for (int index = 0; index < leads.size(); index++) {
            NewsEntry lead = leads.get(index);
            List<NewsEntry> bundled = members.get(index);
            NewsExclusivity value = lead.exclusivity();
            // A story comdirect also reports is not additional, whichever publisher leads the bundle.
            if (value == NewsExclusivity.ADDITIONAL
                    && bundled.stream().anyMatch(other -> other.carriedBy(COMDIRECT))) value = NewsExclusivity.SHARED;
            result.add(lead.with(value, bundled));
        }
        return result;
    }

    private static boolean samePublisher(NewsEntry left, NewsEntry right) {
        Set<String> publishers = new HashSet<>();
        for (NewsEvidence evidence : left.evidence()) publishers.add(evidence.publisher().toLowerCase(Locale.ROOT));
        return right.evidence().stream().anyMatch(evidence -> publishers.contains(evidence.publisher().toLowerCase(Locale.ROOT)));
    }

    private static int count(List<NewsEntry> entries, NewsExclusivity value) {
        return (int) entries.stream().filter(entry -> entry.exclusivity() == value).count();
    }

    static String normalized(String title) {
        return title == null ? "" : title.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{Nd}]+", " ").strip();
    }

    private static Set<String> tokens(String title) {
        Set<String> result = new LinkedHashSet<>();
        for (String word : normalized(title).split(" ")) {
            if (word.length() > 1 && !STOP_WORDS.contains(word)) result.add(word);
        }
        return result;
    }

    private static double jaccard(Set<String> left, Set<String> right) {
        if (left.size() < 3 || right.size() < 3) return 0;
        Set<String> common = new HashSet<>(left);
        common.retainAll(right);
        Set<String> all = new HashSet<>(left);
        all.addAll(right);
        return (double) common.size() / all.size();
    }

    /** Whether two headlines say the same in nearly the same words, e.g. that of an agency and that of a paper which took it over. */
    public static boolean alike(String one, String other) {
        return normalized(one).equals(normalized(other)) || jaccard(tokens(one), tokens(other)) >= SAME;
    }

    /**
     * Every id an article may have had: it changes when a source that knows it better has it as well, e.g. once the broker
     * lists what was found elsewhere. Those of the similar reports count, too; the id it has now comes first.
     */
    public static Set<String> ids(NewsEntry entry) {
        Set<String> ids = new LinkedHashSet<>(List.of(entry.id()));
        for (NewsEvidence place : entry.evidence()) {
            if (place.itemId().isBlank()) continue;
            ids.add(switch (place.provider()) {
                case COMDIRECT -> place.itemId();
                case PublicNews.PROVIDER -> PublicNews.PROVIDER + ":" + place.itemId();
                default -> externalId(place.itemId());
            });
        }
        entry.similar().forEach(other -> ids.addAll(ids(other)));
        return ids;
    }

    static String externalId(String canonicalUrl) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(canonicalUrl.getBytes(StandardCharsets.UTF_8));
            return "ext:" + HexFormat.of().formatHex(hash, 0, 10);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /** One article while sources are collected. */
    private final class Article {
        private final String key;
        private final List<NewsEvidence> evidence = new ArrayList<>();
        private final Set<NewsLink> links = new LinkedHashSet<>();
        private final Set<String> instrumentIds = new LinkedHashSet<>();
        private NewsHeadline comdirect;
        private ExternalNewsItem first;
        private Instant time;
        private LocalDate day;
        private int external;

        Article(String title, Instant time, LocalDate day) {
            this.key = normalized(title);
            this.time = time;
            this.day = day;
        }

        void add(NewsHeadline headline) {
            comdirect = headline;
            instrumentIds.addAll(headline.instrumentIds());
            evidence.add(new NewsEvidence(COMDIRECT, headline.id(), headline.source(), headline.headline(), "",
                    headline.time(), NewsKind.NEWS));
        }

        void add(ExternalNewsItem item) {
            links.addAll(item.links());
            if (time == null && item.publishedAt() != null) time = item.publishedAt();
            if (day == null) day = item.publishedDay();
            boolean known = evidence.stream().anyMatch(other -> other.provider().equals(item.provider())
                    && other.itemId().equals(item.canonicalUrl()));
            if (first == null) first = item;
            else if (item.firstSeen().isBefore(first.firstSeen())) first = first.withFirstSeen(item.firstSeen());
            external++;
            if (known) return;
            evidence.add(new NewsEvidence(item.provider(), item.canonicalUrl(), item.publisher(), item.title(), item.url(),
                    item.publishedAt(), item.kind(), item.summary()));
        }

        NewsEntry entry(NewsExclusivity exclusivity) {
            List<NewsLink> merged = mergedLinks();
            if (comdirect != null) {
                NewsHeadline row = new NewsHeadline(comdirect.id(), comdirect.time(), comdirect.headline(),
                        comdirect.source(), List.copyOf(instrumentIds), comdirect.countryIds());
                return new NewsEntry(row, evidence, List.of(), first == null ? NewsKind.NEWS : first.kind(), exclusivity,
                        merged, first == null ? "" : first.language(), first == null ? null : first.firstSeen(),
                        NewsTimePrecision.EXACT);
            }
            NewsTimePrecision precision = time != null ? NewsTimePrecision.EXACT
                    : day != null ? NewsTimePrecision.DAY : NewsTimePrecision.OBSERVED;
            // Without a stated time the row is ordered by its day, or by the first observation; the
            // precision tells the view not to show a made-up time of day.
            Instant order = time != null ? time : day != null ? orderOf(day, first.firstSeen()) : first.firstSeen();
            NewsHeadline row = new NewsHeadline(externalId(first.canonicalUrl()), order, first.title(),
                    first.publisher(), List.of(), List.of());
            return new NewsEntry(row, evidence, List.of(), first.kind(), exclusivity, merged, first.language(),
                    first.firstSeen(), precision);
        }

        private Instant orderOf(LocalDate day, Instant firstSeen) {
            boolean sameDay = firstSeen.atZone(sourceZone).toLocalDate().equals(day);
            return sameDay ? firstSeen : day.atStartOfDay(sourceZone).toInstant();
        }

        /** One link per scope and key; certain wins when two listings disagree. */
        private List<NewsLink> mergedLinks() {
            Map<String, NewsLink> result = new LinkedHashMap<>();
            for (NewsLink link : links) {
                result.merge(link.scope() + "|" + link.key().toUpperCase(Locale.ROOT), link,
                        (left, right) -> left.certain() ? left : right);
            }
            return List.copyOf(result.values());
        }
    }
}
