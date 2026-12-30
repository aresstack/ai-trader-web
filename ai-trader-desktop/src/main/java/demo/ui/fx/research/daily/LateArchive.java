package demo.ui.fx.research.daily;

import com.aresstack.aitrader.adapter.warehouse.H2DailyReports;
import com.aresstack.aitrader.application.daily.DailyReportStore;
import com.aresstack.aitrader.domain.briefing.daily.DailyReport;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.management.Query;

/**
 * The archive on disk, opened on another thread so that the start of the program does not wait for it. Whoever asks earlier
 * waits for the rest only, so ask from a worker thread.
 */
final class LateArchive implements DailyReportStore, AutoCloseable {
    private static final Logger LOG = Logger.getLogger(LateArchive.class.getName());

    private final CompletableFuture<DailyReportStore> opening;

    /**
     * @param opened told once the archive is open, e.g. to name it to the daily backup
     * @param failed told when it cannot be opened; reports are then kept until the program ends
     */
    LateArchive(Path folder, Executor worker, Consumer<H2DailyReports> opened, Runnable failed) {
        opening = CompletableFuture.supplyAsync(() -> {
            try {
                H2DailyReports archive = H2DailyReports.open(folder);
                opened.accept(archive);
                return archive;
            } catch (RuntimeException | LinkageError failure) {
                LOG.log(Level.WARNING, "Das Archiv der Tagesberichte ist nicht geöffnet.", failure);
                failed.run();
                return DailyReportStore.inMemory();
            }
        }, worker);
    }

    @Override public void save(DailyReport report) {
        opening.join().save(report);
    }

    @Override public Optional<DailyReport> find(String id) {
        return opening.join().find(id);
    }

    @Override public List<DailyReport> list(Query query) {
        return opening.join().list(query);
    }

    @Override public void close() throws Exception {
        if (opening.join() instanceof AutoCloseable archive) archive.close();
    }
}
