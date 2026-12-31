package com.aresstack.aitrader.adapter.warehouse;

import com.aresstack.aitrader.application.evidence.EvidenceResults;
import com.aresstack.aitrader.application.evidence.ShareSignals;
import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.evidence.Verdict;
import com.aresstack.aitrader.domain.evidence.WarrantOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class H2EvidenceStoreTest {
    @TempDir Path folder;

    private static ShareSignals share(String isin, long stamp) {
        return new ShareSignals(isin, "Beispiel " + isin, "us", stamp, new int[] {20_000, 20_001, 20_004}, new float[] {10.5f, 11, 12},
                new float[] {10.75f, 11.5f, 11.25f}, new byte[] {0, 1, 3}, Map.of("pattern/hammer", new int[] {0, 2}, "pullback/day-loss-3", new int[] {1}));
    }

    private static EvidenceResults results(int cases) {
        EvidenceSubject hammer = new EvidenceSubject("pattern/hammer", EvidenceFamily.CANDLE_PATTERN, "Hammer", Expectation.HIGHER, "Eine Regel.");
        List<Outcome> outcomes = List.of(
                new Outcome(1, cases, 9, 0.1, 0.05, 51, 0.04, 50.5, -0.1, 0.22, 0.05, 20, 0.02, Verdict.NO_DIFFERENCE)
                        .with(new WarrantOutcome(cases - 4, -1.8, 43.5, -3.1, 41)),
                new Outcome(10, 1, 1, 1.5, 1.5, 100, 0.4, 52, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, 0.3, 0, 0, Verdict.TOO_FEW));
        LocalDate day = LocalDate.of(2026, 12, 29);
        return new EvidenceResults("rules-1", Instant.parse("2026-12-30T04:00:00Z"), 12, day, Map.of(Situation.Market.US, Situation.Phase.RISING),
                List.of(new EvidenceReport(hammer, Situation.ANY, 12, day.minusYears(3), day.minusYears(1), day, 0.7, outcomes),
                        new EvidenceReport(hammer, new Situation(Situation.Market.US, Situation.Trend.UP, null), 12, day.minusYears(3),
                                day.minusYears(1), day, 0.7, outcomes)));
    }

    @Test void everythingIsThereAgainAfterARestart() {
        try (H2EvidenceStore store = H2EvidenceStore.open(folder)) {
            assertTrue(store.results().isEmpty());
            store.save("rules-1", share("DEMO1", 7));
            store.save("rules-1", share("DEMO2", 8));
            store.publish(results(214));
        }
        try (H2EvidenceStore store = H2EvidenceStore.open(folder)) {
            assertEquals(Map.of("us/DEMO1", 7L, "us/DEMO2", 8L), store.stamps("rules-1"));
            EvidenceResults read = store.results().orElseThrow();
            EvidenceResults written = results(214);
            assertEquals(written.phases(), read.phases());
            assertEquals(written.measuredAt(), read.measuredAt());
            assertEquals(Set.copyOf(written.reports()), Set.copyOf(read.reports()));
            List<ShareSignals> shares = new ArrayList<>();
            store.read("rules-1", shares::add);
            assertEquals(2, shares.size());
            ShareSignals share = shares.stream().filter(one -> one.isin().equals("DEMO1")).findFirst().orElseThrow();
            assertEquals("Beispiel DEMO1", share.name());
            assertArrayEquals(new int[] {20_000, 20_001, 20_004}, share.days());
            assertArrayEquals(new float[] {10.75f, 11.5f, 11.25f}, share.close());
            assertArrayEquals(new byte[] {0, 1, 3}, share.trend());
            assertArrayEquals(new int[] {0, 2}, share.signals().get("pattern/hammer"));
            ShareSignals single = store.share("rules-1", "us/DEMO2").orElseThrow();
            assertEquals(8, single.stamp());
            assertArrayEquals(new int[] {1}, single.signals().get("pullback/day-loss-3"));
            assertTrue(store.share("rules-2", "us/DEMO2").isEmpty(), "worked through by other rules");
            assertTrue(store.share("rules-1", "de/DEMO2").isEmpty());
        }
    }

    /** A window that closes and a measurement that is stopped both call off what reads for them. */
    @Test void aReaderThatIsCalledOffLeavesTheStoreUsable() {
        try (H2EvidenceStore store = H2EvidenceStore.open(folder)) {
            for (int i = 0; i < 600; i++) store.save("rules-1", share("DEMO" + i, i));
            store.publish(results(214));
        }
        try (H2EvidenceStore store = H2EvidenceStore.open(folder)) {
            Thread.currentThread().interrupt();
            try {
                assertEquals(600, store.stamps("rules-1").size());
                assertTrue(store.results().isPresent());
            } finally {
                assertTrue(Thread.interrupted(), "whoever called the reader off is still heard");
            }
            store.save("rules-1", share("DEMO", 1));
            assertEquals(601, store.stamps("rules-1").size());
        }
    }

    @Test void aShareAndAMeasurementReplaceTheirPredecessors() {
        try (H2EvidenceStore store = H2EvidenceStore.inMemory("replace")) {
            store.save("rules-1", share("DEMO1", 7));
            store.save("rules-1", share("DEMO1", 9));
            assertEquals(Map.of("us/DEMO1", 9L), store.stamps("rules-1"));
            store.publish(results(100));
            store.publish(results(101));
            assertEquals(101, store.results().orElseThrow().reports().get(0).outcomes().get(0).cases());
        }
    }

    /** A program from before the warrants left its file: its results are good until the new ones are there, and no share is lost. */
    @Test void resultsWithoutWarrantsStayReadable() throws SQLException {
        try (H2EvidenceStore store = H2EvidenceStore.open(folder)) {
            store.save("rules-1", share("DEMO1", 7));
            store.publish(results(214));
        }
        try (Connection older = DriverManager.getConnection("jdbc:h2:file:" + folder.toAbsolutePath().resolve("evidence"), "sa", "");
             Statement statement = older.createStatement()) {
            for (String column : List.of("cases", "mean", "gains", "usual_mean", "usual_gains")) statement.execute("ALTER TABLE outcome DROP COLUMN warrant_" + column);
            statement.execute("UPDATE schema_version SET version = 1");
        }
        try (H2EvidenceStore store = H2EvidenceStore.open(folder)) {
            assertEquals(Map.of("us/DEMO1", 7L), store.stamps("rules-1"));
            Outcome before = store.results().orElseThrow().reports().get(0).outcomes().get(0);
            assertEquals(214, before.cases());
            assertTrue(before.warrant().isEmpty());
            store.publish(results(215));
            assertEquals(211, store.results().orElseThrow().reports().get(0).outcomes().get(0).warrant().orElseThrow().cases());
        }
    }

    @Test void otherRulesNeedOtherSignals() {
        try (H2EvidenceStore store = H2EvidenceStore.inMemory("rules")) {
            store.save("rules-1", share("DEMO1", 7));
            store.save("rules-2", share("DEMO2", 7));
            store.save("rules-2", share("DEMO3", 7));
            assertEquals(Set.of("us/DEMO1"), store.stamps("rules-1").keySet());
            store.forget("rules-2", Set.of("us/DEMO3"));
            assertTrue(store.stamps("rules-1").isEmpty());
            assertEquals(Set.of("us/DEMO2"), store.stamps("rules-2").keySet());
        }
    }
}
