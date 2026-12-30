package demo.ui.fx.informer;

import com.aresstack.aitrader.domain.AnalystConsensus;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.AnalystReport;
import com.aresstack.aitrader.domain.CompanyProfile;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.DividendRecord;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.HouseComparison;
import com.aresstack.aitrader.domain.HouseRecord;
import com.aresstack.aitrader.domain.InfoSection;
import com.aresstack.aitrader.domain.OtherCall;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.Trend;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class JsonSecurityInfoStoreTest {
    @Test void appendsFundamentalsSnapshotsAndReadsThemBackNewestFirst(@TempDir Path directory) throws Exception {
        JsonSecurityInfoStore store = new JsonSecurityInfoStore(directory);
        Instant first = Instant.parse("2026-12-01T10:00:00Z");
        Instant second = Instant.parse("2026-12-19T10:00:00Z");
        SecurityFundamentals older = snapshot(first, "40,1");
        SecurityFundamentals newer = snapshot(second, "41,0");
        store.appendFundamentals(older);
        store.appendFundamentals(newer);
        store.appendFundamentals(newer);
        assertEquals(3, Files.list(directory.resolve("fundamentals").resolve("DE0007164600")).count(), "nothing is overwritten");
        SecurityFundamentals latest = store.latestFundamentals("de0007164600").orElseThrow();
        assertEquals(second, latest.collectedAt());
        assertEquals("41,0", latest.figure("KGV", "2024").orElseThrow().rawText());
        assertEquals(new BigDecimal("41.0"), latest.figure("KGV", "2024").orElseThrow().value());
        assertEquals(FundamentalFigure.Kind.ESTIMATE, latest.figure("KGV", "2026e").orElseThrow().kind());
        assertNull(latest.figure("KGV", "2026e").orElseThrow().value(), "a placeholder stays a placeholder");
        assertEquals("Software", latest.profile().branch());
        assertEquals("Walldorf", latest.profile().attributes().get("Sitz"));
        assertEquals(LocalDate.of(2026, 5, 15), latest.dividends().get(0).date());
        assertEquals(new BigDecimal("2.35"), latest.dividends().get(0).amount());
        assertTrue(latest.authenticated());
        assertEquals(DataAvailability.LOGIN_REQUIRED, latest.forecast());
        assertEquals("Bilanzprognose", latest.sections().get(0).title());
        assertEquals(List.of("KGV", "25,2", "22,1"), latest.sections().get(0).rows().get(0));
        assertEquals(3, store.fundamentalsHistory("DE0007164600").size());
        assertTrue(store.latestFundamentals("XX0000000000").isEmpty());
    }

    @Test void appendsAnalystSnapshotsWithProviderConsensusAndRatings(@TempDir Path directory) {
        JsonSecurityInfoStore store = new JsonSecurityInfoStore(directory);
        AnalystConsensus provider = new AnalystConsensus(12, 6, 1, 19, new BigDecimal("255.5"), new BigDecimal("300"),
                new BigDecimal("190"), "EUR", LocalDate.of(2026, 12, 18), false);
        AnalystOpinions snapshot = new AnalystOpinions("DE0007164600", "SAP SE", Instant.parse("2026-12-19T09:00:00Z"), "Comdirect",
                "https://example.test/analysten", DataAvailability.AVAILABLE, false, provider,
                List.of(new AnalystRating("Bank A", LocalDate.of(2026, 12, 10), null, "Kaufen", AnalystRating.Recommendation.HOLD,
                                new BigDecimal("280"), "EUR", "Kursziel erhöht"),
                        new AnalystRating("Bank B", null, null, "Neutral", null, null, "", ""),
                        new AnalystRating("Bank C", LocalDate.of(2026, 12, 9), null, "Neutral", null, new BigDecimal("240"), "EUR", "Bank C senkt Ziel",
                                Trend.SAME, new BigDecimal("250"), Trend.DOWN, LocalTime.of(9, 51), "https://example.test/meldung?ID=1")), null);
        store.appendAnalysts(snapshot);
        AnalystOpinions loaded = store.latestAnalysts("DE0007164600").orElseThrow();
        assertEquals(snapshot.ratings(), loaded.ratings(), "every field comes back");
        assertEquals(provider, loaded.provider().orElseThrow());
        assertEquals(3, loaded.ratings().size());
        assertEquals(AnalystRating.Recommendation.BUY, loaded.ratings().get(0).recommendation());
        assertEquals(AnalystRating.Recommendation.HOLD, loaded.ratings().get(0).previous());
        assertEquals("Kursziel erhöht", loaded.ratings().get(0).note());
        assertNull(loaded.ratings().get(1).date());
        assertEquals(AnalystRating.Recommendation.HOLD, loaded.ratings().get(1).recommendation());
        assertEquals(1, loaded.derived().orElseThrow().buy());
        AnalystOpinions failed = new AnalystOpinions("DE0007164600", "", Instant.parse("2026-12-19T10:00:00Z"), "Comdirect", "",
                DataAvailability.ERROR, false, null, List.of(), "Seite nicht erreichbar");
        store.appendAnalysts(failed);
        assertEquals("Seite nicht erreichbar", store.latestAnalysts("DE0007164600").orElseThrow().error());
        assertEquals(2, store.analystHistory("DE0007164600").size());
    }

    @Test void keepsTheReportsOfAShareAndWhatIsKnownOfTheHouses(@TempDir Path directory) {
        JsonSecurityInfoStore store = new JsonSecurityInfoStore(directory);
        Instant read = Instant.parse("2026-12-30T05:30:00Z");
        HouseRecord house = new HouseRecord("Demo Bank", 99, new BigDecimal("51.51"), List.of(
                new OtherCall(LocalDate.of(2026, 12, 9), "Muster", "DE0000000002", AnalystRating.Recommendation.BUY, new BigDecimal("400"), "EUR", "Demo Bank belässt Muster", "https://example.test/2"),
                new OtherCall(null, "", "", null, null, "", "Demo Bank sagt et..", "")), read);
        AnalystReport newer = new AnalystReport("Demo Bank hebt Beispiel", "Ein Text\nmit zwei Absätzen.", "Rechtliches", "DEMO BANK AG", LocalDate.of(2026, 12, 14), LocalTime.of(5, 30), house, read);
        AnalystReport older = new AnalystReport("Demo Haus senkt Beispiel", "Ein Text.", "", "", LocalDate.of(2026, 11, 2), null, null, read);
        assertTrue(store.reports("DE0000000001").isEmpty());
        store.keepReport("DE0000000001", older);
        store.keepReport("de0000000001", newer);
        store.keepReport("DE0000000001", newer);
        store.keepHouses(new HouseComparison(List.of(house, new HouseRecord("Demo Haus", null, new BigDecimal("40"), List.of(), read)), "So zählt der Anbieter."));

        JsonSecurityInfoStore again = new JsonSecurityInfoStore(directory);
        assertEquals(List.of(newer, older), again.reports("DE0000000001"), "newest first, every field, each report once");
        assertEquals(List.of(house, new HouseRecord("Demo Haus", null, new BigDecimal("40"), List.of(), read)), again.houses().houses());
        assertEquals("So zählt der Anbieter.", again.houses().explanation());
        assertTrue(again.reports("DE0000000002").isEmpty());
        assertTrue(again.latestAnalysts("DE0000000001").isEmpty(), "a report is no list of ratings");
    }

    private static SecurityFundamentals snapshot(Instant at, String kgv) {
        return new SecurityFundamentals("DE0007164600", "716460", "SAP SE", at, "Comdirect", "https://example.test/kennzahlen",
                DataAvailability.AVAILABLE, true,
                new CompanyProfile("SAP SE", "Softwarehersteller", "Technologie", "Software", "Deutschland", Map.of("Sitz", "Walldorf")),
                List.of(new FundamentalFigure("KGV", "2024", new BigDecimal(kgv.replace(',', '.')), "", FundamentalFigure.Kind.HISTORICAL, kgv),
                        new FundamentalFigure("KGV", "2026e", null, "", FundamentalFigure.Kind.ESTIMATE, "-"),
                        new FundamentalFigure("Umsatz", "2024", new BigDecimal("34176"), "Mio. EUR", FundamentalFigure.Kind.HISTORICAL, "34.176")),
                List.of(new DividendRecord("2024", LocalDate.of(2026, 5, 15), new BigDecimal("2.35"), "EUR", new BigDecimal("1.1"), "")),
                DataAvailability.LOGIN_REQUIRED,
                List.of(new InfoSection("Bilanzprognose", List.of("Kennzahl", "2026e", "2027e"), List.of(List.of("KGV", "25,2", "22,1")))),
                null);
    }
}
