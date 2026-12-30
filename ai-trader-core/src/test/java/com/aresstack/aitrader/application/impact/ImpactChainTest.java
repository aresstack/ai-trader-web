package com.aresstack.aitrader.application.impact;

import com.aresstack.aitrader.application.impact.CaseImpact.CompanyStep;
import com.aresstack.aitrader.application.impact.CaseImpact.IndustryStep;
import com.aresstack.aitrader.application.impact.ImpactRules.Exposure;
import com.aresstack.aitrader.application.world.CaseFixture;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.WorldCountries;
import com.aresstack.aitrader.domain.world.CaseDirection;
import com.aresstack.aitrader.domain.world.Certainty;
import com.aresstack.aitrader.domain.world.WorldCase;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The chain is tried on real events and a few invented companies, so the test says what a user would read. */
class ImpactChainTest {
    private static final String CHIPS = "XX0000000001", PLANES = "XX0000000002", OIL = "XX0000000003", CARS = "XX0000000004",
            MIXED = "XX0000000005", SHOES = "XX0000000006", FOREIGN_CHIPS = "XX0000000007";

    private final Industries industries = Industries.bundled();
    private final Companies companies = new Companies(List.of(
            row(CHIPS, "Demo Chips", "halbleiter", "US", "US", "Demo Chips"),
            row(PLANES, "Demo Air", "airlines", "US", "US", "Demo Air"),
            row(OIL, "Demo Oil", "oelgas", "US", "US", "Demo Oil"),
            row(CARS, "Demo Wagen", "autos", "DE", "DE", "Demo Wagen"),
            row(MIXED, "Demo Misch", "software,oelgas", "US", "US", ""),
            row(SHOES, "Demo Schuh", "mode", "DE", "DE", ""),
            row(FOREIGN_CHIPS, "Demo Halbleiter Asien", "halbleiter", "TW", "US", "")), industries);
    private final Source report = new Source("bericht", "Demo Chips: Geschäftsbericht 2025", "2026-02-01", "https://demo.invalid/bericht");
    private final Map<String, List<Exposure>> links = Map.of(
            CHIPS, List.of(new Exposure(CHIPS, "CN", 24.0, "Umsatz", "2025", report)),
            SHOES, List.of(new Exposure(SHOES, "CN", 6.0, "Umsatz", "2025", report)));
    private final ImpactChain chain = new ImpactChain(ImpactRules.bundled(), companies, WorldCountries.bundled(HeadlinePlaces.bundled()),
            isin -> links.getOrDefault(isin, List.of()));

    private static String[] row(String isin, String name, String industries, String home, String market, String names) {
        return new String[]{isin, name, industries, home, market, "2", names};
    }

    private static WorldCase event(String... lines) {
        return CaseFixture.cases(lines).read().cases().get(0);
    }

    private static CompanyStep step(CaseImpact impact, String isin) {
        return impact.company(isin).orElseThrow(() -> new AssertionError(isin + " nicht betroffen"));
    }

    @Test
    void dearerOilHurtsAirlinesAndHelpsProducers() {
        CaseImpact impact = chain.of(event("2026-12-29T07:00:00Z | Reuters | Oil prices climb on supply fears"), null, List.of());

        assertTrue(impact.reported());
        assertEquals(Effect.HURTS, step(impact, PLANES).effect());
        assertEquals(Effect.HELPS, step(impact, OIL).effect());
        assertFalse(step(impact, PLANES).reasons().get(0).sources().isEmpty());
        IndustryStep airlines = impact.industries().stream().filter(step -> step.title().equals("Fluggesellschaften")).findFirst().orElseThrow();
        assertEquals(Certainty.PROVEN, airlines.certainty());
        assertEquals(1, airlines.american());
        assertEquals(Certainty.LIKELY, step(impact, PLANES).certainty(), "a rule about an industry never proves anything about one company");
    }

    @Test
    void theOppositeAssumptionTurnsTheChainRound() {
        WorldCase oil = event("2026-12-29T07:00:00Z | Reuters | Oil prices climb on supply fears");
        CaseImpact fall = chain.of(oil, CaseDirection.BACK, List.of());

        assertFalse(fall.reported());
        assertEquals(Effect.HELPS, step(fall, PLANES).effect());
        assertEquals(Effect.HURTS, step(fall, OIL).effect());
        assertFalse(step(fall, OIL).reasons().get(0).text().equals(step(chain.of(oil, null, List.of()), OIL).reasons().get(0).text()));
    }

    @Test
    void aSideBusinessIsOnlyAGuessAndSaysWhichPartIsMeant() {
        CompanyStep step = step(chain.of(event("2026-12-29T07:00:00Z | Reuters | Oil prices climb"), null, List.of()), MIXED);

        assertEquals(Certainty.GUESS, step.certainty());
        assertEquals("Öl- und Gasförderer", step.reasons().get(0).part());
    }

    @Test
    void aDocumentedShareOfSalesProvesTheConnection() {
        CaseImpact impact = chain.of(event("2026-12-29T07:00:00Z | Reuters | Trump raises tariffs on China again"), null, List.of());

        CompanyStep chips = step(impact, CHIPS);
        assertEquals(Certainty.PROVEN, chips.certainty());
        assertEquals(Effect.HURTS, chips.effect());
        assertTrue(chips.reasons().get(0).text().startsWith("24 % des Umsatzes entstehen in China (2025)."), chips.reasons().get(0).text());
        assertEquals(report, chips.reasons().get(0).sources().get(0));
        CompanyStep shoes = step(impact, SHOES);
        assertEquals(Certainty.LIKELY, shoes.certainty(), "six percent are no essential part");
    }

    @Test
    void ownSharesComeFirst() {
        Company mine = companies.outside("XX0000000099", "Meine Fluglinie", "Fluggesellschaften");
        CaseImpact impact = chain.of(event("2026-12-29T07:00:00Z | Reuters | Oil prices climb"), null, List.of(mine));

        assertEquals("Meine Fluglinie", impact.companies().get(0).company().name());
        assertTrue(impact.companies().get(0).own());
        assertEquals(1, impact.own().size());
    }

    @Test
    void aCompanyInTheHeadlinesIsReachedEvenWithoutARule() {
        CaseImpact impact = chain.of(event("2026-12-29T07:00:00Z | Reuters | Oil prices climb, Demo Wagen feels it",
                "2026-12-28T07:00:00Z | Reuters | Oil prices climb while Demo Chips waits"), null, List.of());

        CompanyStep cars = step(impact, CHIPS);
        assertEquals(1, cars.named());
        assertEquals(Certainty.PROVEN, cars.certainty());
        assertEquals(Effect.OPEN, cars.effect());
    }

    @Test
    void homeAndAbroadAreToldApart() {
        CaseImpact impact = chain.of(event("2026-12-29T14:00:00Z | Reuters | Trump raises tariffs on semiconductors"), null, List.of());

        assertEquals(Effect.HURTS, step(impact, FOREIGN_CHIPS).effect());
        assertEquals(Effect.MIXED, step(impact, CHIPS).effect());
        List<String> titles = impact.industries().stream().map(IndustryStep::title).toList();
        assertTrue(titles.contains("Halbleiter außerhalb der USA"), titles.toString());
        assertTrue(titles.contains("Halbleiter aus den USA"), titles.toString());
    }

    @Test
    void aDisputeReachesTheCarMakersOfThePartnerOnly() {
        CaseImpact europe = chain.of(event("2026-12-29T07:00:00Z | Reuters | Trump raises tariffs on EU goods"), null, List.of());
        CaseImpact china = chain.of(event("2026-12-29T07:00:00Z | Reuters | Trump raises tariffs on China again"), null, List.of());

        assertEquals("EU", europe.worldCase().partner());
        assertEquals(Effect.HURTS, step(europe, CARS).effect());
        assertTrue(china.company(CARS).isEmpty());
        assertTrue(china.industries().stream().noneMatch(step -> step.companies().isEmpty()), "an industry without a listed company helps nobody");
    }

    @Test
    void theCountriesSayWhyTheyAreInvolved() {
        CaseImpact impact = chain.of(event("2026-12-29T14:00:00Z | Reuters | Trump raises tariffs on semiconductors from Taiwan"), null, List.of());

        assertEquals("USA", impact.countries().get(0).name());
        assertTrue(impact.countries().get(0).acting());
        CaseImpact.CountryStep taiwan = impact.countries().stream().filter(step -> step.code().equals("TW")).findFirst().orElseThrow();
        assertFalse(taiwan.acting());
        assertEquals(Certainty.PROVEN, taiwan.certainty());
        assertTrue(taiwan.reasons().stream().anyMatch(reason -> reason.text().contains("TSMC")));
    }

    @Test
    void theWayBackListsTheEventsOfOneShare() {
        List<WorldCase> cases = CaseFixture.cases(
                "2026-12-29T07:00:00Z | Reuters | Oil prices climb",
                "2026-12-29T08:00:00Z | Reuters | Trump raises tariffs on semiconductors",
                "2026-12-29T09:00:00Z | Reuters | Trump raises tariffs on China again").read().cases();

        List<ImpactChain.CompanyCase> chips = chain.cases(companies.find(CHIPS).orElseThrow(), cases);

        assertEquals("Handelsstreit zwischen den USA und China", chips.get(0).worldCase().title(), "the proven connection comes first");
        assertEquals(2, chips.size());
    }

    @Test
    void anOwnEntryDoesNotReplaceAPublishedFigure() {
        String nvidia = "US67066G1040";
        ImpactChain real = new ImpactChain(ImpactRules.bundled(), Companies.bundled(industries), WorldCountries.bundled(HeadlinePlaces.bundled()),
                isin -> List.of(new Exposure(nvidia, "CN", null, "Umsatz", "", report), new Exposure(nvidia, "DE", 3.0, "Umsatz", "2025", report)));

        List<Exposure> known = real.exposures(nvidia);
        assertTrue(known.stream().anyMatch(exposure -> exposure.country().equals("CN") && exposure.percent() != null));
        assertTrue(known.stream().anyMatch(exposure -> exposure.country().equals("DE")));
        assertEquals("Die Firma verkauft auch in China.", real.describe(new Exposure(nvidia, "CN", null, "Umsatz", "", report)));
    }
}
