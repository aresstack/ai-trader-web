package com.aresstack.aitrader.adapter.warehouse;

import com.aresstack.aitrader.domain.insight.CountryLink;
import com.aresstack.aitrader.domain.insight.DataSource;
import com.aresstack.aitrader.domain.insight.Finding;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Observation;
import com.aresstack.aitrader.domain.insight.Report;
import com.aresstack.aitrader.domain.insight.ReportKind;
import com.aresstack.aitrader.domain.insight.ReportRef;
import com.aresstack.aitrader.domain.insight.ReportSection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class H2WarehouseTest {
    private static final Instant NOW = Instant.parse("2026-12-28T12:00:00Z");

    private static Report draft(String summary, List<ReportRef> basedOn) {
        return new Report("technical/isin:DEMO00000001", 0, ReportKind.TECHNICAL, "isin:DEMO00000001", "h-1", "Technisches Bild · Demo",
                NOW, LocalDate.of(2026, 1, 2), LocalDate.of(2026, 12, 24), NOW.minusSeconds(3600), "technical_picture", "1.0",
                Map.of("sessions", "260", "benchmark", ""), List.of("broker-daily"), basedOn, summary,
                List.of(new ReportSection("Trend", List.of(Finding.metric("Über dem Durchschnitt.", "technical_picture", Finding.Signal.UP),
                        Finding.gap("Kein Umsatz.")))));
    }

    @Test void countryLinksAreReplacedAndWithdrawnWithoutLosingTheirTrace(@TempDir Path folder) {
        String subject = "isin:DEMO00000001";
        try (H2Warehouse store = H2Warehouse.open(folder)) {
            store.save(new CountryLink(subject, "CN", CountryLink.Kind.SALES, new BigDecimal("20"), "", "Geschäftsbericht 2024",
                    CountryLink.Origin.MANUAL, NOW));
            store.save(new CountryLink(subject, "cn", CountryLink.Kind.SALES, new BigDecimal("27.5"), "Chips", "Geschäftsbericht 2025",
                    CountryLink.Origin.MACHINE_SUGGESTED, NOW.plusSeconds(5)));
            store.save(new CountryLink(subject, "TW", CountryLink.Kind.SITE, null, "Werk", "Geschäftsbericht 2025", null, NOW.plusSeconds(6)));
        }
        try (H2Warehouse store = H2Warehouse.open(folder)) {
            assertEquals(2, store.of(subject).size(), "the newer statement replaces the older one for reading");
            CountryLink sales = store.to("CN").get(0);
            assertEquals(0, new BigDecimal("27.5").compareTo(sales.sharePercent()));
            assertEquals(CountryLink.Origin.MACHINE_SUGGESTED, sales.origin());
            assertEquals(NOW.plusSeconds(6), store.changed(subject));
            store.retire(subject, "TW", CountryLink.Kind.SITE, NOW.plusSeconds(60));
            assertEquals(1, store.of(subject).size());
            assertEquals(NOW.plusSeconds(60), store.changed(subject), "a withdrawal counts as a change");
            assertEquals(null, store.changed("isin:UNKNOWN"));
        }
    }

    @Test void aCopyMadeWhileTheStoreIsOpenHoldsEverything(@TempDir Path folder) throws Exception {
        Path other = Files.createDirectories(folder.resolve("other"));
        try (H2Warehouse store = H2Warehouse.open(folder.resolve("it's open"))) {
            String empty = store.fingerprint();
            store.save(draft("erste", List.of()));
            String one = store.fingerprint();
            assertNotEquals(empty, one);
            assertEquals(one, store.fingerprint());
            store.copyTo(other.resolve(H2Warehouse.FILE));
            store.save(draft("zweite", List.of()));
            assertNotEquals(one, store.fingerprint());
            try (H2Warehouse copy = H2Warehouse.open(other)) {
                assertEquals("erste", copy.latest("technical/isin:DEMO00000001").orElseThrow().summary());
                assertEquals(one, copy.fingerprint());
            }
        }
    }

    /** Whoever closes a window or a report calls off what still reads for it. */
    @Test void aReaderThatIsCalledOffLeavesTheStoreUsable(@TempDir Path folder) {
        try (H2Warehouse store = H2Warehouse.open(folder)) {
            for (int i = 0; i < 300; i++) store.save(draft("Fassung " + i + ". " + "Der Kurs liegt über dem Durchschnitt. ".repeat(40), List.of()));
        }
        try (H2Warehouse store = H2Warehouse.open(folder)) {
            Thread.currentThread().interrupt();
            try {
                assertEquals(300, store.latest("technical/isin:DEMO00000001").orElseThrow().version());
            } finally {
                assertTrue(Thread.interrupted(), "whoever called the reader off is still heard");
            }
            assertEquals(301, store.save(draft("weiter", List.of())).version());
        }
    }

    @Test void twoStoresWithEquallyManyRowsAreToldApart(@TempDir Path folder) throws Exception {
        try (H2Warehouse here = H2Warehouse.open(folder.resolve("here")); H2Warehouse there = H2Warehouse.open(folder.resolve("there"))) {
            assertEquals(here.fingerprint(), there.fingerprint());
            here.save(thesis("Zölle", NOW));
            there.save(thesis("Zinsen", NOW.plusSeconds(1)));
            assertNotEquals(here.fingerprint(), there.fingerprint());
        }
    }

    private static Hypothesis thesis(String title, Instant changed) {
        return new Hypothesis("", 0, title, "", null, null, null, null, "", null, null, null, changed);
    }

    @Test void reportsHypothesesAndValuesSurviveARestartWithAllVersions(@TempDir Path folder) {
        try (H2Warehouse store = H2Warehouse.open(folder)) {
            assertEquals(1, store.save(draft("erste", List.of())).version());
            Report second = store.save(draft("zweite", List.of(new ReportRef("geopolitical/hypothesis:h-1", 3))));
            assertEquals(2, second.version());
            Hypothesis first = store.save(new Hypothesis("", 0, "Zölle", "Aussage", Hypothesis.Direction.FALLING, List.of("US"),
                    List.of("Halbleiter"), List.of(new Hypothesis.Security("DEMO00000001", "id-1", "Demo AG")), "6 Monate",
                    List.of("Zölle fallen"), Hypothesis.State.OPEN, Hypothesis.Origin.MANUAL, NOW));
            assertEquals("h-1", first.id());
            store.save(new Hypothesis("h-1", 0, "Zölle neu", "Aussage", Hypothesis.Direction.FALLING, List.of("US", "CN"), List.of(),
                    first.instruments(), "", List.of(), Hypothesis.State.REFUTED, Hypothesis.Origin.MANUAL, NOW.plusSeconds(60)));
            store.register(new DataSource("broker-daily", "Tageskurse", "Kurse", "eigene Sitzung"));
            Observation value = new Observation("broker-daily", Observation.Layer.SOURCE, "isin:DEMO00000001", "close",
                    new BigDecimal("101.50"), "", "EUR", NOW.minusSeconds(86400), null, NOW);
            assertEquals(1, store.record(List.of(value)));
            assertEquals(0, store.record(List.of(value)), "an unchanged value is not stored twice");
        }
        try (H2Warehouse store = H2Warehouse.open(folder)) {
            Report latest = store.latest("technical/isin:DEMO00000001").orElseThrow();
            assertEquals(draft("zweite", List.of(new ReportRef("geopolitical/hypothesis:h-1", 3))).numbered(2), latest);
            assertEquals("erste", store.version(latest.id(), 1).orElseThrow().summary());
            assertEquals(List.of(2, 1), store.history(latest.id()).stream().map(Report::version).toList());
            assertEquals(1, store.latest().size());

            Hypothesis current = store.find("h-1").orElseThrow();
            assertEquals(2, current.version());
            assertEquals(Hypothesis.State.REFUTED, current.state());
            assertEquals(List.of("US", "CN"), current.countries());
            assertEquals("Demo AG", current.instruments().get(0).name());
            assertEquals(2, store.wordings("h-1").size());
            assertEquals(1, store.all().size());
            assertEquals("h-2", store.save(new Hypothesis("", 0, "Zweite", "", null, null, null, null, "", null, null, null, NOW)).id());

            // A corrected value is added next to the old one; reading returns the correction.
            Observation corrected = new Observation("broker-daily", Observation.Layer.SOURCE, "isin:DEMO00000001", "close",
                    new BigDecimal("101.75"), "", "EUR", NOW.minusSeconds(86400), null, NOW.plusSeconds(10));
            assertEquals(1, store.record(List.of(corrected)));
            List<Observation> read = store.read("isin:DEMO00000001", "close", null, null);
            assertEquals(1, read.size());
            assertEquals(0, new BigDecimal("101.75").compareTo(read.get(0).number()));
            DataSource source = store.sources().get(0);
            assertEquals(2, source.observations(), "both the original and the correction are kept");
            assertTrue(source.lastImport().equals(NOW.plusSeconds(10)));
        }
    }
}
