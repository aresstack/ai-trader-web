package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.news.story.NewsArchive;
import com.aresstack.aitrader.application.news.story.NewsReport;
import com.aresstack.aitrader.domain.news.NewsKind;
import com.aresstack.aitrader.domain.news.NewsLink;
import com.aresstack.aitrader.domain.news.NewsScope;
import com.aresstack.aitrader.domain.news.NewsTimePrecision;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Keeps the reports of the last months, one file for each day and one line for each report. Lines are only ever added,
 * so nothing is lost when the program ends in the middle of it; of two lines with the same id the later one holds.
 *
 * <p>The files stand in a folder {@code cache}: what the sources publish is not the user's own work and stays out of
 * the daily backup.
 */
final class NewsArchiveFiles implements NewsArchive {
    private static final String SUFFIX = ".jsonl";
    private static final System.Logger LOG = System.getLogger(NewsArchiveFiles.class.getName());
    private final ObjectMapper json = new ObjectMapper();
    private final Path folder;

    NewsArchiveFiles(Path folder) {
        this.folder = folder;
    }

    @Override public List<NewsReport> read(LocalDate day) {
        Path file = file(day);
        if (!Files.isRegularFile(file)) return List.of();
        Map<String, NewsReport> reports = new LinkedHashMap<>();
        try (BufferedReader lines = Files.newBufferedReader(file)) {
            for (String line = lines.readLine(); line != null; line = lines.readLine()) {
                if (line.isBlank()) continue;
                try {
                    NewsReport report = report(json.readTree(line));
                    reports.put(report.id(), report);
                } catch (IOException | RuntimeException damaged) {
                    // An unreadable line costs this one report.
                }
            }
        } catch (IOException | UncheckedIOException unreadable) {
            LOG.log(System.Logger.Level.WARNING, "Nachrichten vom " + day + " nicht vollständig gelesen", unreadable);
        }
        return List.copyOf(reports.values());
    }

    @Override public void add(LocalDate day, Collection<NewsReport> reports) {
        StringBuilder lines = new StringBuilder();
        for (NewsReport report : reports) lines.append(node(report)).append('\n');
        try {
            Files.createDirectories(folder);
            Files.writeString(file(day), lines, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException failure) {
            throw new UncheckedIOException("Nachrichten vom " + day + " nicht gespeichert", failure);
        }
    }

    @Override public void forgetBefore(LocalDate day) {
        if (!Files.isDirectory(folder)) return;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, "*" + SUFFIX)) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                try {
                    if (LocalDate.parse(name.substring(0, name.length() - SUFFIX.length())).isBefore(day)) Files.deleteIfExists(file);
                } catch (DateTimeException foreign) {
                    // Not one of these files.
                }
            }
        } catch (IOException failure) {
            LOG.log(System.Logger.Level.WARNING, "Alte Nachrichten nicht entfernt", failure);
        }
    }

    private Path file(LocalDate day) {
        return folder.resolve(day + SUFFIX);
    }

    private ObjectNode node(NewsReport report) {
        ObjectNode node = json.createObjectNode().put("id", report.id()).put("title", report.title());
        if (!report.teaser().isEmpty()) node.put("teaser", report.teaser());
        if (!report.language().isEmpty()) node.put("language", report.language());
        node.put("time", report.time().toString());
        if (report.precision() != NewsTimePrecision.EXACT) node.put("precision", report.precision().name());
        node.put("seen", report.seen().toString());
        if (report.kind() != NewsKind.NEWS) node.put("kind", report.kind().name());
        ArrayNode carriers = node.putArray("carriers");
        for (NewsReport.Carrier carrier : report.carriers()) {
            ObjectNode place = carriers.addObject().put("provider", carrier.provider()).put("item", carrier.item());
            if (!carrier.publisher().isEmpty()) place.put("publisher", carrier.publisher());
            if (!carrier.url().isEmpty()) place.put("url", carrier.url());
        }
        texts(node, "instruments", report.instruments());
        texts(node, "countries", report.countries());
        texts(node, "categories", report.categories());
        if (!report.links().isEmpty()) {
            ArrayNode links = node.putArray("links");
            for (NewsLink link : report.links()) links.addObject().put("scope", link.scope().name()).put("key", link.key()).put("certain", link.certain());
        }
        return node;
    }

    private static void texts(ObjectNode node, String name, List<String> values) {
        if (values.isEmpty()) return;
        ArrayNode array = node.putArray(name);
        values.forEach(array::add);
    }

    private static NewsReport report(JsonNode node) {
        List<NewsReport.Carrier> carriers = new ArrayList<>();
        for (JsonNode place : node.path("carriers")) {
            carriers.add(new NewsReport.Carrier(place.path("provider").asText(""), place.path("item").asText(""), place.path("publisher").asText(""),
                    place.path("url").asText("")));
        }
        List<NewsLink> links = new ArrayList<>();
        for (JsonNode link : node.path("links")) {
            links.add(new NewsLink(NewsScope.valueOf(link.path("scope").asText()), link.path("key").asText(""), link.path("certain").asBoolean(false)));
        }
        return new NewsReport(node.path("id").asText(), node.path("title").asText(), node.path("teaser").asText(""), node.path("language").asText(""),
                Instant.parse(node.path("time").asText()), NewsTimePrecision.valueOf(node.path("precision").asText(NewsTimePrecision.EXACT.name())),
                Instant.parse(node.path("seen").asText()), NewsKind.valueOf(node.path("kind").asText(NewsKind.NEWS.name())), carriers,
                texts(node.path("instruments")), links, texts(node.path("countries")), texts(node.path("categories")));
    }

    private static List<String> texts(JsonNode array) {
        List<String> values = new ArrayList<>();
        for (JsonNode value : array) values.add(value.asText());
        return values;
    }
}
