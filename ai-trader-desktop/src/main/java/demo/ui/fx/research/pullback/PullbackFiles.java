package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.pullback.CauseResearch;
import com.aresstack.aitrader.application.pullback.PullbackStore;
import com.aresstack.aitrader.domain.pullback.PullbackMark;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.PullbackUniverse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * What the radar keeps on this computer: the falls the user marked, one small file for each fall whose
 * reports were collected, and how the window was left. What cannot be read counts as not there.
 */
final class PullbackFiles implements PullbackStore {
    private static final System.Logger LOG = System.getLogger(PullbackFiles.class.getName());
    private static final String CONTRACT = "pullback/1";
    /** Longer than any fall is looked back at. */
    private static final Duration REPORTS_KEPT = Duration.ofDays(150);

    /**
     * How the window was left.
     *
     * @param universe  the user's choice; empty follows the time of day
     * @param smallest  falls smaller than this many percent are not listed
     * @param dismissed whether dismissed falls stay in the list
     * @param beside    share of the window the list takes beside the detail
     * @param above     the same where the list stands above the detail
     * @param reviewed  when the user last looked at what became of the marked falls; null for never
     */
    record Choices(Optional<PullbackUniverse> universe, PullbackSpan span, double smallest, boolean dismissed, double beside, double above, LocalDate reviewed) {
        private static final double BESIDE = 0.56, ABOVE = 0.4;
        static final Choices STANDARD = new Choices(Optional.empty(), PullbackSpan.TODAY, 0, false, BESIDE, ABOVE, null);

        Choices {
            smallest = Math.max(0, Math.min(50, smallest));
            beside = beside < 0.15 || beside > 0.85 ? BESIDE : beside;
            above = above < 0.15 || above > 0.85 ? ABOVE : above;
        }

        Choices with(Optional<PullbackUniverse> chosen) {
            return new Choices(chosen, span, smallest, dismissed, beside, above, reviewed);
        }

        Choices with(PullbackSpan chosen) {
            return new Choices(universe, chosen, smallest, dismissed, beside, above, reviewed);
        }

        Choices withSmallest(double chosen) {
            return new Choices(universe, span, chosen, dismissed, beside, above, reviewed);
        }

        Choices withDismissed(boolean chosen) {
            return new Choices(universe, span, smallest, chosen, beside, above, reviewed);
        }

        Choices withBeside(double chosen) {
            return new Choices(universe, span, smallest, dismissed, chosen, above, reviewed);
        }

        Choices withAbove(double chosen) {
            return new Choices(universe, span, smallest, dismissed, beside, chosen, reviewed);
        }

        Choices reviewed(LocalDate day) {
            return new Choices(universe, span, smallest, dismissed, beside, above, day);
        }
    }

    private final Path reports;
    private final VersionedJsonFile marks;
    private final VersionedJsonFile choices;
    private Choices current;

    PullbackFiles(Path folder) {
        reports = folder.resolve("reasons");
        marks = new VersionedJsonFile(folder.resolve("marks.json"), 1, CONTRACT, null);
        choices = new VersionedJsonFile(folder.resolve("window.json"), 1, CONTRACT, null);
    }

    private static ObjectMapper mapper() {
        return VersionedJsonFile.mapper();
    }

    // ---- marks

    @Override public List<PullbackMark> marks() {
        List<PullbackMark> read = new ArrayList<>();
        marks.read().ifPresent(data -> data.path("marks").forEach(entry -> one(entry, PullbackMark.class).ifPresent(read::add)));
        return read;
    }

    @Override public void saveMarks(List<PullbackMark> changed) {
        ObjectNode data = mapper().createObjectNode();
        ArrayNode entries = data.putArray("marks");
        changed.forEach(mark -> entries.add(mapper().valueToTree(mark)));
        write(marks, data);
    }

    // ---- reports about falls

    @Override public Optional<CauseResearch> research(String isin, LocalDate fallDay) {
        return file(isin, fallDay).read().flatMap(data -> one(data, CauseResearch.class));
    }

    @Override public void saveResearch(String isin, LocalDate fallDay, CauseResearch research) {
        write(file(isin, fallDay), mapper().valueToTree(research));
    }

    private VersionedJsonFile file(String isin, LocalDate day) {
        return new VersionedJsonFile(reports.resolve(isin.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "") + "-" + day + ".json"), 1, CONTRACT, null);
    }

    /** Falls nobody asks about any more. Blocking; called once after the start. */
    void forgetOld(Instant now) {
        if (!Files.isDirectory(reports)) return;
        Instant limit = now.minus(REPORTS_KEPT);
        try (DirectoryStream<Path> files = Files.newDirectoryStream(reports)) {
            for (Path file : files) if (Files.getLastModifiedTime(file).toInstant().isBefore(limit)) Files.deleteIfExists(file);
        } catch (IOException | RuntimeException unreadable) {
            LOG.log(System.Logger.Level.DEBUG, "Old reports stay", unreadable);
        }
    }

    // ---- how the window was left

    synchronized Choices choices() {
        if (current == null) {
            current = choices.read().map(data -> new Choices(PullbackUniverse.of(data.path("universe").asText("")),
                    PullbackSpan.of(data.path("span").asText("")).orElse(PullbackSpan.TODAY), data.path("smallest").asDouble(0), data.path("dismissed").asBoolean(false),
                    data.path("beside").asDouble(0), data.path("above").asDouble(0), day(data.path("reviewed").asText("")))).orElse(Choices.STANDARD);
        }
        return current;
    }

    synchronized void save(Choices changed) {
        if (changed.equals(choices())) return;
        current = changed;
        write(choices, mapper().createObjectNode().put("universe", changed.universe().map(PullbackUniverse::id).orElse("")).put("span", changed.span().id())
                .put("smallest", changed.smallest()).put("dismissed", changed.dismissed()).put("beside", changed.beside()).put("above", changed.above())
                .put("reviewed", changed.reviewed() == null ? "" : changed.reviewed().toString()));
    }

    private static LocalDate day(String text) {
        try {
            return text.isBlank() ? null : LocalDate.parse(text);
        } catch (java.time.DateTimeException unreadable) {
            return null;
        }
    }

    // ---- reading and writing

    private static <T> Optional<T> one(JsonNode data, Class<T> type) {
        try {
            return Optional.ofNullable(mapper().treeToValue(data, type));
        } catch (IOException | RuntimeException unreadable) {
            LOG.log(System.Logger.Level.DEBUG, "An entry is left out", unreadable);
            return Optional.empty();
        }
    }

    private static void write(VersionedJsonFile file, JsonNode data) {
        try {
            file.write(data);
        } catch (RuntimeException unwritable) {
            LOG.log(System.Logger.Level.WARNING, "Rücksetzer: " + file.file().getFileName() + " konnte nicht gespeichert werden.", unwritable);
        }
    }
}
