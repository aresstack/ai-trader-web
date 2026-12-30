package com.aresstack.aitrader.adapter.context;

import com.aresstack.aitrader.application.context.CompanyFactsPort;
import com.aresstack.aitrader.application.sources.SourceNeed;
import com.aresstack.aitrader.application.sources.SourceTrouble;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Finnhub's figures about one US company: the last quarterly results against the estimates, the analysts'
 * recommendations month by month and the next report date. Which of these the free access includes shows only
 * with a real key, so every part is asked on its own and a refused one is reported as missing.
 */
public final class FinnhubFacts implements CompanyFactsPort {
    private final ContextHttp.Transport transport;
    private final Supplier<Optional<String>> key;
    private final Clock clock;
    private final ObjectMapper json = new ObjectMapper();

    public FinnhubFacts(ContextHttp.Transport transport, Supplier<Optional<String>> key, Clock clock) {
        this.transport = transport;
        this.key = key;
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    @Override public String provider() {
        return FinnhubNews.PROVIDER;
    }

    @Override public String label() {
        return "Finnhub";
    }

    @Override public List<Part> facts(String symbol) {
        String token = key.get().filter(value -> !value.isBlank()).orElseThrow(() -> SourceTrouble.waiting(SourceNeed.Kind.KEY,
                "nicht eingerichtet: im KeePass fehlt der Eintrag „" + FinnhubNews.KEY_ENTRY + "“ mit dem Schlüssel als Passwort"));
        String ticker = ContextHttp.encode(symbol.strip().toUpperCase(Locale.ROOT));
        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        return List.of(
                part("Quartalsergebnisse gegen die Schätzungen", "/stock/earnings?symbol=" + ticker, token, this::surprises),
                part("Empfehlungen der Analysten", "/stock/recommendation?symbol=" + ticker, token, this::recommendations),
                part("Nächster Zahlentermin", "/calendar/earnings?symbol=" + ticker + "&from=" + today + "&to=" + today.plusDays(100), token, this::dates));
    }

    private Part part(String title, String path, String token, Function<JsonNode, List<String>> reader) {
        try {
            ContextHttp.Response response = ContextHttp.ask(transport,
                    ContextHttp.Request.get(URI.create(FinnhubNews.BASE + path), Map.of("X-Finnhub-Token", token.strip())), label());
            // A refused key concerns every part, so nothing more is asked with it.
            if (response.status() == 401) throw FinnhubNews.refused(401);
            if (response.status() != 200) {
                return new Part(title, List.of(), switch (response.status()) {
                    case 403 -> "gehört nicht zum gebuchten Tarif";
                    case 429 -> "zu viele Abfragen, später erneut";
                    default -> "Finnhub antwortet mit Status " + response.status();
                });
            }
            return new Part(title, reader.apply(json.readTree(response.body())), "");
        } catch (IOException unreadable) {
            return new Part(title, List.of(), "Antwort nicht lesbar");
        } catch (SourceTrouble refused) {
            throw refused;
        } catch (IllegalStateException failure) {
            return new Part(title, List.of(), failure.getMessage());
        }
    }

    private List<String> surprises(JsonNode list) {
        List<String> lines = new ArrayList<>();
        for (JsonNode node : list) {
            if (lines.size() == 4 || !node.path("actual").isNumber()) continue;
            String line = "Quartal bis " + node.path("period").asText("?") + ": Gewinn je Aktie "
                    + number(node.path("actual").asDouble());
            if (node.path("estimate").isNumber()) {
                line += ", geschätzt " + number(node.path("estimate").asDouble());
                if (node.path("surprisePercent").isNumber()) {
                    line += String.format(Locale.ROOT, ", Abweichung %+.1f %%", node.path("surprisePercent").asDouble());
                }
            }
            lines.add(line);
        }
        return lines;
    }

    private List<String> recommendations(JsonNode list) {
        List<String> lines = new ArrayList<>();
        for (JsonNode node : list) {
            if (lines.size() == 4) break;
            lines.add(node.path("period").asText("?") + ": stark kaufen " + node.path("strongBuy").asInt() + ", kaufen "
                    + node.path("buy").asInt() + ", halten " + node.path("hold").asInt() + ", verkaufen " + node.path("sell").asInt()
                    + ", stark verkaufen " + node.path("strongSell").asInt());
        }
        return lines;
    }

    private List<String> dates(JsonNode root) {
        List<String> lines = new ArrayList<>();
        for (JsonNode node : root.path("earningsCalendar")) {
            String hour = switch (node.path("hour").asText("")) {
                case "bmo" -> " vor Börsenbeginn";
                case "amc" -> " nach Börsenschluss";
                case "dmh" -> " während des Handels";
                default -> "";
            };
            lines.add(node.path("date").asText("?") + hour + (node.path("epsEstimate").isNumber()
                    ? ", geschätzter Gewinn je Aktie " + number(node.path("epsEstimate").asDouble()) : ""));
        }
        lines.sort(String::compareTo);
        return lines.size() > 2 ? lines.subList(0, 2) : lines;
    }

    private static String number(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }
}
