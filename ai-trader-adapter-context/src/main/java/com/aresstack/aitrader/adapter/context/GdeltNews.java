package com.aresstack.aitrader.adapter.context;

import com.aresstack.aitrader.application.news.ExternalNewsPort;
import com.aresstack.aitrader.application.sources.NotCovered;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import com.aresstack.aitrader.domain.news.NewsKind;
import com.aresstack.aitrader.domain.news.NewsLink;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Headlines from the GDELT Project, which watches the world's news sites: free, without a key, reaching back
 * three months. GDELT knows no ticker symbols, so a company is searched by its name; that finds more than a
 * finance feed and also things that only share the name. It gives title, publisher and link, never the text.
 */
public final class GdeltNews implements ExternalNewsPort {
    public static final String PROVIDER = "gdelt";
    public static final String HOST = "api.gdeltproject.org";
    static final String ADDRESS = "https://" + HOST + "/api/v2/doc/doc";
    private static final DateTimeFormatter SEEN = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'");
    private static final Set<String> LEGAL = Set.of("inc", "inc.", "incorporated", "corp", "corp.", "corporation", "co", "co.",
            "company", "ltd", "ltd.", "limited", "plc", "holdings", "holding", "group", "sa", "nv", "ag", "se", "lp", "llc",
            "/de/", "/de", "/new/", "/md/", "/nv/", "the", "&");
    private static final Map<String, String> LANGUAGES = Map.of("english", "en", "german", "de", "french", "fr", "spanish", "es",
            "italian", "it", "portuguese", "pt", "dutch", "nl", "chinese", "zh", "japanese", "ja", "russian", "ru");

    private final ContextHttp.Transport transport;
    private final Function<String, Optional<String>> nameOf;
    private final ObjectMapper json = new ObjectMapper();

    /** @param nameOf the company name for a US ticker symbol; empty when unknown */
    public GdeltNews(ContextHttp.Transport transport, Function<String, Optional<String>> nameOf) {
        this.transport = transport;
        this.nameOf = nameOf;
    }

    @Override public String provider() {
        return PROVIDER;
    }

    @Override public String label() {
        return "GDELT";
    }

    @Override public String accessNote() {
        return "Abruf der offenen Artikelsuche des GDELT-Projekts, ohne Schlüssel; Unternehmen werden über ihren Namen gesucht";
    }

    /** One question every five seconds. */
    @Override public boolean scarce() {
        return true;
    }

    @Override public List<ExternalNewsItem> marketNews(Instant now) {
        return search("(\"stock market\" OR \"wall street\" OR \"federal reserve\" OR tariffs) sourcecountry:US sourcelang:english",
                "1d", now, "");
    }

    @Override public List<ExternalNewsItem> companyNews(String symbol, Instant now) {
        String ticker = symbol.strip().toUpperCase(Locale.ROOT);
        String name = nameOf.apply(ticker).map(GdeltNews::searchName).filter(value -> !value.isBlank())
                .orElseThrow(() -> new NotCovered("zu " + ticker + " ist kein Firmenname bekannt, nach dem GDELT suchen könnte"));
        return search("\"" + name + "\" (shares OR stock OR earnings OR investors) sourcelang:english", "3d", now, ticker);
    }

    private List<ExternalNewsItem> search(String query, String span, Instant now, String ticker) {
        URI address = URI.create(ADDRESS + "?query=" + ContextHttp.encode(query) + "&mode=artlist&format=json&maxrecords=50&sort=datedesc&timespan=" + span);
        ContextHttp.Response response = ContextHttp.ask(transport, ContextHttp.Request.get(address), label());
        if (response.status() == 429) throw new IllegalStateException("GDELT meldet zu viele Abfragen; es erlaubt eine alle fünf Sekunden");
        if (response.status() != 200) throw new IllegalStateException("GDELT antwortet mit Status " + response.status());
        return parse(response.body(), now, ticker);
    }

    List<ExternalNewsItem> parse(String body, Instant now, String ticker) {
        String text = body.strip();
        // GDELT answers a refused query with a plain sentence instead of JSON, and an empty search with "{}".
        if (!text.startsWith("{")) {
            String refusal = "GDELT meldet: " + (text.length() > 160 ? text.substring(0, 160) + " …" : text);
            // The question about the market is always the same and known to work; a company's name may be too short or too common.
            throw ticker.isEmpty() ? new IllegalStateException(refusal) : new NotCovered(refusal);
        }
        JsonNode articles;
        try {
            articles = json.readTree(text).path("articles");
        } catch (IOException unreadable) {
            throw new IllegalStateException("Antwort von GDELT ist nicht lesbar");
        }
        List<ExternalNewsItem> result = new ArrayList<>();
        for (JsonNode node : articles) {
            String title = node.path("title").asText("").replaceAll("\\s+", " ").strip();
            String url = node.path("url").asText("");
            if (title.isBlank() || !url.startsWith("http")) continue;
            String language = node.path("language").asText("").toLowerCase(Locale.ROOT);
            result.add(new ExternalNewsItem(PROVIDER, NewsKind.NEWS, title, node.path("domain").asText(""),
                    LANGUAGES.getOrDefault(language, ""), url, seen(node.path("seendate").asText("")), null, now,
                    // The name matched, not the company: the link to the symbol stays unconfirmed.
                    List.of(ticker.isEmpty() ? NewsLink.market("US") : NewsLink.company(ticker, false))));
        }
        return result;
    }

    /** "NVIDIA CORP" becomes "NVIDIA", "Apple Inc." becomes "Apple": the words a newspaper would use. */
    static String searchName(String title) {
        StringBuilder result = new StringBuilder();
        for (String word : title.replace(",", " ").replace("\"", " ").strip().split("\\s+")) {
            if (word.isEmpty() || LEGAL.contains(word.toLowerCase(Locale.ROOT))) continue;
            if (!result.isEmpty()) result.append(' ');
            result.append(word);
        }
        return result.toString();
    }

    private static Instant seen(String text) {
        try {
            return LocalDateTime.parse(text, SEEN).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException unreadable) {
            return null;
        }
    }
}
