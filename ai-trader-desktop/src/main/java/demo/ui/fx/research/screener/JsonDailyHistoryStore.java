package demo.ui.fx.research.screener;

import com.aresstack.aitrader.application.research.history.CachedDailyHistory;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import demo.ui.fx.workspace.AtomicFiles;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * One JSON file per security under {@code history/<market>/<ISIN>.json} in the research data
 * directory. A file that cannot be read counts as missing, so the series is simply read again; a
 * file that cannot be written costs only the next start a fresh read.
 */
final class JsonDailyHistoryStore implements CachedDailyHistory.Store {
    private static final int VERSION = 1;
    private final Path root;
    private final ObjectMapper json = new ObjectMapper();

    JsonDailyHistoryStore(Path root) {
        this.root = root;
    }

    @Override public Optional<DailySeries> load(String marketId, String isin) {
        Path file = file(marketId, isin);
        if (!Files.exists(file)) return Optional.empty();
        try {
            JsonNode node = json.readTree(Files.readString(file));
            if (node.path("version").asInt() != VERSION) return Optional.empty();
            JsonNode venue = node.path("listing");
            Listing listing = new Listing(new ListingId(venue.path("id").asText()), node.path("instrumentId").asText(),
                    venue.path("exchangeId").asText(), venue.path("venue").asText(""), venue.path("currency").asText(""),
                    venue.hasNonNull("priceFactor") ? new BigDecimal(venue.path("priceFactor").asText()) : null);
            List<DailyBar> bars = new ArrayList<>();
            for (JsonNode bar : node.path("bars")) {
                bars.add(new DailyBar(LocalDate.parse(bar.get(0).asText()), decimal(bar.get(1)), decimal(bar.get(2)), decimal(bar.get(3)),
                        decimal(bar.get(4)), decimal(bar.get(5))));
            }
            return Optional.of(new DailySeries(node.path("isin").asText(), node.path("instrumentId").asText(), node.path("symbol").asText(""),
                    node.path("name").asText(""), node.path("wkn").asText(""), listing, node.path("home").asBoolean(),
                    LocalDate.parse(node.path("since").asText()), bars, Instant.parse(node.path("checkedAt").asText())));
        } catch (IOException | RuntimeException unreadable) {
            return Optional.empty();
        }
    }

    @Override public void save(String marketId, DailySeries series) {
        ObjectNode document = json.createObjectNode().put("version", VERSION).put("isin", series.isin())
                .put("instrumentId", series.instrumentId()).put("symbol", series.symbol()).put("name", series.name())
                .put("wkn", series.wkn()).put("home", series.homeListing()).put("since", series.since().toString())
                .put("checkedAt", series.checkedAt().toString());
        Listing listing = series.listing();
        ObjectNode venue = document.putObject("listing").put("id", listing.id().value()).put("exchangeId", listing.exchangeId())
                .put("venue", listing.venue()).put("currency", listing.currency());
        if (listing.priceFactor() != null) venue.put("priceFactor", listing.priceFactor().toPlainString());
        ArrayNode bars = document.putArray("bars");
        for (DailyBar bar : series.bars()) {
            ArrayNode row = bars.addArray().add(bar.session().toString()).add(bar.open().toPlainString()).add(bar.high().toPlainString())
                    .add(bar.low().toPlainString()).add(bar.close().toPlainString());
            if (bar.volume() == null) row.addNull();
            else row.add(bar.volume().toPlainString());
        }
        Path file = file(marketId, series.isin());
        try {
            Files.createDirectories(file.getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, json.writeValueAsString(document));
            AtomicFiles.replace(temporary, file);
        } catch (IOException | RuntimeException unwritable) {
            // The series stays in memory for this session.
        }
    }

    private static BigDecimal decimal(JsonNode node) {
        return node == null || node.isNull() ? null : new BigDecimal(node.asText());
    }

    /** Only letters and digits of the ISIN become part of the file name. */
    private Path file(String marketId, String isin) {
        return root.resolve(marketId.replaceAll("[^A-Za-z0-9]", "")).resolve(isin.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "") + ".json");
    }
}
