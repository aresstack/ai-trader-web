package demo.ui.fx.research.volatility;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.volatility.ExpectedDiary;
import com.aresstack.aitrader.domain.statistics.VolatilityPoint;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

/** The {@link ExpectedDiary} on disk, one value per security and day; nobody could deliver them again. */
final class DiaryFile implements ExpectedDiary {
    /** A year to compare with and some room for days nobody looked. */
    private static final int KEPT_DAYS = 800;

    private final VersionedJsonFile file;
    private final Executor worker;
    private final Map<String, TreeMap<LocalDate, Double>> days = new TreeMap<>();

    DiaryFile(Path path, Executor worker) {
        this.file = new VersionedJsonFile(path, 1, "1.0.0", null);
        this.worker = worker;
        file.read().ifPresent(node -> node.fields().forEachRemaining(security -> {
            TreeMap<LocalDate, Double> course = new TreeMap<>();
            security.getValue().fields().forEachRemaining(day -> course.put(LocalDate.parse(day.getKey()), day.getValue().asDouble()));
            days.put(security.getKey(), course);
        }));
    }

    @Override public synchronized void note(String isin, LocalDate day, double volatility) {
        TreeMap<LocalDate, Double> course = days.computeIfAbsent(isin.toUpperCase(Locale.ROOT), key -> new TreeMap<>());
        double rounded = Math.round(volatility * 10_000) / 10_000.0;
        if (Double.valueOf(rounded).equals(course.put(day, rounded))) return;
        course.headMap(day.minusDays(KEPT_DAYS)).clear();
        try {
            worker.execute(this::save);
        } catch (RejectedExecutionException ending) {
            save();
        }
    }

    @Override public synchronized List<VolatilityPoint> course(String isin) {
        return days.getOrDefault(isin.toUpperCase(Locale.ROOT), new TreeMap<>()).entrySet().stream()
                .map(day -> new VolatilityPoint(day.getKey(), day.getValue())).toList();
    }

    private synchronized void save() {
        ObjectNode node = VersionedJsonFile.mapper().createObjectNode();
        days.forEach((isin, course) -> {
            ObjectNode security = node.putObject(isin);
            course.forEach((day, value) -> security.put(day.toString(), value));
        });
        file.write(node);
    }
}
