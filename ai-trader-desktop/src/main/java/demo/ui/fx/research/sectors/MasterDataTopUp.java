package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.domain.SecurityFundamentals;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Completes the company data of the members of a shown universe in the background, so market
 * capitalisation and industry appear without anybody opening each company. Deliberately slow:
 * one company at a time with a pause in between, only companies without a recent snapshot, a
 * limit per session, and it gives up for the session after a row of failures. It follows the
 * user's setting for automatic company data: with "manual only" it collects nothing.
 */
public final class MasterDataTopUp {
    static final Duration FRESH = Duration.ofDays(30);
    static final int GIVE_UP_AFTER = 5;
    static final int SESSION_LIMIT = 700;
    private static final int REPORT_EVERY = 10;

    private final SecurityInformation information;
    private final Clock clock;
    private final long pauseMillis;
    private final Runnable progress;
    private final Set<String> queue = new LinkedHashSet<>();
    private final Set<String> tried = ConcurrentHashMap.newKeySet();
    private Thread worker;
    private int failuresInARow;
    private int fetched;
    private volatile boolean stopped;

    /** @param progress called off the FX thread whenever new data is worth showing */
    public MasterDataTopUp(SecurityInformation information, Clock clock, long pauseMillis, Runnable progress) {
        this.information = information;
        this.clock = clock;
        this.pauseMillis = pauseMillis;
        this.progress = progress;
    }

    /** Ask for these companies; those with a recent snapshot or already tried in this session are skipped. */
    public synchronized void want(Collection<String> isins) {
        if (stopped) return;
        for (String isin : isins) {
            // The user's setting for automatic company data decides first: manual only means nothing is collected here.
            if (tried.contains(isin) || fresh(isin) || !information.fundamentalsStale(isin)) continue;
            queue.add(isin);
        }
        if (!queue.isEmpty() && (worker == null || !worker.isAlive())) {
            worker = new Thread(this::run, "sector-master-data");
            worker.setDaemon(true);
            worker.start();
        }
    }

    public boolean stopped() {
        return stopped;
    }

    /** Whether company data is still being read in the background. */
    public synchronized boolean working() {
        return !stopped && worker != null && worker.isAlive();
    }

    synchronized int waiting() {
        return queue.size();
    }

    private boolean fresh(String isin) {
        return information.fundamentals(isin).map(SecurityFundamentals::collectedAt)
                .filter(at -> at.plus(FRESH).isAfter(Instant.now(clock))).isPresent();
    }

    private synchronized String next() {
        Iterator<String> iterator = queue.iterator();
        if (!iterator.hasNext()) return null;
        String isin = iterator.next();
        iterator.remove();
        return isin;
    }

    private void run() {
        int sinceReport = 0;
        for (String isin = next(); isin != null && !stopped; isin = next()) {
            // The setting may have changed since the company was queued: "manual only" stops the work at once.
            if (!information.fundamentalsStale(isin)) continue;
            tried.add(isin);
            boolean ok;
            try {
                Instant before = information.fundamentals(isin).map(SecurityFundamentals::collectedAt).orElse(null);
                SecurityFundamentals snapshot = information.refreshFundamentals(isin);
                // A failed collection hands back the snapshot kept from before; only a new one counts as success.
                ok = snapshot != null && snapshot.available() && !snapshot.collectedAt().equals(before);
            } catch (RuntimeException failure) {
                ok = false;
            }
            fetched++;
            failuresInARow = ok ? 0 : failuresInARow + 1;
            if (ok && ++sinceReport >= REPORT_EVERY) {
                sinceReport = 0;
                progress.run();
            }
            if (failuresInARow >= GIVE_UP_AFTER || fetched >= SESSION_LIMIT) {
                // The provider is not reachable this way right now; do not keep knocking.
                stopped = true;
                synchronized (this) {
                    queue.clear();
                }
                break;
            }
            try {
                Thread.sleep(pauseMillis);
            } catch (InterruptedException interrupted) {
                return;
            }
        }
        if (sinceReport > 0) progress.run();
    }
}
