package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.briefing.CompanyFacts.Fact;
import com.aresstack.aitrader.application.briefing.CompanyFacts.Person;
import com.aresstack.aitrader.application.briefing.CompanyFacts.Share;
import com.aresstack.aitrader.application.fundamentals.CompanyFigures;
import com.aresstack.aitrader.domain.CompanyProfile;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.FundamentalFigure.Kind;
import com.aresstack.aitrader.domain.InfoSection;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the profile of an invented company says besides its business. */
class CompanyFactsTest {
    private static FundamentalFigure figure(String label, String period, String value, String unit) {
        return new FundamentalFigure(label, period, new BigDecimal(value), unit, period.isEmpty() ? Kind.CURRENT : Kind.HISTORICAL, null);
    }

    private static CompanyFigures company(CompanyProfile profile, List<FundamentalFigure> figures, InfoSection... sections) {
        return CompanyFigures.of(List.of(new SecurityFundamentals("XX0000000017", "", "Demo", Instant.parse("2026-03-01T10:00:00Z"), "Demo", "",
                DataAvailability.AVAILABLE, true, profile, figures, List.of(), DataAvailability.AVAILABLE, List.of(sections), null)));
    }

    private static CompanyProfile profile(String branch, String country, String... attributes) {
        Map<String, String> kept = new LinkedHashMap<>();
        for (int i = 0; i < attributes.length; i += 2) kept.put(attributes[i], attributes[i + 1]);
        return new CompanyProfile("Demo", "", "", branch, country, kept);
    }

    private static String value(List<Fact> facts, String name) {
        return facts.stream().filter(fact -> fact.name().equals(name)).map(Fact::value).findFirst().orElse(null);
    }

    @Test void theProvidersNamesBecomePlainOnesAndNothingIsSaidTwice() {
        CompanyFacts facts = CompanyFacts.of(company(profile("Standardsoftw.", "Deutschland", "Wertpapiertyp", "Stammaktie", "Geschäftsjahr", "31.12.", "Marktkapital.", "211,53 Mrd. EUR",
                "Streubesitz", "75,16 %", "Stücke", "1,13 Mrd.", "Symbol", "DEM", "ISIN", "XX0000000017", "Kontakt", "Demo SE,  Musterstraße 1", "Telefon", "+49-1", "Internet", "www.demo.example"),
                List.of(figure("Marktkapital.", "", "211.53", "Mrd. EUR"), figure("Streubesitz", "", "75.16", "%"), figure("Stücke", "", "1.13", "Mrd."),
                        figure("Umsatz", "2024", "34", "Mrd. EUR"), figure("Umsatz", "2025", "36.8", "Mrd. EUR"), figure("Mitarbeiter (Anzahl)", "2025", "110650", ""))),
                new CompanyDirectory.Entry("XX0000000017", "Software", "Verkauft Programme für Betriebe."), new BigDecimal("200"), "EUR");
        assertEquals(List.of("Branche", "Land", "Börsenwert", "Umsatz 2025", "Mitarbeiter", "Aktien", "Streubesitz", "Aktienart", "Geschäftsjahr endet am"),
                facts.facts().stream().map(Fact::name).toList());
        assertEquals("Software", value(facts.facts(), "Branche"), "der eigene Name der Branche geht vor");
        assertEquals("226 Mrd. €", value(facts.facts(), "Börsenwert"), "mit dem Kurs von heute");
        assertEquals("36,8 Mrd. €", value(facts.facts(), "Umsatz 2025"));
        assertEquals("110.650 (2025)", value(facts.facts(), "Mitarbeiter"));
        assertEquals("1,1 Mrd.", value(facts.facts(), "Aktien"));
        assertEquals("75 %", value(facts.facts(), "Streubesitz"));
        assertEquals(List.of(new Fact("Adresse", "Demo SE, Musterstraße 1", ""), new Fact("Telefon", "+49-1", "")), facts.contact());
        assertEquals("https://www.demo.example", facts.website());
        assertTrue(facts.facts().stream().skip(2).noneMatch(fact -> fact.explanation().isBlank()), "jede Zahl ist erklärt");
    }

    @Test void theProvidersPortraitStandsBelowTheShortOneAndKeepsItsAuthor() {
        String said = "Die Demo SE entwickelt Programme für kleine und große Betriebe in Europa. Sie hat viele Kunden in der Industrie und wächst seit Jahren. Quelle: Demo Research GmbH";
        CompanyProfile profile = new CompanyProfile("Demo", said, "", "", "", Map.of());
        CompanyFacts own = CompanyFacts.of(company(profile, List.of()), new CompanyDirectory.Entry("XX0000000017", "Software", "Verkauft Programme für Betriebe."), null, "");
        assertEquals("Verkauft Programme für Betriebe.", own.portrait());
        assertEquals("Die Demo SE entwickelt Programme für kleine und große Betriebe in Europa. Sie hat viele Kunden in der Industrie und wächst seit Jahren.", own.story());
        assertEquals("Demo Research GmbH", own.author());
        CompanyFacts theirs = CompanyFacts.of(company(profile, List.of()), null, null, "");
        assertEquals("Die Demo SE entwickelt Programme für kleine und große Betriebe in Europa.", theirs.portrait());
        assertEquals("Sie hat viele Kunden in der Industrie und wächst seit Jahren.", theirs.story(), "nichts steht zweimal da");
    }

    @Test void withoutAPriceTheProvidersMarketValueStands() {
        CompanyFacts facts = CompanyFacts.of(company(profile("Handel", ""), List.of(figure("Marktkapital.", "", "5", "Mrd. USD"))), null, null, "");
        assertEquals("5 Mrd. $", value(facts.facts(), "Börsenwert"));
        assertEquals("Handel", value(facts.facts(), "Branche"));
        assertEquals("", facts.website());
    }

    @Test void whatOnlyThePortraitNamesIsNotLost() {
        CompanyFacts facts = CompanyFacts.of(company(profile("Handel", "Demoland", "Sitz", "Demostadt", "Mitarbeiter", "15000", "Aktien im Umlauf", "390 Mio.", "Streubesitz", "62 %",
                "Marktkapital.", "5 Mrd. EUR"), List.of()), null, null, "");
        assertEquals(List.of("Branche", "Land", "Börsenwert", "Mitarbeiter", "Aktien", "Streubesitz", "Sitz"), facts.facts().stream().map(Fact::name).toList());
        assertEquals("15.000", value(facts.facts(), "Mitarbeiter"));
        assertEquals("390 Mio.", value(facts.facts(), "Aktien"));
        assertTrue(facts.facts().stream().skip(2).limit(4).noneMatch(fact -> fact.explanation().isBlank()), "auch dann erklärt");
    }

    @Test void ownersAndHoldingsStandWithTheLargestPartFirst() {
        CompanyFacts facts = CompanyFacts.of(company(null, List.of(),
                new InfoSection(SecurityFundamentals.OWNERS, List.of("Aktionär", "Anteil"), List.of(List.of("Gründerin", "5,11 %"), List.of("Unbekannt", "--"), List.of("Streubesitz", "75,16 %"))),
                new InfoSection(SecurityFundamentals.MANAGEMENT, List.of("Name", "Funktion"), List.of(List.of("Dr. Erika Muster", "Vorsitzende"), List.of("Hans Beispiel", ""))),
                new InfoSection(SecurityFundamentals.SUPERVISORS, List.of("Name", "Funktion"), List.of(List.of("Petra Probe"))),
                new InfoSection(SecurityFundamentals.HOLDINGS, List.of("Unternehmen", "Anteil"), List.of(List.of("Tochter GmbH", "89,87 %")))), null, null, "");
        assertEquals(List.of(new Share("Streubesitz", new BigDecimal("75.16")), new Share("Gründerin", new BigDecimal("5.11")), new Share("Unbekannt", null)), facts.owners());
        assertEquals(List.of(new Person("Dr. Erika Muster", "Vorsitzende"), new Person("Hans Beispiel", "")), facts.management());
        assertEquals(List.of(new Person("Petra Probe", "")), facts.supervisors());
        assertEquals(List.of(new Share("Tochter GmbH", new BigDecimal("89.87"))), facts.holdings());
    }

    @Test void nothingKnownIsEmpty() {
        assertTrue(CompanyFacts.of(CompanyFigures.none(), null, null, "").isEmpty());
    }
}
