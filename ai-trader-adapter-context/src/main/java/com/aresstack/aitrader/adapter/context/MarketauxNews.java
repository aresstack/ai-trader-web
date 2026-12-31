package com.aresstack.aitrader.adapter.context;

import com.aresstack.aitrader.application.news.ExternalNewsPort;
import com.aresstack.aitrader.application.sources.SourceNeed;
import com.aresstack.aitrader.application.sources.SourceTrouble;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import com.aresstack.aitrader.domain.news.NewsKind;
import com.aresstack.aitrader.domain.news.NewsLink;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Financial news from Marketaux: articles the provider has already related to companies, with the tone it
 * measured for each company in the article. The free plan allows 25 requests a day with three articles each,
 * so every listing is asked rarely and the requests of a day are counted; a paid plan only changes the two
 * numbers handed to the constructor.
 */
public final class MarketauxNews implements ExternalNewsPort {
    public static final String PROVIDER = "marketaux";
    public static final String KEY_ENTRY = "Marketaux";
    public static final String KEY_LOCATION = "https://www.marketaux.com";
    static final String ADDRESS = "https://api.marketaux.com/v1/news/all";
    private static final DateTimeFormatter AFTER = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm").withZone(ZoneOffset.UTC);

    private record Kept(List<ExternalNewsItem> items, Instant at) {
    }

    private final ContextHttp.Transport transport;
    private final Supplier<Optional<String>> key;
    private final DailyBudget budget;
    private final Duration marketEvery;
    private final Duration companyEvery;
    private final ObjectMapper json = new ObjectMapper();
    private final Map<String, Kept> kept = new ConcurrentHashMap<>();

    /** The free plan: general news every three hours at most, one company every six. */
    public MarketauxNews(ContextHttp.Transport transport, Supplier<Optional<String>> key, DailyBudget budget) {
        this(transport, key, budget, Duration.ofHours(3), Duration.ofHours(6));
    }

    public MarketauxNews(ContextHttp.Transport transport, Supplier<Optional<String>> key, DailyBudget budget,
                         Duration marketEvery, Duration companyEvery) {
        this.transport = transport;
        this.key = key;
        this.budget = budget;
        this.marketEvery = marketEvery;
        this.companyEvery = companyEvery;
    }

    @Override public String provider() {
        return PROVIDER;
    }

    @Override public String label() {
        return "Marketaux";
    }

    @Override public String accessNote() {
        return "Abruf über die Schnittstelle von Marketaux mit eigenem Schlüssel; heute noch " + budget.left() + " von "
                + budget.perDay() + " Abfragen frei";
    }

    @Override public boolean scarce() {
        return true;
    }

    @Override public List<ExternalNewsItem> marketNews(Instant now) {
        return listing("market", marketEvery, now,
                "countries=us&language=en&must_have_entities=true&published_after=" + ContextHttp.encode(AFTER.format(now.minus(Duration.ofDays(2)))), "");
    }

    @Override public List<ExternalNewsItem> companyNews(String symbol, Instant now) {
        String ticker = symbol.strip().toUpperCase(Locale.ROOT);
        return listing("company/" + ticker, companyEvery, now,
                "symbols=" + ContextHttp.encode(ticker) + "&filter_entities=true&language=en&published_after="
                        + ContextHttp.encode(AFTER.format(now.minus(Duration.ofDays(7)))), ticker);
    }

    /**
     * One caller at a time: the news window and an advisor may ask for the same list together, and the second
     * one has to find what the first one fetched instead of spending a request of the day's few.
     */
    private synchronized List<ExternalNewsItem> listing(String name, Duration every, Instant now, String query, String ticker) {
        String token = key.get().filter(value -> !value.isBlank()).orElseThrow(() -> new SwitchedOff(
                "nicht eingerichtet: im KeePass fehlt der Eintrag „" + KEY_ENTRY + "“ mit dem Schlüssel als Passwort"));
        Kept earlier = kept.get(name);
        if (earlier != null && earlier.at().plus(every).isAfter(now)) return earlier.items();
        if (!budget.take()) {
            if (earlier != null) return earlier.items();
            throw new IllegalStateException("Tageskontingent von " + budget.perDay() + " Abfragen ist verbraucht");
        }
        ContextHttp.Response response = ContextHttp.ask(transport,
                ContextHttp.Request.get(URI.create(ADDRESS + "?" + query + "&api_token=" + ContextHttp.encode(token.strip()))), label());
        if (response.status() != 200) {
            if (response.status() == 402) budget.spent();
            throw response.status() == 401 ? SourceTrouble.refused(SourceNeed.Kind.KEY, refusal(response)) : new IllegalStateException(refusal(response));
        }
        List<ExternalNewsItem> items = parse(response.body(), now, ticker);
        kept.put(name, new Kept(items, now));
        return items;
    }

    private String refusal(ContextHttp.Response response) {
        String code = "";
        try {
            code = json.readTree(response.body()).path("error").path("code").asText("");
        } catch (IOException | RuntimeException unreadable) {
            // The status alone has to do.
        }
        return switch (response.status()) {
            case 401 -> "Marketaux lehnt den Schlüssel ab";
            case 402 -> "Marketaux meldet: Tageskontingent verbraucht";
            case 403 -> "Marketaux: dieser Abruf gehört nicht zum gebuchten Tarif";
            case 429 -> "Marketaux meldet zu viele Abfragen in der letzten Minute";
            default -> "Marketaux antwortet mit Status " + response.status() + (code.isEmpty() ? "" : " (" + code + ")");
        };
    }

    List<ExternalNewsItem> parse(String body, Instant now, String ticker) {
        JsonNode data;
        try {
            data = json.readTree(body).path("data");
        } catch (IOException unreadable) {
            throw new IllegalStateException("Antwort von Marketaux ist nicht lesbar");
        }
        if (!data.isArray()) throw new IllegalStateException("Antwort von Marketaux hat ein unbekanntes Format");
        List<ExternalNewsItem> result = new ArrayList<>();
        for (JsonNode node : data) {
            String title = node.path("title").asText("");
            String url = node.path("url").asText("");
            if (title.isBlank() || url.isBlank()) continue;
            List<NewsLink> links = new ArrayList<>();
            StringBuilder tone = new StringBuilder();
            for (JsonNode entity : node.path("entities")) {
                String symbol = entity.path("symbol").asText("");
                if (symbol.isBlank() || !"equity".equalsIgnoreCase(entity.path("type").asText("equity"))) continue;
                // The provider matched the company itself; a foreign listing carries a suffix such as ".DE".
                if (!symbol.contains(".") || symbol.equalsIgnoreCase(ticker)) links.add(NewsLink.company(symbol, true));
                if (entity.path("sentiment_score").isNumber()) {
                    tone.append(tone.length() == 0 ? "Stimmung laut Marketaux (-1 bis +1): " : ", ").append(symbol).append(' ')
                            .append(String.format(Locale.ROOT, "%+.2f", entity.path("sentiment_score").asDouble()));
                }
            }
            // The general list is asked for US exchanges: it is the news of the US market whatever companies it names.
            if (ticker.isEmpty()) links.add(NewsLink.market("US"));
            else if (links.isEmpty()) links.add(NewsLink.company(ticker, true));
            String excerpt = node.path("snippet").asText("").isBlank() ? node.path("description").asText("") : node.path("snippet").asText("");
            excerpt = excerpt.replaceAll("\\s+", " ").strip();
            if (excerpt.length() > 400) excerpt = excerpt.substring(0, 400) + " …";
            String summary = excerpt.isEmpty() ? tone.toString() : tone.length() == 0 ? excerpt : excerpt + " | " + tone;
            result.add(new ExternalNewsItem(PROVIDER, NewsKind.NEWS, title, node.path("source").asText(""),
                    node.path("language").asText(""), url, instant(node.path("published_at").asText("")), null, now, links, summary));
        }
        return result;
    }

    private static Instant instant(String text) {
        try {
            return Instant.parse(text);
        } catch (DateTimeParseException unreadable) {
            return null;
        }
    }
}
