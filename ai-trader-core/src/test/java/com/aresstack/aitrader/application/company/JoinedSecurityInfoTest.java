package com.aresstack.aitrader.application.company;

import com.aresstack.aitrader.application.port.AnalystRatingsPort;
import com.aresstack.aitrader.application.port.CompanyReportsPort;
import com.aresstack.aitrader.application.port.SecurityInfoPort;
import com.aresstack.aitrader.domain.AnalystConsensus;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.CompanyProfile;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.FundamentalFigure.Kind;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class JoinedSecurityInfoTest {
    private static final Instant NOW = Instant.parse("2026-12-30T08:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final String AMERICAN = "US0000000001";
    private static final String GERMAN = "DE0000000001";

    @Test void theCompanysOwnFiguresStandAndThePagesEstimatesAndExtrasStay() {
        SecurityFundamentals joined = join(page(AMERICAN, "Demo Corp", figure("Umsatz", "2025", "52.0", "Mrd. USD"),
                        figure("Ergebnisse je Aktie netto", "2025", "1.31", "USD"), estimate("Umsatz", "2027e", "80.0", "Mrd. USD"),
                        figure("Mitarbeiter", "2025", "36000", "")),
                filed("Demo Corp", true, own("Umsatz", "2025", "52.012", "Mrd. USD"), own("Umsatz", "2024", "40.001", "Mrd. USD"),
                        own("Umsatz", "Q1 2026", "17.0", "Mrd. USD"), own("Ergebnis je Aktie", "2025", "1.30", "USD")), AMERICAN);
        assertEquals("SEC EDGAR und Seite", joined.source());
        assertEquals(List.of("2025", "2024", "Q1 2026", "2027e"), joined.series("Umsatz").stream().map(FundamentalFigure::period).toList());
        assertEquals("52.012", joined.figure("Umsatz", "2025").orElseThrow().value().toPlainString(), "the original counts, not the rounded copy");
        assertEquals("SEC EDGAR, 10-K", joined.figure("Umsatz", "2025").orElseThrow().origin());
        assertEquals("Seite", joined.figure("Umsatz", "2027e").orElseThrow().origin());
        assertEquals("Seite", joined.figure("Mitarbeiter", "2025").orElseThrow().origin());
        assertEquals(1, joined.series("Ergebnis je Aktie").size(), "two names of one row are one row");
        assertNull(joined.error());
        assertEquals("Beschreibung", joined.profile().description());
        assertEquals("DEMO", joined.profile().attributes().get("Symbol (USA)"));
        assertFalse(joinedPort(null, null).incomplete(joined));
    }

    @Test void anotherCompanyOfASimilarNameIsNotUsed() {
        SecurityFundamentals page = page(GERMAN, "Demo KGaA", figure("Umsatz", "2025", "21.1", "Mrd. EUR"), figure("Eigenkapital", "2025", "30.0", "Mrd. EUR"));
        SecurityFundamentals joined = join(page, filed("Demo Inc", false, own("Umsatz", "2025", "64.2", "Mrd. USD")), GERMAN);
        assertEquals("Seite", joined.source());
        assertEquals("21.1", joined.figure("Umsatz", "2025").orElseThrow().value().toPlainString());
        assertEquals(List.of("Seite"), joined.figures().stream().map(FundamentalFigure::origin).distinct().toList());

        SecurityFundamentals sameCurrency = join(page, filed("Demo Inc", false, own("Umsatz", "2025", "64.2", "Mrd. EUR")), GERMAN);
        assertEquals("Seite", sameCurrency.source());

        SecurityFundamentals unread = join(failing(GERMAN), filed("Demo Inc", false, own("Umsatz", "2025", "64.2", "Mrd. EUR")), GERMAN);
        assertEquals(DataAvailability.ERROR, unread.availability(), "without the page nothing proves that it is the same company");
    }

    @Test void aForeignCompanyIsTheSameOneWhenItsFiguresAgree() {
        SecurityFundamentals joined = join(page(GERMAN, "Demo SE", figure("Umsatz", "2025", "36.8", "Mrd. EUR"), figure("Umsatz", "2024", "34.2", "Mrd. EUR")),
                filed("DEMO SE", false, own("Umsatz", "2025", "36.803", "Mrd. EUR"), own("Umsatz", "2024", "34.176", "Mrd. EUR"),
                        own("Umsatz", "2016", "22.0", "Mrd. EUR")), GERMAN);
        assertEquals(3, joined.series("Umsatz").size());
        assertEquals("SEC EDGAR, 10-K", joined.figure("Umsatz", "2024").orElseThrow().origin());
        assertNull(joined.error());
    }

    @Test void anAmericanCompanyFoundByNameOnlyIsMarkedAsSuch() {
        SecurityFundamentals joined = join(failing(AMERICAN), filed("Demo Corp", false, own("Umsatz", "2025", "5.0", "Mrd. USD")), AMERICAN);
        assertTrue(joined.available());
        assertTrue(joined.error().contains("Seite nicht gelesen: kaputt"), joined.error());
        assertTrue(joined.error().contains("über den Firmennamen „Demo Corp“ zugeordnet"), joined.error());
    }

    /** One provider names the year ending in January 2026 "2025", the company itself calls it 2026. */
    @Test void aFiscalYearCountedDifferentlyIsMovedBeforeTheRowsJoin() {
        SecurityFundamentals joined = join(page(AMERICAN, "Demo Corp", figure("Umsatz", "2025", "52.0", "Mrd. USD"), figure("Umsatz", "2024", "40.0", "Mrd. USD"),
                        figure("Mitarbeiter", "2025", "36000", ""), estimate("Umsatz", "2026e", "80.0", "Mrd. USD")),
                filed("Demo Corp", true, own("Umsatz", "2026", "52.01", "Mrd. USD"), own("Umsatz", "2025", "40.02", "Mrd. USD")), AMERICAN);
        assertEquals("36000", joined.figure("Mitarbeiter", "2026").orElseThrow().value().toPlainString());
        assertEquals(List.of("2026", "2025", "2027e"), joined.series("Umsatz").stream().map(FundamentalFigure::period).toList());
    }

    @Test void aNewerYearOfThePageJoinsWhenBothCountAlikeAndStandsAloneOtherwise() {
        SecurityFundamentals alike = join(page(GERMAN, "Demo SE", figure("Umsatz", "2025", "38.0", "Mrd. EUR"), figure("Umsatz", "2024", "34.2", "Mrd. EUR"),
                        figure("Eigenkapital", "2025", "50.0", "Mrd. EUR"), figure("Eigenkapital", "2024", "45.0", "Mrd. EUR")),
                filed("DEMO SE", false, own("Umsatz", "2024", "34.18", "Mrd. EUR"), own("Umsatz", "2023", "31.2", "Mrd. EUR"),
                        own("Eigenkapital", "2024", "44.0", "Mrd. EUR"), own("Eigenkapital", "2023", "40.0", "Mrd. EUR")), GERMAN);
        assertEquals(List.of("Seite", "SEC EDGAR, 10-K", "SEC EDGAR, 10-K"), alike.series("Umsatz").stream().map(FundamentalFigure::origin).toList());
        SecurityFundamentals different = join(page(GERMAN, "Demo SE", figure("Umsatz", "2024", "34.2", "Mrd. EUR"),
                        figure("Ergebnis je Aktie", "2025", "6.14", "EUR"), figure("Ergebnis je Aktie", "2024", "2.68", "EUR")),
                filed("DEMO SE", false, own("Umsatz", "2024", "34.18", "Mrd. EUR"), own("Ergebnis je Aktie", "2024", "5.36", "EUR")), GERMAN);
        assertEquals(List.of("Seite", "Seite"), different.series("Ergebnis je Aktie").stream().map(FundamentalFigure::origin).toList(),
                "values that count differently never stand in one series");
    }

    @Test void oneSourceThatFailsHidesNothingOfTheOther() {
        List<Boolean> asked = new ArrayList<>();
        CompanyReportsPort broken = new CompanyReportsPort() {
            @Override public String label() { return "SEC EDGAR"; }
            @Override public Optional<Reports> reports(String isin, String name) {
                asked.add(true);
                throw new IllegalStateException("Die SEC antwortet mit Status 500.");
            }
        };
        JoinedSecurityInfo port = new JoinedSecurityInfo(pages(page(AMERICAN, "Demo Corp", figure("Umsatz", "2025", "52.0", "Mrd. USD")), null), broken, null, CLOCK);
        SecurityFundamentals joined = port.collectFundamentals(AMERICAN);
        assertTrue(joined.available());
        assertEquals("SEC EDGAR nicht gelesen: Die SEC antwortet mit Status 500.", joined.error());
        assertTrue(port.partial(joined));
        assertFalse(port.incomplete(joined), "not again with every look at the window");
        JoinedSecurityInfo later = new JoinedSecurityInfo(pages(null, null), broken, null, Clock.offset(CLOCK, Duration.ofHours(2)));
        assertTrue(later.incomplete(joined), "but once an hour is over");
    }

    @Test void snapshotsFromBeforeTheJoinAreCompleted() {
        assertTrue(joinedPort(null, null).incomplete(page(AMERICAN, "Demo Corp", figure("Umsatz", "2025", "52.0", "Mrd. USD"))));
        assertFalse(joinedPort(null, null).incomplete(failing(AMERICAN)));
    }

    // ── Analysts ───────────────────────────────────────────────

    @Test void withoutALoginTheCountsOfAnotherServiceStandIn() {
        AnalystOpinions locked = new AnalystOpinions(AMERICAN, "Demo Corp", NOW, "Seite", "https://pages.example", DataAvailability.LOGIN_REQUIRED, false, null, List.of(), null);
        AnalystOpinions counts = new AnalystOpinions(AMERICAN, "", NOW, "Zähler", "https://counts.example", DataAvailability.AVAILABLE, false,
                new AnalystConsensus(30, 5, 1, 36, null, null, null, "", null, false), List.of(), null);
        AnalystOpinions joined = joinedPort(pages(null, locked), rated(counts)).collectAnalysts(AMERICAN);
        assertEquals("Zähler", joined.source());
        assertEquals(30, joined.provider().orElseThrow().buy());
        assertEquals("Demo Corp", joined.name());
        assertEquals("Einzelne Bewertungen mit Kurszielen zeigt comdirect nach der Anmeldung", joined.error());

        assertSame(locked, joinedPort(pages(null, locked), rated(null)).collectAnalysts(AMERICAN));
        AnalystOpinions refused = joinedPort(pages(null, locked), new AnalystRatingsPort() {
            @Override public String label() { return "Zähler"; }
            @Override public Optional<AnalystOpinions> ratings(String isin, String name) { throw new IllegalStateException("abgelehnt"); }
        }).collectAnalysts(AMERICAN);
        assertEquals(DataAvailability.LOGIN_REQUIRED, refused.availability());
        assertEquals("Zähler nicht gelesen: abgelehnt", refused.error());
    }

    @Test void theBrokersSingleRatingsComeFirst() {
        AnalystOpinions single = new AnalystOpinions(AMERICAN, "Demo Corp", NOW, "Seite", "https://pages.example", DataAvailability.AVAILABLE, true, null,
                List.of(new AnalystRating("Demo Bank", null, AnalystRating.Recommendation.BUY, "Kaufen", null, new BigDecimal("100"), "USD", "")), null);
        assertSame(single, joinedPort(pages(null, single), new AnalystRatingsPort() {
            @Override public String label() { return "Zähler"; }
            @Override public Optional<AnalystOpinions> ratings(String isin, String name) { throw new AssertionError("not asked"); }
        }).collectAnalysts(AMERICAN));
    }

    // ── Helpers ────────────────────────────────────────────────

    private static SecurityFundamentals join(SecurityFundamentals page, CompanyReportsPort.Reports filed, String isin) {
        return new JoinedSecurityInfo(pages(page, null), new CompanyReportsPort() {
            @Override public String label() { return "SEC EDGAR"; }
            @Override public Optional<Reports> reports(String asked, String name) { return Optional.of(filed); }
        }, null, CLOCK).collectFundamentals(isin);
    }

    private static JoinedSecurityInfo joinedPort(SecurityInfoPort pages, AnalystRatingsPort ratings) {
        return new JoinedSecurityInfo(pages == null ? pages(null, null) : pages, null, ratings, CLOCK);
    }

    private static SecurityInfoPort pages(SecurityFundamentals fundamentals, AnalystOpinions analysts) {
        return new SecurityInfoPort() {
            @Override public SecurityFundamentals collectFundamentals(String isin) { return fundamentals; }
            @Override public AnalystOpinions collectAnalysts(String isin) { return analysts; }
        };
    }

    private static AnalystRatingsPort rated(AnalystOpinions opinions) {
        return new AnalystRatingsPort() {
            @Override public String label() { return "Zähler"; }
            @Override public Optional<AnalystOpinions> ratings(String isin, String name) { return Optional.ofNullable(opinions); }
        };
    }

    private static SecurityFundamentals page(String isin, String name, FundamentalFigure... figures) {
        return new SecurityFundamentals(isin, "DEMO01", name, NOW, "Seite", "https://pages.example/" + isin, DataAvailability.AVAILABLE, false,
                new CompanyProfile(name, "Beschreibung", "", "Halbleiter", "", Map.of("Geschäftsjahr", "31.12.")), List.of(figures), List.of(), null);
    }

    private static SecurityFundamentals failing(String isin) {
        return new SecurityFundamentals(isin, "", "", NOW, "Seite", "", DataAvailability.ERROR, false, CompanyProfile.empty(), List.of(), List.of(), "kaputt");
    }

    private static CompanyReportsPort.Reports filed(String name, boolean certain, FundamentalFigure... figures) {
        return new CompanyReportsPort.Reports(new SecurityFundamentals("", "", name, NOW, "SEC EDGAR", "https://sec.example", DataAvailability.AVAILABLE, false,
                new CompanyProfile(name, "", "", "Semiconductors", "", Map.of("Symbol (USA)", "DEMO")), List.of(figures), List.of(), null), certain);
    }

    private static FundamentalFigure figure(String label, String period, String value, String unit) {
        return new FundamentalFigure(label, period, new BigDecimal(value), unit, Kind.HISTORICAL, value.replace('.', ','));
    }

    private static FundamentalFigure estimate(String label, String period, String value, String unit) {
        return new FundamentalFigure(label, period, new BigDecimal(value), unit, Kind.ESTIMATE, value.replace('.', ','));
    }

    private static FundamentalFigure own(String label, String period, String value, String unit) {
        return new FundamentalFigure(label, period, new BigDecimal(value), unit, Kind.HISTORICAL, value.replace('.', ','), "SEC EDGAR, 10-K");
    }
}
