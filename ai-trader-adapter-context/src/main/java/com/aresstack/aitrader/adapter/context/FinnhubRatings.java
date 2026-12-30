package com.aresstack.aitrader.adapter.context;

import com.aresstack.aitrader.application.port.AnalystRatingsPort;
import com.aresstack.aitrader.domain.AnalystConsensus;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.InfoSection;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Supplier;

/**
 * How many analysts say buy, hold or sell about a US company, month by month, from Finnhub. No single houses and no
 * price targets: those the broker shows its customers.
 */
public final class FinnhubRatings implements AnalystRatingsPort {
    private final ContextHttp.Transport transport;
    private final Supplier<Optional<String>> key;
    private final BiFunction<String, String, Optional<String>> symbols;
    private final Clock clock;
    private final ObjectMapper json = new ObjectMapper();

    /** @param symbols the US ticker symbol of a security by its ISIN and name; empty unless it is certain */
    public FinnhubRatings(ContextHttp.Transport transport, Supplier<Optional<String>> key,
                          BiFunction<String, String, Optional<String>> symbols, Clock clock) {
        this.transport = transport;
        this.key = key;
        this.symbols = symbols;
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    @Override public String label() {
        return "Finnhub";
    }

    /** Empty without a key as well: the user has not set this source up, which is no failure of a single security. */
    @Override public Optional<AnalystOpinions> ratings(String isin, String name) {
        Optional<String> symbol = symbols.apply(isin, name);
        if (symbol.isEmpty()) return Optional.empty();
        Optional<String> token = key.get().filter(value -> !value.isBlank());
        if (token.isEmpty()) return Optional.empty();
        String ticker = symbol.get().strip().toUpperCase(Locale.ROOT);
        ContextHttp.Response response = ContextHttp.ask(transport, ContextHttp.Request.get(
                URI.create(FinnhubNews.BASE + "/stock/recommendation?symbol=" + ContextHttp.encode(ticker)),
                Map.of("X-Finnhub-Token", token.get().strip())), label());
        if (response.status() != 200) throw new IllegalStateException(FinnhubNews.refusal(response.status()));
        return parse(isin, ticker, response.body());
    }

    private Optional<AnalystOpinions> parse(String isin, String ticker, String body) {
        List<Month> months = new ArrayList<>();
        try {
            for (JsonNode node : json.readTree(body)) {
                Month month = new Month(date(node.path("period").asText("")), node.path("strongBuy").asInt(), node.path("buy").asInt(),
                        node.path("hold").asInt(), node.path("sell").asInt(), node.path("strongSell").asInt());
                if (month.period() != null && month.total() > 0) months.add(month);
            }
        } catch (IOException unreadable) {
            throw new IllegalStateException("Antwort von Finnhub ist nicht lesbar");
        }
        if (months.isEmpty()) return Optional.empty();
        months.sort(Comparator.comparing(Month::period).reversed());
        Month newest = months.get(0);
        AnalystConsensus consensus = new AnalystConsensus(newest.strongBuy() + newest.buy(), newest.hold(), newest.sell() + newest.strongSell(),
                newest.total(), null, null, null, "", newest.period(), false);
        InfoSection trend = new InfoSection("Empfehlungen je Monat", List.of("Monat", "stark kaufen", "kaufen", "halten", "verkaufen", "stark verkaufen"),
                months.stream().limit(6).map(Month::cells).toList());
        return Optional.of(new AnalystOpinions(isin, "", clock.instant(), label(), "https://finnhub.io", DataAvailability.AVAILABLE, false,
                consensus, List.of(), List.of(trend), null));
    }

    private static LocalDate date(String text) {
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException unknown) {
            return null;
        }
    }

    private record Month(LocalDate period, int strongBuy, int buy, int hold, int sell, int strongSell) {
        int total() {
            return strongBuy + buy + hold + sell + strongSell;
        }

        List<String> cells() {
            return List.of(String.format("%02d/%d", period.getMonthValue(), period.getYear()), String.valueOf(strongBuy), String.valueOf(buy),
                    String.valueOf(hold), String.valueOf(sell), String.valueOf(strongSell));
        }
    }
}
