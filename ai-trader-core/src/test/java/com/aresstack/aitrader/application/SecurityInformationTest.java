package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.company.AnalystWords;
import com.aresstack.aitrader.application.port.SecurityInfoPort;
import com.aresstack.aitrader.application.port.SecurityInfoStore;
import com.aresstack.aitrader.application.sources.NotCovered;
import com.aresstack.aitrader.domain.AnalystConsensus;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.AnalystReport;
import com.aresstack.aitrader.domain.CompanyProfile;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.HouseRecord;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class SecurityInformationTest {
    /** In-memory store that appends like the JSON store. */
    static final class MemoryStore implements SecurityInfoStore {
        final Map<String, List<SecurityFundamentals>> fundamentals = new HashMap<>();
        final Map<String, List<AnalystOpinions>> analysts = new HashMap<>();

        @Override public Optional<SecurityFundamentals> latestFundamentals(String isin) {
            return fundamentalsHistory(isin).stream().findFirst();
        }

        @Override public List<SecurityFundamentals> fundamentalsHistory(String isin) {
            List<SecurityFundamentals> history = new ArrayList<>(fundamentals.getOrDefault(isin, List.of()));
            history.sort((a, b) -> b.collectedAt().compareTo(a.collectedAt()));
            return history;
        }

        @Override public void appendFundamentals(SecurityFundamentals snapshot) {
            fundamentals.computeIfAbsent(snapshot.isin(), key -> new ArrayList<>()).add(snapshot);
        }

        @Override public Optional<AnalystOpinions> latestAnalysts(String isin) {
            return analystHistory(isin).stream().findFirst();
        }

        @Override public List<AnalystOpinions> analystHistory(String isin) {
            List<AnalystOpinions> history = new ArrayList<>(analysts.getOrDefault(isin, List.of()));
            history.sort((a, b) -> b.collectedAt().compareTo(a.collectedAt()));
            return history;
        }

        @Override public void appendAnalysts(AnalystOpinions snapshot) {
            analysts.computeIfAbsent(snapshot.isin(), key -> new ArrayList<>()).add(snapshot);
        }

        final Map<String, List<AnalystReport>> reports = new HashMap<>();

        @Override public List<AnalystReport> reports(String isin) {
            return List.copyOf(reports.getOrDefault(isin, List.of()));
        }

        @Override public void keepReport(String isin, AnalystReport report) {
            reports.computeIfAbsent(isin, key -> new ArrayList<>()).add(report);
        }
    }

    static SecurityFundamentals fundamentals(String isin, Instant at) {
        return new SecurityFundamentals(isin, "716460", "SAP SE", at, "Test", "https://example.test/" + isin,
                DataAvailability.AVAILABLE, false, new CompanyProfile("SAP SE", "Software", "Technologie", "Software", "Deutschland", Map.of()),
                List.of(new FundamentalFigure("KGV", "2024", new BigDecimal("40.1"), "", FundamentalFigure.Kind.HISTORICAL, "40,1"),
                        new FundamentalFigure("KGV", "2026e", new BigDecimal("30.5"), "", FundamentalFigure.Kind.ESTIMATE, "30,5")),
                List.of(), null);
    }

    @Test void refreshesOnlyWhenMissingOrOlderThanTheMaximumAge() {
        MemoryStore store = new MemoryStore();
        AtomicInteger calls = new AtomicInteger();
        SecurityInfoPort port = new SecurityInfoPort() {
            @Override public SecurityFundamentals collectFundamentals(String isin) {
                calls.incrementAndGet();
                return fundamentals(isin, Instant.now());
            }

            @Override public AnalystOpinions collectAnalysts(String isin) {
                throw new UnsupportedOperationException();
            }
        };
        SecurityInformation information = new SecurityInformation(port, store, () -> Duration.ofDays(7));
        assertTrue(information.fundamentalsStale("DE0007164600"), "nothing stored yet");
        information.ensureFundamentals("DE0007164600");
        assertEquals(1, calls.get());
        information.ensureFundamentals("DE0007164600");
        assertEquals(1, calls.get(), "a fresh snapshot is not fetched again");
        store.fundamentals.clear();
        store.appendFundamentals(fundamentals("DE0007164600", Instant.now().minus(Duration.ofDays(8))));
        assertTrue(information.fundamentalsStale("DE0007164600"));
        information.ensureFundamentals("DE0007164600");
        assertEquals(2, calls.get(), "an old snapshot is refreshed");
        assertEquals(2, information.fundamentalsHistory("DE0007164600").size(), "snapshots are appended, never replaced");
        SecurityInformation manual = new SecurityInformation(port, store, () -> null);
        assertFalse(manual.fundamentalsStale("DE0007164600"), "without a maximum age only a manual refresh fetches");
        assertFalse(manual.analystsStale("DE000NOTHING0"), "manual only also means no first collection on its own");
    }

    @Test void reportsFailuresAsEventsAndKeepsTheOldSnapshot() {
        MemoryStore store = new MemoryStore();
        store.appendFundamentals(fundamentals("DE0007164600", Instant.now()));
        SecurityInfoPort port = new SecurityInfoPort() {
            @Override public SecurityFundamentals collectFundamentals(String isin) {
                throw new IllegalStateException("Seite nicht erreichbar");
            }

            @Override public AnalystOpinions collectAnalysts(String isin) {
                throw new IllegalStateException("Seite nicht erreichbar");
            }
        };
        SecurityInformation information = new SecurityInformation(port, store, () -> Duration.ofDays(1));
        List<SecurityInformation.Event> events = new ArrayList<>();
        information.observe(events::add);
        assertThrows(IllegalStateException.class, () -> information.refreshFundamentals("DE0007164600"));
        assertTrue(events.stream().anyMatch(event -> event instanceof SecurityInformation.Event.Failed failed
                && failed.message().equals("Seite nicht erreichbar")));
        assertTrue(information.fundamentals("DE0007164600").isPresent(), "the old snapshot stays");
    }

    @Test void errorSnapshotNeitherReplacesUsableDataNorCountsAsFresh() {
        MemoryStore store = new MemoryStore();
        store.appendFundamentals(fundamentals("DE0007164600", Instant.now().minus(Duration.ofDays(8))));
        AtomicInteger calls = new AtomicInteger();
        SecurityInfoPort port = new SecurityInfoPort() {
            @Override public SecurityFundamentals collectFundamentals(String isin) {
                calls.incrementAndGet();
                return new SecurityFundamentals(isin, "", "", Instant.now(), "Test", "u", DataAvailability.ERROR, false,
                        CompanyProfile.empty(), List.of(), List.of(), DataAvailability.UNAVAILABLE, List.of(), "Browser abgestürzt");
            }

            @Override public AnalystOpinions collectAnalysts(String isin) {
                return new AnalystOpinions(isin, "", Instant.now(), "Test", "u", DataAvailability.ERROR, false,
                        null, List.of(), List.of(), "Zeitüberschreitung");
            }
        };
        SecurityInformation information = new SecurityInformation(port, store, () -> Duration.ofDays(7));
        List<SecurityInformation.Event> events = new ArrayList<>();
        information.observe(events::add);
        information.ensureFundamentals("DE0007164600");
        assertEquals("SAP SE", information.fundamentals("DE0007164600").orElseThrow().name(), "last usable snapshot stays");
        assertEquals(1, information.fundamentalsHistory("DE0007164600").size(), "the failure is not stored");
        assertTrue(information.fundamentalsStale("DE0007164600"), "a failure does not count as a fresh collection");
        information.ensureFundamentals("DE0007164600");
        assertEquals(2, calls.get(), "so the next view retries");
        assertTrue(events.stream().anyMatch(event -> event instanceof SecurityInformation.Event.Failed failed
                && failed.message().equals("Browser abgestürzt")));
        assertTrue(events.stream().noneMatch(SecurityInformation.Event.FundamentalsUpdated.class::isInstance));
        information.refreshAnalysts("DE0007164600");
        assertTrue(information.analysts("DE0007164600").isEmpty(), "an analyst failure is not stored either");
        assertTrue(events.stream().anyMatch(event -> event instanceof SecurityInformation.Event.Failed failed
                && failed.message().equals("Zeitüberschreitung")));
    }

    @Test void germanSellWordingIsNotMistakenForBuy() {
        assertEquals(AnalystRating.Recommendation.SELL, AnalystRating.Recommendation.parse("Verkaufen"));
        assertEquals(AnalystRating.Recommendation.SELL, AnalystRating.Recommendation.parse("Verkauf"));
        assertEquals(AnalystRating.Recommendation.BUY, AnalystRating.Recommendation.parse("Kaufen"));
        assertEquals(AnalystRating.Recommendation.BUY, AnalystRating.Recommendation.parse("Strong Buy"));
        assertEquals(AnalystRating.Recommendation.HOLD, AnalystRating.Recommendation.parse("Halten"));
        assertEquals(AnalystRating.Recommendation.BUY, AnalystRating.Recommendation.parse("Aufstocken"));
        assertEquals(AnalystRating.Recommendation.HOLD, AnalystRating.Recommendation.parse("Gleichgewichten"));
        assertEquals(AnalystRating.Recommendation.SELL, AnalystRating.Recommendation.parse("Underweight"));
    }

    @Test void loginRequiredSnapshotIsReadAgainOncePerLaterLogin() {
        MemoryStore store = new MemoryStore();
        AtomicInteger calls = new AtomicInteger();
        Instant[] login = {null};
        DataAvailability[] answer = {DataAvailability.LOGIN_REQUIRED};
        SecurityInfoPort port = new SecurityInfoPort() {
            @Override public SecurityFundamentals collectFundamentals(String isin) {
                throw new UnsupportedOperationException();
            }

            @Override public AnalystOpinions collectAnalysts(String isin) {
                calls.incrementAndGet();
                return new AnalystOpinions(isin, "SAP SE", Instant.now(), "Test", "u", answer[0], login[0] != null, null,
                        List.of(), List.of(), answer[0] == DataAvailability.LOGIN_REQUIRED ? "Sitzung nicht angenommen" : null);
            }

            @Override public boolean authenticated() { return login[0] != null; }

            @Override public Optional<Instant> authenticatedSince() { return Optional.ofNullable(login[0]); }
        };
        SecurityInformation information = new SecurityInformation(port, store, () -> Duration.ofDays(7));
        store.appendAnalysts(new AnalystOpinions("DE0007164600", "", Instant.now().minusSeconds(120), "Test", "u",
                DataAvailability.LOGIN_REQUIRED, false, null, List.of(), List.of(), null));
        assertFalse(information.analystsStale("DE0007164600"), "without a login there is nothing new to try");
        calls.incrementAndGet();
        login[0] = Instant.now().minusSeconds(60);
        assertTrue(information.analystsStale("DE0007164600"), "a login after the snapshot is worth a new read");
        information.ensureAnalysts("DE0007164600");
        assertEquals(2, calls.get());
        assertFalse(information.analystsStale("DE0007164600"), "but only once per login, not on every view");
        information.ensureAnalysts("DE0007164600");
        assertEquals(2, calls.get());
        SecurityInformation manual = new SecurityInformation(port, store, () -> null);
        login[0] = Instant.now().plusSeconds(60);
        assertTrue(information.analystsStale("DE0007164600"), "the next login gets its own attempt");
        assertFalse(manual.analystsStale("DE0007164600"), "manual-only mode never reads by itself");
    }

    @Test void rejectedLoginKeepsRatingsReadEarlier() {
        MemoryStore store = new MemoryStore();
        store.appendAnalysts(new AnalystOpinions("DE0007164600", "SAP SE", Instant.now().minusSeconds(60), "Test", "u",
                DataAvailability.AVAILABLE, true, null, List.of(new AnalystRating("Bank A", LocalDate.now(), null, "Kaufen", null,
                new BigDecimal("280"), "EUR", "")), List.of(), null));
        SecurityInfoPort port = new SecurityInfoPort() {
            @Override public SecurityFundamentals collectFundamentals(String isin) {
                throw new UnsupportedOperationException();
            }

            @Override public AnalystOpinions collectAnalysts(String isin) {
                return new AnalystOpinions(isin, "", Instant.now(), "Test", "u", DataAvailability.LOGIN_REQUIRED, true, null,
                        List.of(), List.of(), "Sitzung nicht angenommen");
            }
        };
        SecurityInformation information = new SecurityInformation(port, store, () -> Duration.ofDays(7));
        List<SecurityInformation.Event> events = new ArrayList<>();
        information.observe(events::add);
        information.refreshAnalysts("DE0007164600");
        assertEquals(1, information.analysts("DE0007164600").orElseThrow().ratings().size(), "the earlier ratings stay");
        assertTrue(events.stream().anyMatch(event -> event instanceof SecurityInformation.Event.Failed failed
                && failed.what().startsWith("Analyst") && failed.message().equals("Sitzung nicht angenommen")));
    }

    private static AnalystRating call(String link) {
        return AnalystWords.rating("Demo Bank hebt Ziel für Beispiel auf 21 Euro - 'Buy'", "DEMO BANK", LocalDate.of(2026, 12, 14), null, link);
    }

    @Test void theReportBehindACallIsReadOnceAndCompletesTheList() {
        MemoryStore store = new MemoryStore();
        List<String> opened = new ArrayList<>();
        AtomicInteger lists = new AtomicInteger();
        String isin = "DE0000000001";
        SecurityInfoPort port = new SecurityInfoPort() {
            @Override public SecurityFundamentals collectFundamentals(String asked) {
                throw new UnsupportedOperationException();
            }

            @Override public AnalystOpinions collectAnalysts(String asked) {
                lists.incrementAndGet();
                return new AnalystOpinions(asked, "Beispiel SE", Instant.now(), "Test", "", DataAvailability.AVAILABLE, true, null, List.of(call("https://example.test/1")), null);
            }

            @Override public AnalystReport collectReport(String asked, AnalystRating rating) {
                opened.add(rating.link());
                return new AnalystReport(rating.note(), "Das Haus hat das Kursziel für Beispiel von 18 auf 21 Euro angehoben.", "", "DEMO BANK AG", rating.date(), null,
                        new HouseRecord("DEMO B..", 40, new BigDecimal("55.5"), List.of(), Instant.now()), Instant.now());
            }
        };
        SecurityInformation information = new SecurityInformation(port, store, () -> Duration.ofDays(7));
        // Stored by an earlier version, which kept no address.
        store.appendAnalysts(new AnalystOpinions(isin, "Beispiel SE", Instant.now().minusSeconds(60), "Test", "", DataAvailability.AVAILABLE, true, null, List.of(call("")), null));
        assertTrue(information.keptReport(isin, call("")).isEmpty());
        List<SecurityInformation.Event> events = new ArrayList<>();
        information.observe(events::add);
        AnalystReport report = information.report(isin, call(""));
        assertEquals(List.of("https://example.test/1"), opened, "the list was read once more for the address");
        assertEquals(1, lists.get());
        AnalystRating completed = information.analysts(isin).orElseThrow().ratings().get(0);
        assertEquals(new BigDecimal("18"), completed.previousTarget(), "the report names the target before");
        assertEquals(completed, ((SecurityInformation.Event.AnalystsUpdated) events.get(events.size() - 1)).snapshot().ratings().get(0));
        assertEquals(new BigDecimal("55.5"), information.houses().of("Demo Bank").orElseThrow().hitRate(), "the page cut the name off");
        assertSame(report, information.report(isin, completed));
        assertEquals(1, opened.size(), "read once");

        AnalystRating unknown = AnalystWords.rating("Demo Haus belässt Beispiel auf 'Buy'", "", LocalDate.of(2026, 12, 1), null, "");
        assertThrows(NotCovered.class, () -> information.report(isin, unknown));
        assertEquals(1, lists.get(), "the list has addresses, so this call simply has no page");
    }

    @Test void aReportWithoutATextTeachesTheHouseButIsNotKept() {
        MemoryStore store = new MemoryStore();
        AtomicInteger opened = new AtomicInteger();
        SecurityInfoPort port = new SecurityInfoPort() {
            @Override public SecurityFundamentals collectFundamentals(String asked) {
                throw new UnsupportedOperationException();
            }

            @Override public AnalystOpinions collectAnalysts(String asked) {
                throw new UnsupportedOperationException();
            }

            @Override public AnalystReport collectReport(String asked, AnalystRating rating) {
                return new AnalystReport(rating.note(), opened.incrementAndGet() == 1 ? "" : "Der Grund.", "", "", rating.date(), null,
                        new HouseRecord("Demo Bank", 40, new BigDecimal("55.5"), List.of(), Instant.now()), Instant.now());
            }
        };
        SecurityInformation information = new SecurityInformation(port, store, () -> Duration.ofDays(7));
        assertEquals("", information.report("DE0000000001", call("https://example.test/1")).text());
        assertEquals(new BigDecimal("55.5"), information.houses().of("Demo Bank").orElseThrow().hitRate());
        assertEquals("Der Grund.", information.report("DE0000000001", call("https://example.test/1")).text(), "the reason may be there the next time");
        information.report("DE0000000001", call("https://example.test/1"));
        assertEquals(2, opened.get(), "and is kept then");
    }

    @Test void keepsProviderAndDerivedConsensusApart() {
        List<AnalystRating> ratings = List.of(
                new AnalystRating("Bank A", LocalDate.of(2026, 12, 1), null, "Kaufen", AnalystRating.Recommendation.HOLD,
                        new BigDecimal("250"), "EUR", ""),
                new AnalystRating("Bank B", LocalDate.of(2026, 12, 5), null, "Overweight", null, new BigDecimal("230"), "EUR", ""),
                new AnalystRating("Bank C", LocalDate.of(2026, 11, 20), null, "Halten", null, null, "EUR", ""),
                new AnalystRating("Bank D", LocalDate.of(2026, 11, 2), null, "Underperform", null, new BigDecimal("180"), "EUR", ""));
        assertEquals(AnalystRating.Recommendation.BUY, ratings.get(0).recommendation(), "German wording is normalised");
        assertEquals(AnalystRating.Recommendation.BUY, ratings.get(1).recommendation());
        assertEquals(AnalystRating.Recommendation.SELL, ratings.get(3).recommendation());
        AnalystConsensus provider = new AnalystConsensus(10, 5, 2, 17, new BigDecimal("240"), new BigDecimal("280"),
                new BigDecimal("170"), "EUR", LocalDate.of(2026, 12, 5), false);
        AnalystOpinions opinions = new AnalystOpinions("DE0007164600", "SAP SE", Instant.now(), "Test", "", DataAvailability.AVAILABLE,
                false, provider, ratings, null);
        AnalystConsensus derived = opinions.derived().orElseThrow();
        assertTrue(derived.derived());
        assertEquals(2, derived.buy());
        assertEquals(1, derived.hold());
        assertEquals(1, derived.sell());
        assertEquals(new BigDecimal("220.00"), derived.averageTarget(), "average over the three targets");
        assertEquals(new BigDecimal("250"), derived.highTarget());
        assertEquals(new BigDecimal("180"), derived.lowTarget());
        assertEquals(LocalDate.of(2026, 12, 5), derived.asOf());
        assertEquals(provider, opinions.provider().orElseThrow(), "the provider's numbers are untouched");
        assertThrows(IllegalArgumentException.class, () -> new AnalystOpinions("DE0007164600", "", Instant.now(), "", "",
                DataAvailability.AVAILABLE, false, derived, ratings, null), "a derived consensus cannot pose as the provider's");
    }

    @Test void figuresKeepPeriodsAndLabelsInProviderOrder() {
        SecurityFundamentals snapshot = fundamentals("DE0007164600", Instant.now());
        assertEquals(List.of("KGV"), snapshot.labels());
        assertEquals(List.of("2024", "2026e"), snapshot.periods());
        assertEquals(FundamentalFigure.Kind.ESTIMATE, snapshot.figure("KGV", "2026e").orElseThrow().kind());
        assertEquals("40,1", snapshot.figure("KGV", "2024").orElseThrow().rawText(), "the provider's text is kept");
    }
}
