package demo.ui.fx.chart;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

/**
 * The candles a chart showed last, kept on disk per listing, range and interval. A chart window
 * restored before the login shows them instead of an empty area, until the connection brings the
 * current ones. Only prices of the market are stored, nothing of the account.
 */
public final class ChartMemory {
    private static final ChartMemory INSTANCE = new ChartMemory();
    private static final System.Logger LOG = System.getLogger(ChartMemory.class.getName());
    /** More candles than this are not kept; the newest ones are. */
    static final int MOST = 5_000;
    /** A state nobody looked at for this long is removed. */
    private static final Duration KEPT_FOR = Duration.ofDays(30);

    /**
     * @param title     the window's title for the instrument, so it can be shown before the instrument is known again
     * @param delivered the interval the provider delivered, when it differs from the chosen one; else null
     * @param reference the price the day's change was measured against when the state was kept, usually the
     *                  close of the day before; null when the provider named none
     * @param referenceDay the day of that price when it was an earlier trade and not the previous close; else null
     */
    public record State(Listing listing, String title, ChartRange range, AggregationPeriod period, AggregationPeriod delivered,
                        List<Candle> candles, Instant savedAt, BigDecimal reference, java.time.LocalDate referenceDay) {
        public State {
            candles = List.copyOf(candles);
        }

        /** Without a reference price: the change of the day is unknown. */
        public State(Listing listing, String title, ChartRange range, AggregationPeriod period, AggregationPeriod delivered,
                     List<Candle> candles, Instant savedAt) {
            this(listing, title, range, period, delivered, candles, savedAt, null, null);
        }
    }

    private final ObjectMapper json = new ObjectMapper();
    private final ExecutorService writer = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "chart-memory");
        thread.setDaemon(true);
        return thread;
    });
    private volatile Path directory;
    private boolean hooked;

    private ChartMemory() { }

    public static ChartMemory get() {
        return INSTANCE;
    }

    /** Where the states are kept; without it nothing is remembered. Old states are cleared away. */
    public synchronized void install(Path home) {
        directory = home;
        if (home == null) return;
        writer.execute(() -> clearOld(home));
        // What was handed over just before the program ends is still written.
        if (!hooked) {
            hooked = true;
            Runtime.getRuntime().addShutdownHook(new Thread(this::flush, "chart-memory-flush"));
        }
    }

    /** Keep a chart's candles; written in the background, the newest state of a chart wins. */
    public void remember(State state) {
        Path home = directory;
        if (home == null || state == null || state.candles().isEmpty()) return;
        writer.execute(() -> write(home, state));
    }

    /** The candles a chart of this listing showed last for the range and interval, if any. */
    public Optional<State> recall(String listingId, ChartRange range, AggregationPeriod period) {
        Path home = directory;
        if (home == null || listingId == null || range == null || period == null) return Optional.empty();
        Path file = file(home, listingId, range, period);
        try {
            if (!Files.isRegularFile(file)) return Optional.empty();
            return Optional.ofNullable(read(json.readTree(Files.readString(file, StandardCharsets.UTF_8)), listingId, range, period));
        } catch (IOException | RuntimeException unreadable) {
            LOG.log(System.Logger.Level.WARNING, "Remembered chart state could not be read: {0}", unreadable.toString());
            return Optional.empty();
        }
    }

    /** The id of the listing at which charts showed this instrument last with the range and interval, if any. */
    public Optional<String> lastVenue(String instrumentId, ChartRange range, AggregationPeriod period) {
        Path home = directory;
        if (home == null || instrumentId == null || range == null || period == null || !Files.isDirectory(home)) return Optional.empty();
        String start = safe(instrumentId) + ".", end = ending(range, period);
        try (Stream<Path> files = Files.list(home)) {
            Optional<Path> newest = files.filter(file -> file.getFileName().toString().startsWith(start) && file.getFileName().toString().endsWith(end))
                    .max(Comparator.comparingLong(file -> file.toFile().lastModified()));
            if (newest.isEmpty()) return Optional.empty();
            JsonNode root = json.readTree(Files.readString(newest.get(), StandardCharsets.UTF_8));
            return root != null && instrumentId.equals(root.path("instrument").asText()) ? Optional.of(root.path("listing").asText()) : Optional.empty();
        } catch (IOException | RuntimeException unreadable) {
            LOG.log(System.Logger.Level.WARNING, "Remembered chart state could not be read: {0}", unreadable.toString());
            return Optional.empty();
        }
    }

    /** For tests: everything handed over so far is on disk. */
    void flush() {
        try {
            writer.submit(() -> { }).get();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException ignored) {
            // Nothing was running.
        }
    }

    private static Path file(Path home, String listingId, ChartRange range, AggregationPeriod period) {
        return home.resolve(safe(listingId) + ending(range, period));
    }

    private static String safe(String id) {
        return id.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    private static String ending(ChartRange range, AggregationPeriod period) {
        return "-" + range.name() + "-" + period.wireValue() + ".json";
    }

    private void write(Path home, State state) {
        try {
            Files.createDirectories(home);
            Listing listing = state.listing();
            ObjectNode root = json.createObjectNode();
            root.put("listing", listing.id().value());
            root.put("instrument", listing.instrumentId());
            root.put("exchange", listing.exchangeId());
            root.put("venue", listing.venue());
            root.put("currency", listing.currency());
            if (listing.priceFactor() != null) root.put("priceFactor", listing.priceFactor().toPlainString());
            root.put("title", state.title() == null ? "" : state.title());
            root.put("range", state.range().name());
            root.put("period", state.period().wireValue());
            if (state.delivered() != null) root.put("delivered", state.delivered().wireValue());
            root.put("savedAt", state.savedAt().toString());
            if (state.reference() != null) root.put("reference", state.reference().toPlainString());
            if (state.referenceDay() != null) root.put("referenceDay", state.referenceDay().toString());
            ArrayNode candles = root.putArray("candles");
            List<Candle> all = state.candles();
            for (Candle candle : all.subList(Math.max(0, all.size() - MOST), all.size())) {
                candles.addArray().add(candle.time().toEpochMilli()).add(candle.open().toPlainString())
                        .add(candle.high().toPlainString()).add(candle.low().toPlainString())
                        .add(candle.close().toPlainString()).add(candle.volume().toPlainString());
            }
            Path file = file(home, listing.id().value(), state.range(), state.period());
            Path draft = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(draft, json.writeValueAsString(root), StandardCharsets.UTF_8);
            Files.move(draft, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException failure) {
            LOG.log(System.Logger.Level.WARNING, "Chart state could not be remembered: {0}", failure.toString());
        }
    }

    private static State read(JsonNode root, String listingId, ChartRange range, AggregationPeriod period) {
        if (root == null || !listingId.equals(root.path("listing").asText())) return null;
        List<Candle> candles = new ArrayList<>();
        for (JsonNode row : root.path("candles")) {
            if (!row.isArray() || row.size() < 6) return null;
            candles.add(new Candle(Instant.ofEpochMilli(row.get(0).asLong()), new BigDecimal(row.get(1).asText()),
                    new BigDecimal(row.get(2).asText()), new BigDecimal(row.get(3).asText()),
                    new BigDecimal(row.get(4).asText()), new BigDecimal(row.get(5).asText())));
        }
        if (candles.isEmpty()) return null;
        Listing listing = new Listing(new ListingId(listingId), root.path("instrument").asText(listingId),
                root.path("exchange").asText(""), root.path("venue").asText(""), root.path("currency").asText(""),
                root.hasNonNull("priceFactor") ? new BigDecimal(root.path("priceFactor").asText()) : null);
        AggregationPeriod delivered = null;
        for (AggregationPeriod candidate : AggregationPeriod.values()) {
            if (candidate.wireValue().equals(root.path("delivered").asText(null))) delivered = candidate;
        }
        return new State(listing, root.path("title").asText(""), range, period, delivered, candles,
                Instant.parse(root.path("savedAt").asText()),
                root.hasNonNull("reference") ? new BigDecimal(root.path("reference").asText()) : null,
                root.hasNonNull("referenceDay") ? java.time.LocalDate.parse(root.path("referenceDay").asText()) : null);
    }

    private static void clearOld(Path home) {
        if (!Files.isDirectory(home)) return;
        Instant limit = Instant.now().minus(KEPT_FOR);
        try (Stream<Path> files = Files.list(home)) {
            for (Path file : files.toList()) {
                if (Files.getLastModifiedTime(file).toInstant().isBefore(limit)) Files.deleteIfExists(file);
            }
        } catch (IOException | RuntimeException failure) {
            LOG.log(System.Logger.Level.WARNING, "Old chart states could not be cleared: {0}", failure.toString());
        }
    }
}
