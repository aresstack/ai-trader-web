package demo.ui.fx.informer;

import com.aresstack.aitrader.application.company.AnalystLists;
import com.aresstack.aitrader.application.company.FigureNames;
import com.aresstack.aitrader.application.port.SecurityInfoStore;
import com.aresstack.aitrader.domain.AnalystConsensus;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.CompanyProfile;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.DividendRecord;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.InfoSection;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.Trend;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import demo.ui.fx.workspace.AtomicFiles;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * JSON files under the data directory: one immutable snapshot per collection under
 * {@code informer/fundamentals/<ISIN>/} and {@code informer/analysts/<ISIN>/}. Nothing is
 * overwritten; every snapshot carries its collection time, source, availability and whether an
 * authorised session was used. Values are stored as the provider showed them plus the parsed number.
 */
public final class JsonSecurityInfoStore implements SecurityInfoStore {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
    private final Path root;
    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    public JsonSecurityInfoStore(Path root) {
        this.root = root;
    }

    // ── Fundamentals ───────────────────────────────────────────

    @Override public synchronized Optional<SecurityFundamentals> latestFundamentals(String isin) {
        return fundamentalsHistory(isin).stream().findFirst();
    }

    @Override public synchronized List<SecurityFundamentals> fundamentalsHistory(String isin) {
        return history(root.resolve("fundamentals").resolve(isin.toUpperCase()), this::readFundamentals,
                Comparator.comparing(SecurityFundamentals::collectedAt).reversed());
    }

    @Override public synchronized void appendFundamentals(SecurityFundamentals snapshot) {
        ObjectNode node = json.createObjectNode();
        node.put("schemaVersion", 1).put("isin", snapshot.isin()).put("wkn", snapshot.wkn()).put("name", snapshot.name())
                .put("collectedAt", snapshot.collectedAt().toString()).put("source", snapshot.source())
                .put("sourceUrl", snapshot.sourceUrl()).put("availability", snapshot.availability().name())
                .put("authenticated", snapshot.authenticated()).put("forecast", snapshot.forecast().name());
        if (snapshot.error() != null) node.put("error", snapshot.error());
        writeSections(node, snapshot.sections());
        ObjectNode profile = node.putObject("profile");
        profile.put("name", snapshot.profile().name()).put("description", snapshot.profile().description())
                .put("sector", snapshot.profile().sector()).put("branch", snapshot.profile().branch())
                .put("country", snapshot.profile().country());
        ObjectNode attributes = profile.putObject("attributes");
        snapshot.profile().attributes().forEach(attributes::put);
        ArrayNode figures = node.putArray("figures");
        for (FundamentalFigure figure : snapshot.figures()) {
            ObjectNode written = figures.addObject().put("label", figure.label()).put("period", figure.period())
                    .put("unit", figure.unit()).put("kind", figure.kind().name()).put("rawText", figure.rawText());
            if (figure.value() != null) written.put("value", figure.value());
            if (!figure.origin().isEmpty()) written.put("origin", figure.origin());
        }
        ArrayNode dividends = node.putArray("dividends");
        for (DividendRecord dividend : snapshot.dividends()) {
            ObjectNode written = dividends.addObject().put("period", dividend.period()).put("currency", dividend.currency())
                    .put("note", dividend.note());
            if (dividend.date() != null) written.put("date", dividend.date().toString());
            if (dividend.amount() != null) written.put("amount", dividend.amount());
            if (dividend.yield() != null) written.put("yield", dividend.yield());
        }
        append(root.resolve("fundamentals").resolve(snapshot.isin().toUpperCase()), snapshot.collectedAt(), node);
    }

    private Optional<SecurityFundamentals> readFundamentals(Path file) {
        try {
            JsonNode node = json.readTree(Files.readString(file));
            JsonNode profileNode = node.path("profile");
            Map<String, String> attributes = new LinkedHashMap<>();
            profileNode.path("attributes").fields().forEachRemaining(entry -> attributes.put(entry.getKey(), entry.getValue().asText()));
            CompanyProfile profile = new CompanyProfile(profileNode.path("name").asText(""), profileNode.path("description").asText(""),
                    profileNode.path("sector").asText(""), profileNode.path("branch").asText(""), profileNode.path("country").asText(""),
                    attributes);
            List<FundamentalFigure> figures = new ArrayList<>();
            for (JsonNode figure : node.path("figures")) {
                // Snapshots from before the sources were joined carry the provider's row names; one figure is one series.
                figures.add(FigureNames.common(new FundamentalFigure(figure.path("label").asText(), figure.path("period").asText(""),
                        decimal(figure, "value"), figure.path("unit").asText(""), kind(figure.path("kind").asText("")),
                        figure.path("rawText").asText(""), figure.path("origin").asText(""))));
            }
            List<DividendRecord> dividends = new ArrayList<>();
            for (JsonNode dividend : node.path("dividends")) {
                dividends.add(new DividendRecord(dividend.path("period").asText(""),
                        dividend.path("date").isTextual() ? LocalDate.parse(dividend.path("date").asText()) : null,
                        decimal(dividend, "amount"), dividend.path("currency").asText(""), decimal(dividend, "yield"),
                        dividend.path("note").asText("")));
            }
            return Optional.of(new SecurityFundamentals(node.path("isin").asText(), node.path("wkn").asText(""),
                    node.path("name").asText(""), Instant.parse(node.path("collectedAt").asText()), node.path("source").asText(""),
                    node.path("sourceUrl").asText(""), availability(node.path("availability").asText("")),
                    node.path("authenticated").asBoolean(false), profile, figures, dividends,
                    availability(node.path("forecast").asText("")), readSections(node), text(node, "error")));
        } catch (IOException | RuntimeException failure) {
            return Optional.empty();
        }
    }

    // ── Analysts ───────────────────────────────────────────────

    @Override public synchronized Optional<AnalystOpinions> latestAnalysts(String isin) {
        return analystHistory(isin).stream().findFirst();
    }

    @Override public synchronized List<AnalystOpinions> analystHistory(String isin) {
        return history(root.resolve("analysts").resolve(isin.toUpperCase()), this::readAnalysts,
                Comparator.comparing(AnalystOpinions::collectedAt).reversed());
    }

    @Override public synchronized void appendAnalysts(AnalystOpinions snapshot) {
        ObjectNode node = json.createObjectNode();
        node.put("schemaVersion", 1).put("isin", snapshot.isin()).put("name", snapshot.name())
                .put("collectedAt", snapshot.collectedAt().toString()).put("source", snapshot.source())
                .put("sourceUrl", snapshot.sourceUrl()).put("availability", snapshot.availability().name())
                .put("authenticated", snapshot.authenticated());
        if (snapshot.error() != null) node.put("error", snapshot.error());
        writeSections(node, snapshot.sections());
        snapshot.provider().ifPresent(consensus -> writeConsensus(node.putObject("providerConsensus"), consensus));
        ArrayNode ratings = node.putArray("ratings");
        for (AnalystRating rating : snapshot.ratings()) {
            ObjectNode written = ratings.addObject().put("house", rating.house()).put("recommendation", rating.recommendation().name())
                    .put("rawRecommendation", rating.rawRecommendation()).put("currency", rating.currency()).put("note", rating.note());
            if (rating.date() != null) written.put("date", rating.date().toString());
            if (rating.previous() != null) written.put("previous", rating.previous().name());
            if (rating.targetPrice() != null) written.put("targetPrice", rating.targetPrice());
            if (rating.ratingTrend() != Trend.UNKNOWN) written.put("ratingTrend", rating.ratingTrend().name());
            if (rating.previousTarget() != null) written.put("previousTarget", rating.previousTarget());
            if (rating.targetTrend() != Trend.UNKNOWN) written.put("targetTrend", rating.targetTrend().name());
            if (rating.time() != null) written.put("time", rating.time().toString());
            if (!rating.link().isEmpty()) written.put("link", rating.link());
        }
        append(root.resolve("analysts").resolve(snapshot.isin().toUpperCase()), snapshot.collectedAt(), node);
    }

    private static void writeConsensus(ObjectNode node, AnalystConsensus consensus) {
        node.put("buy", consensus.buy()).put("hold", consensus.hold()).put("sell", consensus.sell())
                .put("currency", consensus.currency()).put("derived", consensus.derived());
        if (consensus.analystCount() != null) node.put("analystCount", consensus.analystCount());
        if (consensus.averageTarget() != null) node.put("averageTarget", consensus.averageTarget());
        if (consensus.highTarget() != null) node.put("highTarget", consensus.highTarget());
        if (consensus.lowTarget() != null) node.put("lowTarget", consensus.lowTarget());
        if (consensus.asOf() != null) node.put("asOf", consensus.asOf().toString());
    }

    private Optional<AnalystOpinions> readAnalysts(Path file) {
        try {
            JsonNode node = json.readTree(Files.readString(file));
            AnalystConsensus consensus = null;
            JsonNode consensusNode = node.path("providerConsensus");
            if (consensusNode.isObject()) {
                consensus = new AnalystConsensus(consensusNode.path("buy").asInt(), consensusNode.path("hold").asInt(),
                        consensusNode.path("sell").asInt(),
                        consensusNode.path("analystCount").isInt() ? consensusNode.path("analystCount").asInt() : null,
                        decimal(consensusNode, "averageTarget"), decimal(consensusNode, "highTarget"), decimal(consensusNode, "lowTarget"),
                        consensusNode.path("currency").asText(""),
                        consensusNode.path("asOf").isTextual() ? LocalDate.parse(consensusNode.path("asOf").asText()) : null, false);
            }
            List<AnalystRating> ratings = new ArrayList<>();
            for (JsonNode rating : node.path("ratings")) {
                ratings.add(new AnalystRating(rating.path("house").asText(""),
                        rating.path("date").isTextual() ? LocalDate.parse(rating.path("date").asText()) : null,
                        recommendation(rating.path("recommendation").asText("")), rating.path("rawRecommendation").asText(""),
                        rating.path("previous").isTextual() ? recommendation(rating.path("previous").asText()) : null,
                        decimal(rating, "targetPrice"), rating.path("currency").asText(""), rating.path("note").asText(""),
                        trend(rating, "ratingTrend"), decimal(rating, "previousTarget"), trend(rating, "targetTrend"),
                        rating.path("time").isTextual() ? LocalTime.parse(rating.path("time").asText()) : null, rating.path("link").asText("")));
            }
            // Snapshots from before headlines could be read kept the provider's list word for word.
            return Optional.of(AnalystLists.completed(new AnalystOpinions(node.path("isin").asText(), node.path("name").asText(""),
                    Instant.parse(node.path("collectedAt").asText()), node.path("source").asText(""), node.path("sourceUrl").asText(""),
                    availability(node.path("availability").asText("")), node.path("authenticated").asBoolean(false), consensus,
                    ratings, readSections(node), text(node, "error"))));
        } catch (IOException | RuntimeException failure) {
            return Optional.empty();
        }
    }

    // ── Shared ─────────────────────────────────────────────────

    private static void writeSections(ObjectNode node, List<InfoSection> sections) {
        ArrayNode written = node.putArray("sections");
        for (InfoSection section : sections) {
            ObjectNode entry = written.addObject().put("title", section.title());
            ArrayNode columns = entry.putArray("columns");
            section.columns().forEach(columns::add);
            ArrayNode rows = entry.putArray("rows");
            for (List<String> row : section.rows()) {
                ArrayNode cells = rows.addArray();
                row.forEach(cells::add);
            }
        }
    }

    private static List<InfoSection> readSections(JsonNode node) {
        List<InfoSection> sections = new ArrayList<>();
        for (JsonNode entry : node.path("sections")) {
            List<String> columns = new ArrayList<>();
            entry.path("columns").forEach(column -> columns.add(column.asText()));
            List<List<String>> rows = new ArrayList<>();
            for (JsonNode row : entry.path("rows")) {
                List<String> cells = new ArrayList<>();
                row.forEach(cell -> cells.add(cell.asText()));
                rows.add(cells);
            }
            sections.add(new InfoSection(entry.path("title").asText(""), columns, rows));
        }
        return sections;
    }

    private <T> List<T> history(Path directory, Function<Path, Optional<T>> reader, Comparator<T> order) {
        if (!Files.isDirectory(directory)) return List.of();
        try (Stream<Path> files = Files.list(directory)) {
            List<T> history = new ArrayList<>();
            for (Path file : files.filter(path -> path.getFileName().toString().endsWith(".json")).toList()) {
                reader.apply(file).ifPresent(history::add);
            }
            history.sort(order);
            return history;
        } catch (IOException failure) {
            return List.of();
        }
    }

    private void append(Path directory, Instant collectedAt, ObjectNode node) {
        Path file = directory.resolve(STAMP.format(collectedAt) + ".json");
        int suffix = 1;
        while (Files.exists(file)) file = directory.resolve(STAMP.format(collectedAt) + "-" + suffix++ + ".json");
        try {
            Files.createDirectories(directory);
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, json.writeValueAsString(node));
            AtomicFiles.replace(temporary, file);
        } catch (IOException failure) {
            throw new IllegalStateException("Wertpapierdaten konnten nicht gespeichert werden.", failure);
        }
    }

    private static BigDecimal decimal(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isNumber() ? value.decimalValue() : null;
    }

    private static FundamentalFigure.Kind kind(String name) {
        try {
            return FundamentalFigure.Kind.valueOf(name);
        } catch (IllegalArgumentException unknown) {
            return FundamentalFigure.Kind.CURRENT;
        }
    }

    private static DataAvailability availability(String name) {
        try {
            return DataAvailability.valueOf(name);
        } catch (IllegalArgumentException unknown) {
            return DataAvailability.UNAVAILABLE;
        }
    }

    private static AnalystRating.Recommendation recommendation(String name) {
        try {
            return AnalystRating.Recommendation.valueOf(name);
        } catch (IllegalArgumentException unknown) {
            return AnalystRating.Recommendation.OTHER;
        }
    }

    private static Trend trend(JsonNode node, String field) {
        try {
            return Trend.valueOf(node.path(field).asText(""));
        } catch (IllegalArgumentException missing) {
            return Trend.UNKNOWN;
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isTextual() && !value.asText().isBlank() ? value.asText() : null;
    }
}
