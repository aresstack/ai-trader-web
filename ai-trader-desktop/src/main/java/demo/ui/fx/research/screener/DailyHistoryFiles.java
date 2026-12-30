package demo.ui.fx.research.screener;

import com.aresstack.aitrader.application.research.history.CachedDailyHistory;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import demo.ui.fx.workspace.AtomicFiles;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * One compressed file per security under {@code <market>/<ISIN>.bars.gz} in the history folder: a
 * line that describes the series, then one line per trading day, the newest first. Whoever needs
 * only the last days stops reading there, and ten years of daily bars take about 30 KB.
 *
 * <p>A file that cannot be read counts as missing, so the series is simply read again; a file
 * that cannot be written costs only the next start a fresh read. Files of the first format
 * ({@code .json}) are still read and replaced at the next write.
 */
final class DailyHistoryFiles implements CachedDailyHistory.Store {
    private static final int VERSION = 2;
    private static final int FIRST_VERSION = 1;
    private final Path root;
    private final ObjectMapper json = new ObjectMapper();

    DailyHistoryFiles(Path root) {
        this.root = root;
    }

    @Override public Optional<DailySeries> load(String marketId, String isin) {
        return load(marketId, isin, Integer.MAX_VALUE);
    }

    @Override public Optional<DailySeries> load(String marketId, String isin, int newest) {
        Path file = file(marketId, isin, ".bars.gz");
        if (!Files.exists(file)) return first(file(marketId, isin, ".json")).map(series -> series.newest(newest));
        try (BufferedReader lines = new BufferedReader(new InputStreamReader(
                new GZIPInputStream(Files.newInputStream(file), 8192), StandardCharsets.UTF_8), 8192)) {
            JsonNode head = json.readTree(lines.readLine());
            if (head.path("version").asInt() != VERSION) return Optional.empty();
            List<DailyBar> bars = new ArrayList<>(Math.min(newest, 2_600));
            for (String line = bars.size() < newest ? lines.readLine() : null; line != null;
                 line = bars.size() < newest ? lines.readLine() : null) bars.add(bar(line));
            Collections.reverse(bars);
            return Optional.of(series(head, bars));
        } catch (IOException | RuntimeException unreadable) {
            return Optional.empty();
        }
    }

    @Override public void save(String marketId, DailySeries series) {
        ObjectNode head = json.createObjectNode().put("version", VERSION).put("isin", series.isin())
                .put("instrumentId", series.instrumentId()).put("symbol", series.symbol()).put("name", series.name())
                .put("wkn", series.wkn()).put("home", series.homeListing()).put("since", series.since().toString())
                .put("checkedAt", series.checkedAt().toString());
        Listing listing = series.listing();
        ObjectNode venue = head.putObject("listing").put("id", listing.id().value()).put("exchangeId", listing.exchangeId())
                .put("venue", listing.venue()).put("currency", listing.currency());
        if (listing.priceFactor() != null) venue.put("priceFactor", listing.priceFactor().toPlainString());
        Path file = file(marketId, series.isin(), ".bars.gz");
        try {
            Files.createDirectories(file.getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            try (Writer out = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(temporary), 8192),
                    StandardCharsets.UTF_8), 8192)) {
                out.write(json.writeValueAsString(head));
                out.write('\n');
                for (int i = series.bars().size() - 1; i >= 0; i--) write(out, series.bars().get(i));
            }
            AtomicFiles.replace(temporary, file);
            Files.deleteIfExists(file(marketId, series.isin(), ".json"));
        } catch (IOException | RuntimeException unwritable) {
            // The newest bars stay in memory for this session.
        }
    }

    private static void write(Writer out, DailyBar bar) throws IOException {
        out.write(bar.session().toString());
        for (BigDecimal value : new BigDecimal[] {bar.open(), bar.high(), bar.low(), bar.close(), bar.volume()}) {
            out.write(' ');
            out.write(value == null ? "-" : value.toPlainString());
        }
        out.write('\n');
    }

    private static DailyBar bar(String line) {
        String[] parts = line.split(" ", -1);
        return new DailyBar(LocalDate.parse(parts[0]), decimal(parts[1]), decimal(parts[2]), decimal(parts[3]), decimal(parts[4]), decimal(parts[5]));
    }

    private static BigDecimal decimal(String text) {
        return text.equals("-") ? null : new BigDecimal(text);
    }

    private static DailySeries series(JsonNode head, List<DailyBar> bars) {
        JsonNode venue = head.path("listing");
        Listing listing = new Listing(new ListingId(venue.path("id").asText()), head.path("instrumentId").asText(),
                venue.path("exchangeId").asText(), venue.path("venue").asText(""), venue.path("currency").asText(""),
                venue.hasNonNull("priceFactor") ? new BigDecimal(venue.path("priceFactor").asText()) : null);
        return new DailySeries(head.path("isin").asText(), head.path("instrumentId").asText(), head.path("symbol").asText(""),
                head.path("name").asText(""), head.path("wkn").asText(""), listing, head.path("home").asBoolean(),
                LocalDate.parse(head.path("since").asText()), bars, Instant.parse(head.path("checkedAt").asText()));
    }

    /** The first format: one JSON document with the bars as arrays, oldest first. */
    private Optional<DailySeries> first(Path file) {
        if (!Files.exists(file)) return Optional.empty();
        try {
            JsonNode node = json.readTree(Files.readString(file));
            if (node.path("version").asInt() != FIRST_VERSION) return Optional.empty();
            List<DailyBar> bars = new ArrayList<>();
            for (JsonNode bar : node.path("bars")) {
                bars.add(new DailyBar(LocalDate.parse(bar.get(0).asText()), decimal(bar.get(1)), decimal(bar.get(2)), decimal(bar.get(3)),
                        decimal(bar.get(4)), decimal(bar.get(5))));
            }
            return Optional.of(series(node, bars));
        } catch (IOException | RuntimeException unreadable) {
            return Optional.empty();
        }
    }

    private static BigDecimal decimal(JsonNode node) {
        return node == null || node.isNull() ? null : new BigDecimal(node.asText());
    }

    /** Only letters and digits of the ISIN become part of the file name. */
    private Path file(String marketId, String isin, String ending) {
        return root.resolve(marketId.replaceAll("[^A-Za-z0-9]", "")).resolve(isin.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "") + ending);
    }
}
