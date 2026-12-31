package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.news.NewsMerger;
import com.aresstack.aitrader.application.news.PublicNews;
import com.aresstack.aitrader.application.subscriptions.NewsSubscription;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.news.NewsEntry;
import com.aresstack.aitrader.domain.news.NewsEvidence;
import com.aresstack.aitrader.domain.news.NewsKind;
import com.aresstack.aitrader.domain.news.NewsLink;
import com.aresstack.aitrader.domain.news.NewsTimePrecision;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * One report as the program keeps it: its title, the sentence a source adds, where it stands and when it came. The
 * text of an article is never part of it, because it belongs to its publisher.
 *
 * @param id          id of the row; the broker's own when the broker carried the report, so its text can be opened
 * @param teaser      what a source says beyond the title; empty when none does
 * @param language    ISO 639-1 code as the source states it; empty when it does not
 * @param time        when it was published, as exactly as {@code precision} says
 * @param seen        when this program saw it first
 * @param carriers    every place it was read at, the broker first
 * @param instruments ids of the securities the broker tagged it with
 * @param links       companies, sectors or markets the additional sources relate it to
 * @param countries   the broker's country tags as they came
 * @param categories  the categories the broker's site files it under, in its words, e.g. "Top News"; empty while unknown
 */
public record NewsReport(String id, String title, String teaser, String language, Instant time, NewsTimePrecision precision,
                         Instant seen, NewsKind kind, List<Carrier> carriers, List<String> instruments, List<NewsLink> links,
                         List<String> countries, List<String> categories) {
    /** So many characters has a short name, see {@link #code}. */
    private static final int CODE = 6, LETTERS = 26;

    /**
     * One place a report was read at.
     *
     * @param provider  id of the source, e.g. "comdirect"
     * @param item      its id at that source
     * @param publisher agency or publishing house as the source names it; may be empty
     * @param url       address at the publisher; empty when the source gives none
     */
    public record Carrier(String provider, String item, String publisher, String url) {
        public Carrier {
            provider = provider == null ? "" : provider;
            item = item == null ? "" : item;
            publisher = publisher == null ? "" : publisher.strip();
            url = url == null ? "" : url.strip();
        }
    }

    public NewsReport {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("Meldung ohne Kennung.");
        if (title == null || title.isBlank()) throw new IllegalArgumentException("Meldung ohne Titel.");
        if (time == null || seen == null) throw new IllegalArgumentException("Meldung ohne Zeit.");
        title = title.strip();
        teaser = teaser == null ? "" : teaser.strip();
        language = language == null ? "" : language.strip();
        precision = precision == null ? NewsTimePrecision.EXACT : precision;
        kind = kind == null ? NewsKind.NEWS : kind;
        carriers = carriers == null ? List.of() : List.copyOf(carriers);
        instruments = instruments == null ? List.of() : List.copyOf(instruments);
        links = links == null ? List.of() : List.copyOf(links);
        countries = countries == null ? List.of() : List.copyOf(countries);
        categories = categories == null ? List.of() : List.copyOf(categories);
    }

    /** A report no category is known of. */
    public NewsReport(String id, String title, String teaser, String language, Instant time, NewsTimePrecision precision, Instant seen, NewsKind kind,
                      List<Carrier> carriers, List<String> instruments, List<NewsLink> links, List<String> countries) {
        this(id, title, teaser, language, time, precision, seen, kind, carriers, instruments, links, countries, List.of());
    }

    /**
     * A headline of the broker's public pages.
     *
     * @param isin     the security whose page lists it; empty when it comes from a general list. The page names one of
     *                 several securities a report is tagged with, so this alone does not say what the report is about.
     * @param category the category whose list it stands in; empty for none
     */
    public static NewsReport of(PublicNews.Headline headline, String isin, String category, Instant now) {
        return new NewsReport(PublicNews.PROVIDER + ":" + headline.id(), headline.title(), "", "de", headline.time(), NewsTimePrecision.EXACT, now, NewsKind.NEWS,
                List.of(new Carrier(PublicNews.PROVIDER, headline.id(), "", headline.url())), List.of(),
                isin.isEmpty() ? List.of() : List.of(NewsLink.company(isin, true)), List.of(), category.isEmpty() ? List.of() : List.of(category));
    }

    /** The reports of one row of the merged list: the article itself and those bundled under it, each on its own. */
    public static List<NewsReport> of(NewsEntry entry, Instant now) {
        List<NewsReport> reports = new ArrayList<>();
        reports.add(single(entry, now));
        for (NewsEntry similar : entry.similar()) reports.addAll(of(similar, now));
        return reports;
    }

    private static NewsReport single(NewsEntry entry, Instant now) {
        List<Carrier> carriers = new ArrayList<>();
        String teaser = "";
        for (NewsEvidence evidence : entry.evidence()) {
            carriers.add(new Carrier(evidence.provider(), evidence.itemId(), evidence.publisher(), evidence.url()));
            if (evidence.teaser().length() > teaser.length()) teaser = evidence.teaser();
        }
        NewsHeadline row = entry.headline();
        return new NewsReport(entry.id(), row.headline(), teaser, entry.language(), row.time() == null ? now : row.time(), entry.precision(),
                entry.firstSeen() == null ? now : entry.firstSeen(), entry.kind(), carriers, row.instrumentIds(), entry.links(), row.countryIds());
    }

    /** A headline of the broker alone. */
    public static NewsReport of(NewsHeadline headline, Instant now) {
        return new NewsReport(headline.id(), headline.headline(), "", "", headline.time() == null ? now : headline.time(),
                headline.time() == null ? NewsTimePrecision.OBSERVED : NewsTimePrecision.EXACT, now, NewsKind.NEWS,
                List.of(new Carrier(NewsMerger.COMDIRECT, headline.id(), headline.source(), "")), headline.instrumentIds(), List.of(),
                headline.countryIds());
    }

    /** The same report read again: the newer title and time, everything that was known before, the first sight of it. */
    public NewsReport and(NewsReport later) {
        Map<String, Carrier> places = new LinkedHashMap<>();
        for (Carrier carrier : later.carriers) places.put(carrier.provider() + "|" + carrier.item(), carrier);
        for (Carrier carrier : carriers) places.putIfAbsent(carrier.provider() + "|" + carrier.item(), carrier);
        return new NewsReport(id, later.title, later.teaser.isEmpty() ? teaser : later.teaser,
                later.language.isEmpty() ? language : later.language, later.precision == NewsTimePrecision.OBSERVED ? time : later.time,
                later.precision, seen.isBefore(later.seen) ? seen : later.seen, later.kind, List.copyOf(places.values()),
                union(instruments, later.instruments), union(links, later.links), union(countries, later.countries), union(categories, later.categories));
    }

    /** The same report found at another place: all of this one stays, and what the other place knows beyond it is added. */
    public NewsReport also(NewsReport other) {
        NewsReport all = other.and(this);
        return new NewsReport(id, title, all.teaser, all.language, time, precision, all.seen, kind, all.carriers, all.instruments, all.links, all.countries,
                union(categories, other.categories));
    }

    /**
     * A short name for it, such as {@code k3j9x2}. A model passes that on without a slip; ids are long, and some of them are
     * made of addresses. A report always has the same one, also after a restart, because a conversation goes on then.
     */
    public String code() {
        long hash = 7;
        for (int i = 0; i < id.length(); i++) hash = hash * 1_000_003 + id.charAt(i);
        // A letter first, so that nobody takes it for a number.
        StringBuilder code = new StringBuilder().append((char) ('a' + Math.floorMod(hash, LETTERS)));
        long rest = Math.floorDiv(hash, (long) LETTERS);
        for (int i = 1; i < CODE; i++) {
            code.append(Character.forDigit((int) Math.floorMod(rest, (long) Character.MAX_RADIX), Character.MAX_RADIX));
            rest = Math.floorDiv(rest, (long) Character.MAX_RADIX);
        }
        return code.toString();
    }

    /** Whether it is known from the broker's public pages only. */
    public boolean fromPages() {
        return !carriers.isEmpty() && carriers.stream().allMatch(carrier -> carrier.provider().equals(PublicNews.PROVIDER));
    }

    /** The subscriptions it came through, each as {@link NewsSubscription#origin}, also those that were cancelled since. */
    public Set<String> orders() {
        Set<String> orders = new LinkedHashSet<>();
        for (Carrier carrier : carriers) if (NewsSubscription.isOrigin(carrier.provider())) orders.add(carrier.provider());
        return orders;
    }

    /** Whether nobody but subscriptions brought it, and none of them runs any more. */
    boolean cancelled(Set<String> running) {
        return !carriers.isEmpty() && carriers.stream().allMatch(carrier -> NewsSubscription.isOrigin(carrier.provider()) && !running.contains(carrier.provider()));
    }

    private static <T> List<T> union(List<T> one, List<T> other) {
        if (one.equals(other)) return one;
        Set<T> all = new LinkedHashSet<>(one);
        all.addAll(other);
        return List.copyOf(all);
    }

    /** The id its text is read with at the broker; empty when the broker did not carry it. */
    public Optional<String> atBroker() {
        return carriers.stream().filter(carrier -> carrier.provider().equals(NewsMerger.COMDIRECT)).map(Carrier::item)
                .filter(item -> !item.isBlank()).findFirst();
    }

    /**
     * Where a report can be read.
     *
     * @param publisher who published it there; empty when only the address is known
     * @param url       its address for the browser; empty when the source gives none
     */
    public record Place(String publisher, String url) {
    }

    /** Every place it was published at, each once. The broker's feed gives no address, but its public page has the same article. */
    public List<Place> places() {
        String page = carriers.stream().filter(carrier -> carrier.provider().equals(PublicNews.PROVIDER)).map(Carrier::url).findFirst().orElse("");
        boolean fed = atBroker().isPresent();
        Map<String, Place> places = new LinkedHashMap<>();
        for (Carrier carrier : carriers) {
            boolean feed = carrier.provider().equals(NewsMerger.COMDIRECT);
            if (fed && carrier.provider().equals(PublicNews.PROVIDER)) continue;
            Place place = new Place(carrier.publisher(), feed && carrier.url().isEmpty() ? page : carrier.url());
            places.merge(place.publisher().isEmpty() ? place.url() : place.publisher().toLowerCase(java.util.Locale.ROOT), place, (one, other) -> one.url().isEmpty() ? other : one);
        }
        return List.copyOf(places.values());
    }

    /** The first place with an address; empty when no source gives one. */
    public Optional<Place> page() {
        return places().stream().filter(place -> !place.url().isEmpty()).findFirst();
    }

    /** The first address it can be read at; empty when none is known. */
    public String url() {
        return page().map(Place::url).orElse("");
    }

    /** Who published it, as the first source says; empty when none says so. */
    public String publisher() {
        return carriers.stream().map(Carrier::publisher).filter(name -> !name.isEmpty()).findFirst().orElse("");
    }
}
