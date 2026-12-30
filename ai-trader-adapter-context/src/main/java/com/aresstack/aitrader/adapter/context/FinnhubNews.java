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
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Company and market news from Finnhub: headline, publisher, a short summary and the link, for North American
 * companies. The key travels in a header, never in the address.
 */
public final class FinnhubNews implements ExternalNewsPort {
    public static final String PROVIDER = "finnhub";
    public static final String KEY_ENTRY = "Finnhub";
    public static final String KEY_LOCATION = "https://finnhub.io";
    static final String BASE = "https://finnhub.io/api/v1";
    private static final int MAX_ITEMS = 60;

    private final ContextHttp.Transport transport;
    private final Supplier<Optional<String>> key;
    private final ObjectMapper json = new ObjectMapper();

    public FinnhubNews(ContextHttp.Transport transport, Supplier<Optional<String>> key) {
        this.transport = transport;
        this.key = key;
    }

    @Override public String provider() {
        return PROVIDER;
    }

    @Override public String label() {
        return "Finnhub";
    }

    @Override public String accessNote() {
        return "Abruf über die Schnittstelle von Finnhub mit eigenem Schlüssel";
    }

    @Override public List<ExternalNewsItem> marketNews(Instant now) {
        return parse(get(BASE + "/news?category=general"), now, "");
    }

    @Override public List<ExternalNewsItem> companyNews(String symbol, Instant now) {
        String ticker = symbol.strip().toUpperCase(Locale.ROOT);
        LocalDate to = LocalDate.ofInstant(now, ZoneOffset.UTC);
        return parse(get(BASE + "/company-news?symbol=" + ContextHttp.encode(ticker) + "&from=" + to.minusDays(7) + "&to=" + to), now, ticker);
    }

    private String get(String address) {
        String token = key.get().filter(value -> !value.isBlank()).orElseThrow(() -> new SwitchedOff(
                "nicht eingerichtet: im KeePass fehlt der Eintrag „" + KEY_ENTRY + "“ mit dem Schlüssel als Passwort"));
        ContextHttp.Response response = ContextHttp.ask(transport,
                ContextHttp.Request.get(URI.create(address), Map.of("X-Finnhub-Token", token.strip())), label());
        if (response.status() == 200) return response.body();
        throw refused(response.status());
    }

    static IllegalStateException refused(int status) {
        return switch (status) {
            case 401 -> SourceTrouble.refused(SourceNeed.Kind.KEY, "Finnhub lehnt den Schlüssel ab");
            case 403 -> new IllegalStateException("Finnhub: dieser Abruf gehört nicht zum gebuchten Tarif");
            case 429 -> new IllegalStateException("Finnhub meldet zu viele Abfragen");
            default -> new IllegalStateException("Finnhub antwortet mit Status " + status);
        };
    }

    List<ExternalNewsItem> parse(String body, Instant now, String ticker) {
        JsonNode list;
        try {
            list = json.readTree(body);
        } catch (IOException unreadable) {
            throw new IllegalStateException("Antwort von Finnhub ist nicht lesbar");
        }
        if (!list.isArray()) throw new IllegalStateException("Antwort von Finnhub hat ein unbekanntes Format");
        List<ExternalNewsItem> result = new ArrayList<>();
        for (JsonNode node : list) {
            if (result.size() == MAX_ITEMS) break;
            String title = node.path("headline").asText("");
            String url = node.path("url").asText("");
            if (title.isBlank() || url.isBlank()) continue;
            long seconds = node.path("datetime").asLong(0);
            String summary = node.path("summary").asText("").replaceAll("\\s+", " ").strip();
            if (summary.length() > 400) summary = summary.substring(0, 400) + " …";
            if (summary.equalsIgnoreCase(title.strip())) summary = "";
            result.add(new ExternalNewsItem(PROVIDER, NewsKind.NEWS, title, node.path("source").asText(""), "en", url,
                    seconds > 0 ? Instant.ofEpochSecond(seconds) : null, null, now,
                    List.of(ticker.isEmpty() ? NewsLink.market("US") : NewsLink.company(ticker, true)), summary));
        }
        return result;
    }

}
