package demo.ui.fx.research.screener;

import com.aresstack.aitrader.application.research.screener.ScreenerStore;
import com.aresstack.aitrader.domain.research.screener.EarningsDate;
import com.aresstack.aitrader.domain.research.screener.ScreenerProfile;
import com.aresstack.aitrader.domain.research.screener.ScreenerRow;
import com.aresstack.aitrader.domain.research.screener.ScreenerRun;
import com.aresstack.aitrader.domain.research.screener.ScreenerTable;
import com.aresstack.aitrader.domain.research.screener.SymbolLink;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import demo.ui.fx.workspace.AtomicFiles;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * JSON files under {@code screener/} in the data directory: {@code profiles.json},
 * {@code symbols.json} and one immutable file per accepted run under {@code runs/<profile>/}.
 * Runs are only ever added, so the hits and ranks of earlier days stay available.
 */
public final class JsonScreenerStore implements ScreenerStore {
    private static final int VERSION = 1;
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmssSSS'Z'").withZone(ZoneOffset.UTC);
    private final Path root;
    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    public JsonScreenerStore(Path root) {
        this.root = root;
    }

    @Override public synchronized Optional<List<ScreenerProfile>> profiles() {
        Path file = root.resolve("profiles.json");
        if (!Files.exists(file)) return Optional.empty();
        try {
            List<ScreenerProfile> profiles = new ArrayList<>();
            for (JsonNode node : json.readTree(Files.readString(file)).path("profiles")) {
                profiles.add(new ScreenerProfile(node.path("id").asText(), node.path("name").asText(), node.path("provider").asText(),
                        texts(node.path("filters")), node.path("view").asText(""), node.path("order").asText(""),
                        texts(node.path("extraColumns"))));
            }
            return Optional.of(profiles);
        } catch (IOException | RuntimeException unreadable) {
            // A damaged file is kept aside by the next save; the presets come back meanwhile.
            return Optional.empty();
        }
    }

    @Override public synchronized void saveProfiles(List<ScreenerProfile> profiles) {
        ObjectNode document = json.createObjectNode().put("version", VERSION);
        ArrayNode array = document.putArray("profiles");
        for (ScreenerProfile profile : profiles) {
            ObjectNode node = array.addObject().put("id", profile.id()).put("name", profile.name()).put("provider", profile.provider());
            profile.filters().forEach(node.putArray("filters")::add);
            node.put("view", profile.view()).put("order", profile.order());
            profile.extraColumns().forEach(node.putArray("extraColumns")::add);
        }
        write(root.resolve("profiles.json"), document);
    }

    @Override public synchronized Optional<ScreenerRun> latestRun(String profileId) {
        Path directory = runs(profileId);
        if (!Files.isDirectory(directory)) return Optional.empty();
        try (Stream<Path> files = Files.list(directory)) {
            List<Path> newestFirst = files.filter(file -> file.getFileName().toString().endsWith(".json"))
                    .sorted(Comparator.comparing((Path file) -> file.getFileName().toString()).reversed()).toList();
            for (Path file : newestFirst) {
                try {
                    return Optional.of(run(json.readTree(Files.readString(file))));
                } catch (IOException | RuntimeException unreadable) {
                    // Fall back to the run before.
                }
            }
            return Optional.empty();
        } catch (IOException failure) {
            return Optional.empty();
        }
    }

    @Override public synchronized void appendRun(ScreenerRun run) {
        ObjectNode document = json.createObjectNode().put("version", VERSION).put("profileId", run.profileId())
                .put("retrievedAt", run.retrievedAt().toString()).put("mode", run.mode().name()).put("dataAsOf", run.dataAsOf());
        if (run.reportedTotal() != null) document.put("reportedTotal", run.reportedTotal());
        run.filters().forEach(document.putArray("filters")::add);
        run.columns().forEach(document.putArray("columns")::add);
        run.notes().forEach(document.putArray("notes")::add);
        ArrayNode rows = document.putArray("rows");
        for (ScreenerRow row : run.rows()) {
            ObjectNode node = rows.addObject().put("rank", row.rank()).put("symbol", row.symbol()).put("exchange", row.exchange())
                    .put("company", row.company());
            ObjectNode earnings = node.putObject("earnings").put("raw", row.earnings().raw()).put("phase", row.earnings().phase().name())
                    .put("yearUnclear", row.earnings().yearUnclear());
            if (row.earnings().date() != null) earnings.put("date", row.earnings().date().toString());
            ObjectNode cells = node.putObject("cells");
            row.cells().forEach(cells::put);
        }
        Path directory = runs(run.profileId());
        // The fixed-width counter keeps runs of the same instant in order when sorted by name.
        Path file = directory.resolve(STAMP.format(run.retrievedAt()) + "_000.json");
        for (int i = 1; Files.exists(file); i++) file = directory.resolve(STAMP.format(run.retrievedAt()) + String.format("_%03d.json", i));
        write(file, document);
    }

    @Override public synchronized List<SymbolLink> links() {
        Path file = root.resolve("symbols.json");
        if (!Files.exists(file)) return List.of();
        try {
            List<SymbolLink> links = new ArrayList<>();
            for (JsonNode node : json.readTree(Files.readString(file)).path("symbols")) {
                links.add(new SymbolLink(node.path("listing").asText(), node.path("instrumentId").asText(), node.path("name").asText(""),
                        node.path("isin").asText(""), node.path("wkn").asText(""), SymbolLink.Origin.valueOf(node.path("origin").asText("MANUAL"))));
            }
            return links;
        } catch (IOException | RuntimeException unreadable) {
            return List.of();
        }
    }

    @Override public synchronized void saveLinks(Collection<SymbolLink> links) {
        ObjectNode document = json.createObjectNode().put("version", VERSION);
        ArrayNode array = document.putArray("symbols");
        for (SymbolLink link : links) {
            array.addObject().put("listing", link.listingKey()).put("instrumentId", link.instrumentId()).put("name", link.name())
                    .put("isin", link.isin()).put("wkn", link.wkn()).put("origin", link.origin().name());
        }
        write(root.resolve("symbols.json"), document);
    }

    private ScreenerRun run(JsonNode node) {
        List<ScreenerRow> rows = new ArrayList<>();
        for (JsonNode row : node.path("rows")) {
            JsonNode earnings = row.path("earnings");
            Map<String, String> cells = new LinkedHashMap<>();
            row.path("cells").fields().forEachRemaining(cell -> cells.put(cell.getKey(), cell.getValue().asText()));
            rows.add(new ScreenerRow(row.path("rank").asInt(), row.path("symbol").asText(), row.path("exchange").asText(""),
                    row.path("company").asText(""),
                    new EarningsDate(earnings.path("raw").asText(""), earnings.hasNonNull("date") ? LocalDate.parse(earnings.path("date").asText()) : null,
                            EarningsDate.Phase.valueOf(earnings.path("phase").asText("UNKNOWN")), earnings.path("yearUnclear").asBoolean(false)),
                    cells));
        }
        return new ScreenerRun(node.path("profileId").asText(), texts(node.path("filters")), texts(node.path("columns")), rows,
                node.hasNonNull("reportedTotal") ? node.path("reportedTotal").asInt() : null,
                ScreenerTable.Access.valueOf(node.path("mode").asText("MANUAL")), Instant.parse(node.path("retrievedAt").asText()),
                node.path("dataAsOf").asText(""), texts(node.path("notes")));
    }

    private Path runs(String profileId) {
        return root.resolve("runs").resolve(profileId.replaceAll("[^A-Za-z0-9._-]", "_"));
    }

    private static List<String> texts(JsonNode array) {
        List<String> values = new ArrayList<>();
        for (JsonNode value : array) values.add(value.asText());
        return values;
    }

    private void write(Path file, ObjectNode document) {
        try {
            Files.createDirectories(file.getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, json.writeValueAsString(document));
            AtomicFiles.replace(temporary, file);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
