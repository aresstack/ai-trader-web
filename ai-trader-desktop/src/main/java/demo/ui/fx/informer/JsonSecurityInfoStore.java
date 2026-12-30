package demo.ui.fx.informer;

import com.aresstack.aitrader.application.company.AnalystLists;
import com.aresstack.aitrader.application.company.FigureNames;
import com.aresstack.aitrader.application.port.SecurityInfoStore;
import com.aresstack.aitrader.domain.AnalystConsensus;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.AnalystReport;
import com.aresstack.aitrader.domain.CompanyProfile;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.DividendRecord;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.HouseComparison;
import com.aresstack.aitrader.domain.HouseRecord;
import com.aresstack.aitrader.domain.InfoSection;
import com.aresstack.aitrader.domain.OtherCall;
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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * JSON files under the data directory: one immutable snapshot per collection under
 * {@code informer/fundamentals/<ISIN>/} and {@code informer/analysts/<ISIN>/}. Nothing is
 * overwritten; every snapshot carries its collection time, source, availability and whether an
 * authorised session was used. Values are stored as the provider showed them plus the parsed number.
 * Only ratings that say the same as the ones read before take their place: an alarm has them read every hour.
 * The reports behind single ratings lie in {@code informer/reports/<ISIN>.json}, and what is known of
 * the research houses in {@code informer/houses.json}; both hold the present state.
 */
public final class JsonSecurityInfoStore implements SecurityInfoStore {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
    /** Older reports than these nobody opens again; the list of calls itself does not go back further. */
    private static final int REPORTS = 80;
    private final Path root;
    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    /** Asked for with every look at a share's ratings. */
    private final Map<String, List<AnalystReport>> reports = new HashMap<>();

    public JsonSecurityInfoStore(Path root) {
        this.root = root;
    }

    // ── Fundamentals ───────────────────────────────────────────

    @Override public synchronized Optional<SecurityFundamentals> latestFundamentals(String isin) {
        return latest(root.resolve("fundamentals").resolve(isin.toUpperCase()), this::readFundamentals);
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
        return latest(root.resolve("analysts").resolve(isin.toUpperCase()), this::readAnalysts);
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
        Path directory = root.resolve("analysts").resolve(snapshot.isin().toUpperCase());
        Optional<Path> before = newestFirst(directory).stream().findFirst().filter(file -> says(file, node));
        append(directory, snapshot.collectedAt(), node);
        before.ifPresent(JsonSecurityInfoStore::delete);
    }

    /** Whether a stored snapshot differs from this one in nothing but the time it was read. */
    private boolean says(Path file, ObjectNode node) {
        try {
            return timeless(Files.readString(file)).equals(timeless(json.writeValueAsString(node)));
        } catch (IOException unreadable) {
            return false;
        }
    }

    private static String timeless(String snapshot) {
        return snapshot.replaceFirst("\"collectedAt\" : \"[^\"]*\"", "");
    }

    private static void delete(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException held) {
            // One snapshot too many does no harm.
        }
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

    // ── Behind the ratings ─────────────────────────────────────

    @Override public synchronized List<AnalystReport> reports(String isin) {
        return reports.computeIfAbsent(isin.toUpperCase(), this::readReports);
    }

    @Override public synchronized void keepReport(String isin, AnalystReport report) {
        List<AnalystReport> kept = new ArrayList<>(reports(isin));
        kept.removeIf(other -> other.title().equals(report.title()) && Objects.equals(other.date(), report.date()));
        kept.add(report);
        kept.sort(Comparator.comparing(AnalystReport::date, Comparator.nullsFirst(Comparator.naturalOrder())).reversed());
        List<AnalystReport> now = List.copyOf(kept.subList(0, Math.min(kept.size(), REPORTS)));
        ObjectNode node = json.createObjectNode().put("schemaVersion", 1).put("isin", isin.toUpperCase());
        ArrayNode written = node.putArray("reports");
        for (AnalystReport one : now) {
            ObjectNode entry = written.addObject().put("title", one.title()).put("text", one.text()).put("disclosure", one.disclosure())
                    .put("source", one.source()).put("collectedAt", one.collectedAt().toString());
            if (one.date() != null) entry.put("date", one.date().toString());
            if (one.time() != null) entry.put("time", one.time().toString());
            writeHouse(entry.putObject("house"), one.house());
        }
        write(root.resolve("reports").resolve(isin.toUpperCase() + ".json"), node);
        reports.put(isin.toUpperCase(), now);
    }

    private List<AnalystReport> readReports(String isin) {
        Path file = root.resolve("reports").resolve(isin + ".json");
        if (!Files.isRegularFile(file)) return List.of();
        List<AnalystReport> read = new ArrayList<>();
        try {
            for (JsonNode entry : json.readTree(Files.readString(file)).path("reports")) {
                read.add(new AnalystReport(entry.path("title").asText(""), entry.path("text").asText(""), entry.path("disclosure").asText(""),
                        entry.path("source").asText(""), day(entry, "date"), entry.path("time").isTextual() ? LocalTime.parse(entry.path("time").asText()) : null,
                        readHouse(entry.path("house")), Instant.parse(entry.path("collectedAt").asText())));
            }
        } catch (IOException | RuntimeException failure) {
            // What cannot be read is fetched again when somebody asks for it.
            return List.copyOf(read);
        }
        return List.copyOf(read);
    }

    @Override public synchronized HouseComparison houses() {
        Path file = root.resolve("houses.json");
        if (!Files.isRegularFile(file)) return HouseComparison.NONE;
        try {
            JsonNode node = json.readTree(Files.readString(file));
            List<HouseRecord> houses = new ArrayList<>();
            node.path("houses").forEach(entry -> houses.add(readHouse(entry)));
            return new HouseComparison(houses, node.path("explanation").asText(""));
        } catch (IOException | RuntimeException failure) {
            return HouseComparison.NONE;
        }
    }

    @Override public synchronized void keepHouses(HouseComparison houses) {
        ObjectNode node = json.createObjectNode().put("schemaVersion", 1).put("explanation", houses.explanation());
        ArrayNode written = node.putArray("houses");
        houses.houses().forEach(house -> writeHouse(written.addObject(), house));
        write(root.resolve("houses.json"), node);
    }

    private static void writeHouse(ObjectNode node, HouseRecord house) {
        node.put("name", house.name());
        if (house.forecasts() != null) node.put("forecasts", house.forecasts());
        if (house.hitRate() != null) node.put("hitRate", house.hitRate());
        if (house.collectedAt() != null) node.put("collectedAt", house.collectedAt().toString());
        ArrayNode others = node.putArray("others");
        for (OtherCall call : house.others()) {
            ObjectNode entry = others.addObject().put("share", call.share()).put("code", call.code()).put("recommendation", call.recommendation().name())
                    .put("currency", call.currency()).put("title", call.title()).put("link", call.link());
            if (call.date() != null) entry.put("date", call.date().toString());
            if (call.target() != null) entry.put("target", call.target());
        }
    }

    private static HouseRecord readHouse(JsonNode node) {
        List<OtherCall> others = new ArrayList<>();
        for (JsonNode call : node.path("others")) {
            others.add(new OtherCall(day(call, "date"), call.path("share").asText(""), call.path("code").asText(""), recommendation(call.path("recommendation").asText("")),
                    decimal(call, "target"), call.path("currency").asText(""), call.path("title").asText(""), call.path("link").asText("")));
        }
        return new HouseRecord(node.path("name").asText(""), node.path("forecasts").isInt() ? node.path("forecasts").asInt() : null, decimal(node, "hitRate"), others,
                node.path("collectedAt").isTextual() ? Instant.parse(node.path("collectedAt").asText()) : null);
    }

    private static LocalDate day(JsonNode node, String field) {
        return node.path(field).isTextual() ? LocalDate.parse(node.path(field).asText()) : null;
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
        return newestFirst(directory).stream().map(reader).flatMap(Optional::stream).sorted(order).toList();
    }

    /** The newest snapshot that can be read; the older ones are not even opened. */
    private static <T> Optional<T> latest(Path directory, Function<Path, Optional<T>> reader) {
        return newestFirst(directory).stream().map(reader).flatMap(Optional::stream).findFirst();
    }

    /** By their names, which begin with the time; of the same second "…Z-2" is newer than "…Z-1" and that than "…Z". */
    private static List<Path> newestFirst(Path directory) {
        if (!Files.isDirectory(directory)) return List.of();
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(file -> file.getFileName().toString().endsWith(".json"))
                    .sorted(Comparator.comparing(JsonSecurityInfoStore::stamp).thenComparing(JsonSecurityInfoStore::number).reversed()).toList();
        } catch (IOException failure) {
            return List.of();
        }
    }

    private static String stamp(Path file) {
        return file.getFileName().toString().split("[-.]", 2)[0];
    }

    private static int number(Path file) {
        String[] parts = file.getFileName().toString().split("[-.]");
        return parts.length > 2 && parts[1].matches("\\d{1,6}") ? Integer.parseInt(parts[1]) : 0;
    }

    private void append(Path directory, Instant collectedAt, ObjectNode node) {
        Path file = directory.resolve(STAMP.format(collectedAt) + ".json");
        int suffix = 1;
        while (Files.exists(file)) file = directory.resolve(STAMP.format(collectedAt) + "-" + suffix++ + ".json");
        write(file, node);
    }

    private void write(Path file, ObjectNode node) {
        try {
            Files.createDirectories(file.getParent());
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
