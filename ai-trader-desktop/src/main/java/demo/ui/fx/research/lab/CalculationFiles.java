package demo.ui.fx.research.lab;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.python.Calculation;
import com.aresstack.aitrader.application.python.CalculationStore;
import com.aresstack.aitrader.application.python.PythonReport;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** One file per calculation with its script, tables and charts, so that a result is still there after the next start. */
final class CalculationFiles implements CalculationStore {
    private static final int SCHEMA = 1;
    private static final Pattern NAME = Pattern.compile("(\\d{1,9})\\.json");
    private static final ObjectMapper JSON = VersionedJsonFile.mapper();
    /** Whole numbers come back as the long ones they were. */
    private static final ObjectReader PARTS = JSON.reader(DeserializationFeature.USE_LONG_FOR_INTS);

    private final Path folder;

    CalculationFiles(Path folder) {
        this.folder = folder;
    }

    @Override public List<Calculation> load() {
        List<Calculation> found = new ArrayList<>();
        if (!Files.isDirectory(folder)) return found;
        try (Stream<Path> files = Files.list(folder)) {
            for (Path file : files.sorted().toList()) {
                Matcher name = NAME.matcher(file.getFileName().toString());
                if (name.matches()) read(Integer.parseInt(name.group(1))).ifPresent(found::add);
            }
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
        return found;
    }

    @Override public void save(Calculation calculation) {
        PythonReport report = calculation.report();
        ObjectNode data = JSON.createObjectNode().put("title", calculation.title()).put("code", calculation.code())
                .put("by", calculation.by()).put("at", calculation.at().toString()).put("end", report.end().name())
                .put("error", report.error()).put("seconds", report.seconds()).put("cut", report.cut());
        data.set("place", JSON.valueToTree(report.place()));
        data.set("notes", JSON.valueToTree(report.notes()));
        data.set("origins", JSON.valueToTree(report.origins()));
        ArrayNode parts = data.putArray("parts");
        for (PythonReport.Part part : report.parts()) {
            String kind = switch (part) {
                case PythonReport.Text text -> "text";
                case PythonReport.Table table -> "table";
                case PythonReport.Picture picture -> "picture";
            };
            parts.addObject().set(kind, JSON.valueToTree(part));
        }
        file(calculation.number()).write(data);
    }

    @Override public void delete(int number) {
        Path file = file(number).file();
        try {
            Files.deleteIfExists(file);
            Files.deleteIfExists(file.resolveSibling(file.getFileName() + ".bak"));
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private Optional<Calculation> read(int number) {
        try {
            return file(number).read().map(data -> calculation(number, data));
        } catch (RuntimeException damaged) {
            return Optional.empty();
        }
    }

    private static Calculation calculation(int number, JsonNode data) {
        List<PythonReport.Part> parts = new ArrayList<>();
        for (JsonNode part : data.path("parts")) {
            if (part.has("text")) parts.add(part(part.get("text"), PythonReport.Text.class));
            else if (part.has("table")) parts.add(part(part.get("table"), PythonReport.Table.class));
            else if (part.has("picture")) parts.add(part(part.get("picture"), PythonReport.Picture.class));
        }
        PythonReport report = new PythonReport(PythonReport.End.valueOf(data.path("end").asText()), data.path("error").asText(),
                texts(data.path("place")), parts, texts(data.path("notes")), texts(data.path("origins")),
                data.path("seconds").asDouble(), data.path("cut").asBoolean());
        return new Calculation(number, data.path("title").asText(), data.path("code").asText(), data.path("by").asText(),
                Instant.parse(data.path("at").asText()), report);
    }

    private static <T extends PythonReport.Part> T part(JsonNode data, Class<T> kind) {
        try {
            return PARTS.forType(kind).readValue(data);
        } catch (IOException damaged) {
            throw new UncheckedIOException(damaged);
        }
    }

    private static List<String> texts(JsonNode list) {
        List<String> texts = new ArrayList<>();
        list.forEach(text -> texts.add(text.asText()));
        return texts;
    }

    private VersionedJsonFile file(int number) {
        return new VersionedJsonFile(folder.resolve(number + ".json"), SCHEMA, "1.0.0", null);
    }
}
