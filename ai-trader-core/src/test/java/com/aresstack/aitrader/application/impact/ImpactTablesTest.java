package com.aresstack.aitrader.application.impact;

import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.WorldCountries;
import com.aresstack.aitrader.application.world.WorldTopic;
import com.aresstack.aitrader.application.world.WorldTopics;
import com.aresstack.aitrader.domain.Isin;
import com.aresstack.aitrader.domain.world.CaseDirection;
import com.aresstack.aitrader.domain.world.Certainty;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The tables behind the impact chain are written by hand; these are the promises they keep. */
class ImpactTablesTest {
    private final Industries industries = Industries.bundled();
    private final Companies companies = Companies.bundled(industries);
    private final ImpactRules rules = ImpactRules.bundled();

    @Test
    void everyCompanyHasAValidIsinAndKnownIndustries() {
        assertTrue(companies.all().size() > 600);
        for (Company company : companies.all()) {
            assertTrue(Isin.valid(company.isin()), company.name() + " " + company.isin());
            assertFalse(company.industries().isEmpty(), company.name());
            for (String code : company.industries()) assertTrue(industries.find(code).isPresent(), company.name() + ": " + code);
            assertEquals(2, company.home().length(), company.name());
        }
    }

    @Test
    void whateverIsNotAGuessNamesASource() {
        for (String set : rules.sets()) {
            for (ImpactRules.Rule rule : rules.rules(set)) {
                String line = set + " " + rule.target() + ": " + rule.towards();
                boolean known = rule.everyIndustry() || industries.find(rule.target()).isPresent() || companies.find(rule.target()).isPresent();
                assertTrue(known, line);
                // The share of sales or supplies itself is the evidence of a rule about it; its source stands with the share.
                boolean measured = rule.reach().kind() == Reach.Kind.SALES || rule.reach().kind() == Reach.Kind.SUPPLY;
                if (rule.certainty() != Certainty.GUESS && !measured) assertFalse(rule.sources().isEmpty(), line);
                for (CaseDirection direction : List.of(CaseDirection.TOWARDS, CaseDirection.BACK)) {
                    assertTrue(rule.reason(direction).endsWith("."), line);
                    assertTrue(rule.reason(direction).length() < 230, "a reason is one or two sentences: " + line);
                }
            }
        }
        for (Source source : rules.sources()) {
            assertTrue(source.url().startsWith("https://"), source.id());
            assertFalse(source.describe().isBlank(), source.id());
        }
    }

    @Test
    void everyEventHasRulesAndEveryRuleAnEvent() {
        Set<String> used = new HashSet<>();
        for (WorldTopic topic : WorldTopics.bundled().topics()) {
            for (String set : topic.rules().split("\\s+")) {
                assertTrue(rules.sets().contains(set), topic.id() + " names " + set);
                used.add(set);
            }
        }
        assertEquals(used, new HashSet<>(rules.sets()));
    }

    @Test
    void theRulesOnlyNameCountriesTheWindowCanWrite() {
        WorldCountries countries = WorldCountries.bundled(HeadlinePlaces.bundled());
        for (String set : rules.sets()) {
            for (ImpactRules.CountryRule rule : rules.countries(set)) {
                boolean euroArea = rule.country().equals(HeadlinePlaces.EURO_AREA);
                assertTrue(euroArea || !countries.brief(rule.country()).equals(rule.country()), rule.country());
                if (rule.certainty() != Certainty.GUESS) assertFalse(rule.sources().isEmpty(), rule.reason());
            }
        }
    }

    @Test
    void everyShareOfSalesOrPurchasesIsReadableAndAddsUp() {
        WorldCountries countries = WorldCountries.bundled(HeadlinePlaces.bundled());
        for (String[] row : TableFile.rows("exposures.tsv", 6)) assertTrue(companies.find(row[0]).isPresent(), "no company: " + String.join(" ", row));
        for (Company company : companies.all()) {
            double sold = 0, bought = 0;
            Set<String> seen = new HashSet<>();
            for (ImpactRules.Exposure exposure : rules.exposures(company.isin())) {
                String line = company.name() + " " + exposure.country() + " " + exposure.what();
                assertTrue(seen.add(exposure.supply() + exposure.country()), "one line for each country and direction: " + line);
                assertFalse(countries.brief(exposure.country()).equals(exposure.country()), line);
                assertTrue(exposure.source() != null && !exposure.period().isBlank(), line);
                assertTrue(exposure.percent() > 0 && exposure.percent() <= 100, line);
                assertTrue(exposure.whole().matches("(des|der) \\p{L}+"), line);
                if (exposure.supply()) bought += exposure.percent();
                else sold += exposure.percent();
            }
            // Casinos count what one resort sells to the other, so the parts may add up to a little more than the whole.
            assertTrue(sold <= 100.5 && bought <= 100.5, company.name() + ": " + sold + " and " + bought);
        }
    }

    @Test
    void foreignIndustryLabelsAreUnderstood() {
        assertEquals("halbleiter", code("Semiconductors & Related Devices"));
        assertEquals("airlines", code("Fluggesellschaften"));
        assertEquals("banken", code("Banken"));
        assertEquals("ruestung", code("Rüstung"));
        assertEquals("autos", code("Fahrzeugbau"));
        assertEquals("oelgas", code("Öl und Gas"));
        assertEquals("gold", code("Goldförderer"));
        assertEquals("oelservice", code("Öldienste"));
        assertEquals("", code("Frei erfundenes Gewerbe"));
    }

    private String code(String label) {
        return industries.named(label).map(Industry::code).orElse("");
    }

    @Test
    void aHeadlineNamesCompaniesByTheirUsualNames() {
        assertEquals(Set.of("US67066G1040"), companies.named("Nvidia says China sales will fall"));
        assertTrue(companies.named("An apple a day").isEmpty());
        assertEquals("Volkswagen", companies.search("VW").get(0).name());
        assertEquals("Nvidia", companies.search("nvidia").get(0).name());
        assertTrue(companies.search("Gibt es nicht AG").isEmpty());
    }
}
