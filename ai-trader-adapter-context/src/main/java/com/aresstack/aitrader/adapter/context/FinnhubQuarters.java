package com.aresstack.aitrader.adapter.context;

import com.aresstack.aitrader.application.company.QuarterResults;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * What analysts had expected of a US company's last quarters, from Finnhub; the free access gives the last four.
 * Finnhub names each quarter by its fiscal number and by a date that need not be the day the company's quarter
 * ended, so only the number is taken.
 */
public final class FinnhubQuarters {
    private final ContextHttp.Transport transport;
    private final Supplier<Optional<String>> key;
    private final ObjectMapper json = new ObjectMapper();

    public FinnhubQuarters(ContextHttp.Transport transport, Supplier<Optional<String>> key) {
        this.transport = transport;
        this.key = key;
    }

    /** Empty without a key or for an unknown symbol. */
    public List<QuarterResults.Expected> expected(String symbol) {
        Optional<String> token = key.get().filter(value -> !value.isBlank());
        if (token.isEmpty()) return List.of();
        ContextHttp.Response response = ContextHttp.ask(transport, ContextHttp.Request.get(
                URI.create(FinnhubNews.BASE + "/stock/earnings?symbol=" + ContextHttp.encode(symbol.strip().toUpperCase(Locale.ROOT))),
                Map.of("X-Finnhub-Token", token.get().strip())), "Finnhub");
        if (response.status() != 200) throw FinnhubNews.refused(response.status());
        List<QuarterResults.Expected> quarters = new ArrayList<>();
        try {
            for (JsonNode node : json.readTree(response.body())) {
                int year = node.path("year").asInt();
                int quarter = node.path("quarter").asInt();
                if (year < 1990 || quarter < 1 || quarter > 4) continue;
                quarters.add(new QuarterResults.Expected(year, quarter, number(node.path("estimate")), number(node.path("actual"))));
            }
        } catch (IOException unreadable) {
            throw new IllegalStateException("Antwort von Finnhub ist nicht lesbar");
        }
        return quarters;
    }

    private static BigDecimal number(JsonNode value) {
        return value.isNumber() ? value.decimalValue() : null;
    }
}
