package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.events.EventCoverage;
import com.aresstack.aitrader.application.events.EventStore;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import demo.ui.fx.workspace.AtomicFiles;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * The calendar's observations in one JSON file under the data directory. Every observation is
 * kept with its source and the time AiTrader came to know it, in the order it was recorded, so the
 * history of moved dates survives a restart. An unreadable file is set aside, never overwritten blindly.
 */
public final class JsonEventStore implements EventStore {
    private static final int SCHEMA = 1;
    private final Path file;
    /** Without indentation: a year of reports of every listed company is a large file. */
    private final ObjectMapper json = new ObjectMapper();

    public JsonEventStore(Path file) {
        this.file = file;
    }

    @Override public synchronized Data load() {
        if (!Files.isRegularFile(file)) return Data.empty();
        try {
            JsonNode root = json.readTree(file.toFile());
            List<MarketEvent> observations = new ArrayList<>();
            for (JsonNode node : root.path("observations")) {
                try {
                    observations.add(readEvent(node));
                } catch (RuntimeException skipped) {
                    // One unreadable entry does not cost the rest of the calendar.
                }
            }
            List<EventCoverage> coverage = new ArrayList<>();
            for (JsonNode node : root.path("coverage")) {
                try {
                    Set<EventKind> kinds = EnumSet.noneOf(EventKind.class);
                    for (JsonNode kind : node.path("kinds")) kinds.add(EventKind.valueOf(kind.asText()));
                    coverage.add(new EventCoverage(node.path("source").asText(), kinds, LocalDate.parse(node.path("from").asText()),
                            LocalDate.parse(node.path("to").asText()), Instant.parse(node.path("observedAt").asText())));
                } catch (RuntimeException skipped) {
                    // Coverage is a hint; a broken entry only means the hint is missing.
                }
            }
            return new Data(observations, coverage);
        } catch (IOException | RuntimeException failure) {
            try {
                Files.move(file, file.resolveSibling(file.getFileName() + ".unreadable"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {
                // The next save replaces the file; the calendar starts empty either way.
            }
            return Data.empty();
        }
    }

    @Override public synchronized void save(Data data) {
        ObjectNode root = json.createObjectNode();
        root.put("schemaVersion", SCHEMA);
        ArrayNode observations = root.putArray("observations");
        for (MarketEvent event : data.observations()) writeEvent(observations.addObject(), event);
        ArrayNode coverage = root.putArray("coverage");
        for (EventCoverage entry : data.coverage()) {
            ObjectNode node = coverage.addObject().put("source", entry.source()).put("from", entry.from().toString())
                    .put("to", entry.to().toString()).put("observedAt", entry.observedAt().toString());
            ArrayNode kinds = node.putArray("kinds");
            entry.kinds().forEach(kind -> kinds.add(kind.name()));
        }
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            json.writeValue(temporary.toFile(), root);
            AtomicFiles.replace(temporary, file);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static void writeEvent(ObjectNode node, MarketEvent event) {
        node.put("kind", event.kind().name()).put("status", event.status().name()).put("period", event.period());
        ObjectNode subject = node.putObject("subject");
        subject.put("symbol", event.subject().symbol()).put("isin", event.subject().isin()).put("name", event.subject().name())
                .put("sector", event.subject().sector()).put("industry", event.subject().industry())
                .put("marketCapCurrency", event.subject().marketCapCurrency()).put("country", event.subject().country());
        number(subject, "marketCap", event.subject().marketCap());
        ObjectNode timing = node.putObject("timing");
        if (event.timing().date() != null) timing.put("date", event.timing().date().toString());
        timing.put("phase", event.timing().phase().name()).put("zone", event.timing().marketZone().getId()).put("rawText", event.timing().rawText());
        if (event.timing().exactTime() != null) timing.put("time", event.timing().exactTime().toString());
        node.putObject("source").put("name", event.source().name()).put("url", event.source().url())
                .put("observedAt", event.source().observedAt().toString());
        if (event.details() instanceof EventDetails.Earnings earnings) {
            ObjectNode details = node.putObject("earnings").put("currency", earnings.currency());
            number(details, "epsEstimate", earnings.epsEstimate());
            number(details, "epsActual", earnings.epsActual());
            number(details, "revenueEstimate", earnings.revenueEstimate());
            number(details, "revenueActual", earnings.revenueActual());
            number(details, "reaction", earnings.reaction());
        } else if (event.details() instanceof EventDetails.Dividend dividend) {
            number(node.putObject("dividend").put("currency", dividend.currency()), "amount", dividend.amount());
        } else if (event.details() instanceof EventDetails.Economic economic) {
            ObjectNode details = node.putObject("economic").put("title", economic.title());
            reading(details, "previous", economic.previous());
            reading(details, "consensus", economic.consensus());
            reading(details, "actual", economic.actual());
        }
    }

    private static void number(ObjectNode node, String name, BigDecimal value) {
        if (value != null) node.put(name, value.toPlainString());
    }

    private static void reading(ObjectNode node, String name, EventDetails.Reading reading) {
        if (reading != null) {
            node.putObject(name).put("value", reading.value().toPlainString()).put("unit", reading.unit()).put("period", reading.period());
        }
    }

    private static MarketEvent readEvent(JsonNode node) {
        JsonNode subjectNode = node.path("subject");
        EventSubject subject = new EventSubject(subjectNode.path("symbol").asText(), subjectNode.path("isin").asText(),
                subjectNode.path("name").asText(), subjectNode.path("sector").asText(), subjectNode.path("industry").asText(),
                decimal(subjectNode, "marketCap"), subjectNode.path("marketCapCurrency").asText(), subjectNode.path("country").asText());
        JsonNode timingNode = node.path("timing");
        EventTiming timing = new EventTiming(timingNode.hasNonNull("date") ? LocalDate.parse(timingNode.get("date").asText()) : null,
                MarketPhase.valueOf(timingNode.path("phase").asText("UNKNOWN")), ZoneId.of(timingNode.path("zone").asText("America/New_York")),
                timingNode.hasNonNull("time") ? LocalTime.parse(timingNode.get("time").asText()) : null, timingNode.path("rawText").asText());
        JsonNode sourceNode = node.path("source");
        EventSource source = new EventSource(sourceNode.path("name").asText(), sourceNode.path("url").asText(),
                Instant.parse(sourceNode.path("observedAt").asText()));
        EventDetails details = EventDetails.NONE;
        if (node.has("earnings")) {
            JsonNode value = node.get("earnings");
            details = new EventDetails.Earnings(decimal(value, "epsEstimate"), decimal(value, "epsActual"), decimal(value, "revenueEstimate"),
                    decimal(value, "revenueActual"), value.path("currency").asText(), decimal(value, "reaction"));
        } else if (node.has("dividend")) {
            details = new EventDetails.Dividend(decimal(node.get("dividend"), "amount"), node.get("dividend").path("currency").asText());
        } else if (node.has("economic")) {
            JsonNode value = node.get("economic");
            details = new EventDetails.Economic(value.path("title").asText(), readReading(value, "previous"), readReading(value, "consensus"),
                    readReading(value, "actual"));
        }
        return new MarketEvent(EventKind.valueOf(node.path("kind").asText()), subject, timing,
                EventStatus.valueOf(node.path("status").asText("UNKNOWN")), source, node.path("period").asText(), details);
    }

    private static BigDecimal decimal(JsonNode node, String name) {
        return node.hasNonNull(name) ? new BigDecimal(node.get(name).asText()) : null;
    }

    private static EventDetails.Reading readReading(JsonNode node, String name) {
        if (!node.hasNonNull(name)) return null;
        JsonNode value = node.get(name);
        return new EventDetails.Reading(new BigDecimal(value.path("value").asText()), value.path("unit").asText(), value.path("period").asText());
    }
}
