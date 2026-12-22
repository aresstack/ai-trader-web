package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.domain.research.sectors.GroupLevel;
import com.aresstack.aitrader.domain.research.sectors.PeriodReturn;
import com.aresstack.aitrader.domain.research.sectors.ReturnBasis;
import com.aresstack.aitrader.domain.research.sectors.ReturnPeriod;
import com.aresstack.aitrader.domain.research.sectors.SectorBoard;
import com.aresstack.aitrader.domain.research.sectors.SectorGroup;
import com.aresstack.aitrader.domain.research.sectors.SectorStock;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Boards the user imported from tables, one per universe, in a versioned JSON file. Written
 * atomically; an unreadable file counts as "nothing imported" and is left untouched.
 */
public final class JsonSectorBoardStore {
    private static final int SCHEMA = 1;
    private final ObjectMapper mapper = new ObjectMapper();
    private final Path file;

    public JsonSectorBoardStore(Path file) {
        this.file = file;
    }

    public synchronized Map<String, SectorBoard> load() {
        Map<String, SectorBoard> boards = new LinkedHashMap<>();
        if (!Files.isRegularFile(file)) return boards;
        try {
            JsonNode root = mapper.readTree(file.toFile());
            if (root.path("schema").asInt() != SCHEMA) return boards;
            for (JsonNode node : root.path("boards")) {
                SectorBoard board = board(node);
                boards.put(board.universe(), board);
            }
        } catch (IOException | RuntimeException unreadable) {
            return new LinkedHashMap<>();
        }
        return boards;
    }

    public synchronized void save(SectorBoard board) {
        Map<String, SectorBoard> boards = load();
        boards.put(board.universe(), board);
        write(boards);
    }

    public synchronized void remove(String universe) {
        Map<String, SectorBoard> boards = load();
        if (boards.remove(universe) != null) write(boards);
    }

    private void write(Map<String, SectorBoard> boards) {
        ObjectNode root = mapper.createObjectNode();
        root.put("schema", SCHEMA);
        ArrayNode array = root.putArray("boards");
        boards.values().forEach(board -> array.add(node(board)));
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            mapper.writerWithDefaultPrettyPrinter().writeValue(temporary.toFile(), root);
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException failure) {
            throw new UncheckedIOException("Import konnte nicht gespeichert werden: " + failure.getMessage(), failure);
        }
    }

    private ObjectNode node(SectorBoard board) {
        ObjectNode node = mapper.createObjectNode();
        node.put("universe", board.universe()).put("universeLabel", board.universeLabel())
                .put("classification", board.classification()).put("source", board.source())
                .put("asOf", board.asOf().toString()).put("groupScope", board.groupScope())
                .put("benchmarkName", board.benchmarkName());
        node.set("benchmark", returns(board.benchmark()));
        ArrayNode groups = node.putArray("groups");
        for (SectorGroup group : board.groups()) {
            ObjectNode item = groups.addObject();
            item.put("level", group.level().name()).put("name", group.name()).put("parent", group.parent());
            if (group.marketCap() != null) item.put("marketCap", group.marketCap().toPlainString());
            if (group.stockCount() != null) item.put("stockCount", group.stockCount());
            item.set("returns", returns(group.returns()));
        }
        ArrayNode stocks = node.putArray("stocks");
        for (SectorStock stock : board.stocks()) {
            ObjectNode item = stocks.addObject();
            item.put("symbol", stock.symbol()).put("name", stock.name()).put("isin", stock.isin()).put("sector", stock.sector())
                    .put("industry", stock.industry()).put("companyKey", stock.companyKey()).put("capCurrency", stock.capCurrency());
            if (stock.marketCap() != null) item.put("marketCap", stock.marketCap().toPlainString());
            item.set("returns", returns(stock.returns()));
        }
        return node;
    }

    private ObjectNode returns(Map<ReturnPeriod, PeriodReturn> returns) {
        ObjectNode node = mapper.createObjectNode();
        returns.forEach((period, value) -> {
            ObjectNode item = node.putObject(period.name());
            item.put("percent", value.percent().toPlainString()).put("basis", value.basis().name()).put("currency", value.currency());
            if (value.session() != null) item.put("session", value.session().toString());
            if (value.from() != null) item.put("from", value.from().toString());
        });
        return node;
    }

    private static SectorBoard board(JsonNode node) {
        List<SectorGroup> groups = new ArrayList<>();
        for (JsonNode item : node.path("groups")) {
            groups.add(new SectorGroup(GroupLevel.valueOf(item.path("level").asText()), item.path("name").asText(), text(item, "parent"),
                    returns(item.path("returns")), decimal(item, "marketCap"),
                    item.hasNonNull("stockCount") ? item.path("stockCount").asInt() : null));
        }
        List<SectorStock> stocks = new ArrayList<>();
        for (JsonNode item : node.path("stocks")) {
            stocks.add(new SectorStock(item.path("symbol").asText(), text(item, "name"), text(item, "isin"), text(item, "sector"),
                    text(item, "industry"), text(item, "companyKey"), decimal(item, "marketCap"), text(item, "capCurrency"),
                    returns(item.path("returns"))));
        }
        return new SectorBoard(node.path("universe").asText(), text(node, "universeLabel"), text(node, "classification"),
                text(node, "source"), Instant.parse(node.path("asOf").asText()), false, text(node, "groupScope"),
                text(node, "benchmarkName"), returns(node.path("benchmark")), groups, stocks);
    }

    private static Map<ReturnPeriod, PeriodReturn> returns(JsonNode node) {
        Map<ReturnPeriod, PeriodReturn> returns = new EnumMap<>(ReturnPeriod.class);
        for (ReturnPeriod period : ReturnPeriod.values()) {
            JsonNode item = node.path(period.name());
            if (!item.hasNonNull("percent")) continue;
            returns.put(period, new PeriodReturn(new BigDecimal(item.path("percent").asText()),
                    item.hasNonNull("session") ? LocalDate.parse(item.path("session").asText()) : null,
                    item.hasNonNull("from") ? LocalDate.parse(item.path("from").asText()) : null,
                    ReturnBasis.valueOf(item.path("basis").asText("UNKNOWN")), text(item, "currency")));
        }
        return returns;
    }

    private static String text(JsonNode node, String field) {
        return node.hasNonNull(field) ? node.path(field).asText() : null;
    }

    private static BigDecimal decimal(JsonNode node, String field) {
        return node.hasNonNull(field) ? new BigDecimal(node.path(field).asText()) : null;
    }
}
