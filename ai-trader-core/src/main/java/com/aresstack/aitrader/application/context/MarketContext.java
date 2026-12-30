package com.aresstack.aitrader.application.context;

import com.aresstack.aitrader.application.news.ExternalNewsPort;
import com.aresstack.aitrader.domain.context.RateQuote;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * What an advisor can look up about a US company and its surroundings without a window: headlines of the
 * connected news sources, the company's mandatory announcements, interest rates and, on request, one article.
 * Every provider sits behind a port, so one can be exchanged for another without the advisors noticing more
 * than a different name in the answer. An answer is kept for a while, so a talk that asks the same thing
 * several times costs a provider with a small daily allowance one request, not many.
 */
public final class MarketContext {
    /**
     * One entry of the source list an advisor can ask for.
     *
     * @param delivers what the source gives
     * @param terms    cost, limits and conditions as far as known
     * @param state    whether it is ready, read at the moment of asking; empty text means ready
     */
    public record Source(String id, String label, String delivers, String terms, Supplier<String> state) {
    }

    /** What one source answered: its items, or the reason it gave none. */
    public record Answer<T>(String provider, String label, List<T> items, String failure, Instant asOf) {
        public boolean failed() {
            return !failure.isEmpty();
        }
    }

    private record Kept(Object answer, Instant at) {
    }

    private final Supplier<List<ExternalNewsPort>> news;
    private final ExternalNewsPort filings;
    private final List<InterestRatesPort> rates;
    private final ArticleReader articles;
    private final List<Source> sources;
    private final Clock clock;
    private final Duration keepNews;
    private final Duration keepRates;
    private final Map<String, Kept> kept = new ConcurrentHashMap<>();
    private volatile List<CompanyFactsPort> facts = List.of();

    /** The providers of company figures beyond news; may be set once the context is built. */
    public MarketContext withFacts(List<CompanyFactsPort> providers) {
        facts = providers == null ? List.of() : List.copyOf(providers);
        return this;
    }

    /** Estimates, recommendations and report dates of one company, per provider. */
    public List<Answer<CompanyFactsPort.Part>> facts(String symbol) {
        String key = symbol == null ? "" : symbol.strip().toUpperCase(java.util.Locale.ROOT);
        List<Answer<CompanyFactsPort.Part>> result = new ArrayList<>();
        for (CompanyFactsPort source : facts) {
            result.add(ask("facts/" + source.provider() + "/" + key, source.provider(), source.label(), keepRates, now -> source.facts(key)));
        }
        return result;
    }

    /**
     * @param news    the news sources switched on at the moment of asking
     * @param filings the companies' own mandatory announcements; null when there is no such source
     */
    public MarketContext(Supplier<List<ExternalNewsPort>> news, ExternalNewsPort filings, List<InterestRatesPort> rates,
                         ArticleReader articles, List<Source> sources, Clock clock) {
        this(news, filings, rates, articles, sources, clock, Duration.ofMinutes(15), Duration.ofHours(1));
    }

    public MarketContext(Supplier<List<ExternalNewsPort>> news, ExternalNewsPort filings, List<InterestRatesPort> rates,
                         ArticleReader articles, List<Source> sources, Clock clock, Duration keepNews, Duration keepRates) {
        this.news = news == null ? List::of : news;
        this.filings = filings;
        this.rates = rates == null ? List.of() : List.copyOf(rates);
        this.articles = articles == null ? ArticleReader.unavailable("Kein Artikelleser eingerichtet.") : articles;
        this.sources = sources == null ? List.of() : List.copyOf(sources);
        this.clock = clock == null ? Clock.systemUTC() : clock;
        this.keepNews = keepNews;
        this.keepRates = keepRates;
    }

    public List<Source> sources() {
        return sources;
    }

    /**
     * Headlines of every switched-on source, each source on its own so a failing one hides nothing of the others.
     *
     * @param symbol US ticker symbol; empty for general market news
     */
    public List<Answer<ExternalNewsItem>> news(String symbol) {
        return news(symbol, provider -> true);
    }

    /**
     * The same from some of the sources only, so that a source with a small daily allowance is not
     * asked for a company nobody looks at.
     *
     * @param providers ids of the sources to ask, see {@link ExternalNewsPort#provider()}
     */
    public List<Answer<ExternalNewsItem>> news(String symbol, java.util.function.Predicate<String> providers) {
        String key = symbol == null ? "" : symbol.strip().toUpperCase(java.util.Locale.ROOT);
        List<Answer<ExternalNewsItem>> result = new ArrayList<>();
        for (ExternalNewsPort source : news.get()) {
            if (!providers.test(source.provider())) continue;
            result.add(ask("news/" + source.provider() + "/" + key, source.provider(), source.label(), keepNews,
                    now -> key.isEmpty() ? source.marketNews(now) : source.companyNews(key, now)));
        }
        return result;
    }

    /** The headlines of all sources in one list, newest first, the same article once. */
    public static List<ExternalNewsItem> merged(List<Answer<ExternalNewsItem>> answers) {
        Set<String> seen = new LinkedHashSet<>();
        List<ExternalNewsItem> all = new ArrayList<>();
        for (Answer<ExternalNewsItem> answer : answers) {
            for (ExternalNewsItem item : answer.items()) if (seen.add(item.canonicalUrl())) all.add(item);
        }
        all.sort(Comparator.comparing(MarketContext::time).reversed());
        return all;
    }

    private static Instant time(ExternalNewsItem item) {
        if (item.publishedAt() != null) return item.publishedAt();
        if (item.publishedDay() != null) return item.publishedDay().atStartOfDay(java.time.ZoneOffset.UTC).toInstant();
        return item.firstSeen();
    }

    /** The company's own mandatory announcements, newest first. */
    public Answer<ExternalNewsItem> filings(String symbol) {
        if (filings == null) return new Answer<>("", "Pflichtmeldungen", List.of(), "Keine Quelle für Pflichtmeldungen eingerichtet.", null);
        String key = symbol == null ? "" : symbol.strip().toUpperCase(java.util.Locale.ROOT);
        if (key.isEmpty()) return new Answer<>(filings.provider(), filings.label(), List.of(), "Pflichtmeldungen gibt es nur zu einem Unternehmen; nenne sein US-Symbol.", null);
        return ask("filings/" + key, filings.provider(), filings.label(), keepNews, now -> filings.companyNews(key, now));
    }

    /** The interest rates of every publisher; {@code days} published days per rate. */
    public List<Answer<RateQuote>> rates(int days) {
        int span = Math.max(1, Math.min(days, 60));
        List<Answer<RateQuote>> result = new ArrayList<>();
        for (InterestRatesPort source : rates) {
            result.add(ask("rates/" + source.provider() + "/" + span, source.provider(), source.label(), keepRates,
                    now -> source.recent(span)));
        }
        return result;
    }

    /** The notice a publisher of rates asks for; empty when it asks for none. */
    public String notice(String provider) {
        for (InterestRatesPort source : rates) if (source.provider().equals(provider)) return source.notice();
        return "";
    }

    /** One article at its publisher; never kept. */
    public ArticleReader.Article article(String url) {
        return articles.read(url);
    }

    private interface Load<T> {
        List<T> at(Instant now);
    }

    @SuppressWarnings("unchecked")
    private <T> Answer<T> ask(String key, String provider, String label, Duration keep, Load<T> load) {
        Instant now = clock.instant();
        Kept earlier = kept.get(key);
        if (earlier != null && earlier.at().plus(keep).isAfter(now)) return (Answer<T>) earlier.answer();
        Answer<T> answer;
        try {
            List<T> items = load.at(now);
            answer = new Answer<>(provider, label, items == null ? List.of() : List.copyOf(items), "", now);
        } catch (RuntimeException failure) {
            String reason = failure.getMessage() == null || failure.getMessage().isBlank() ? "nicht lesbar" : failure.getMessage();
            // A failure is kept too, but shortly: a source that refuses is not asked again with every sentence.
            Answer<T> failed = new Answer<>(provider, label, List.of(), reason, now);
            kept.put(key, new Kept(failed, now.minus(keep).plus(Duration.ofMinutes(2).compareTo(keep) < 0 ? Duration.ofMinutes(2) : keep)));
            return failed;
        }
        kept.put(key, new Kept(answer, now));
        return answer;
    }

    /** Forget what was kept, e.g. after the user changed the sources or a key. */
    public void readAgain() {
        kept.clear();
    }

    Map<String, Instant> keptKeys() {
        Map<String, Instant> result = new LinkedHashMap<>();
        kept.forEach((key, value) -> result.put(key, value.at()));
        return result;
    }
}
