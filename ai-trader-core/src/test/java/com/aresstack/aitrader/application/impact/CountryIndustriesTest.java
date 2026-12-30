package com.aresstack.aitrader.application.impact;

import com.aresstack.aitrader.application.briefing.CompanyDirectory;
import com.aresstack.aitrader.application.impact.CountryIndustries.Country;
import com.aresstack.aitrader.application.impact.CountryIndustries.Firm;
import com.aresstack.aitrader.application.impact.CountryIndustries.Part;
import com.aresstack.aitrader.application.research.sectors.StockSectors;
import com.aresstack.aitrader.domain.Isin;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which industries a country is known for: the tables behind it, and that the answer is the one people expect. */
class CountryIndustriesTest {
    private static final Industries INDUSTRIES = Industries.bundled();
    private static final Companies COMPANIES = Companies.bundled(INDUSTRIES);
    private static final CountryIndustries WORLD = CountryIndustries.bundled(COMPANIES, new StockSectors());
    private static final IndustryGroups GROUPS = IndustryGroups.bundled();

    private static List<String> typical(String country) {
        return WORLD.country(country).orElseThrow().typical().stream().map(part -> part.group().label()).toList();
    }

    private static List<String> firstThree(String country) {
        return typical(country).stream().limit(3).toList();
    }

    // ── The tables ──────────────────────────────────────────────

    @Test
    void everyIndustryOfTheDirectoryBelongsToExactlyOneGroup() {
        Set<String> grouped = new TreeSet<>();
        for (IndustryGroup group : GROUPS.all()) {
            for (String industry : group.industries()) assertTrue(grouped.add(industry), industry + " stands in two groups");
        }
        assertEquals(new TreeSet<>(CompanyDirectory.bundled().industries()), grouped);
        for (String industry : grouped) assertTrue(StockSectors.sectorOf(industry).isPresent(), industry + " has no sector");
    }

    @Test
    void everyCompanyHasAValidIsinAnIndustryAndASize() {
        Set<String> isins = new HashSet<>();
        for (Country country : WORLD.countries()) {
            assertFalse(country.basis().isBlank(), country.code());
            for (Firm firm : country.firms()) {
                String line = country.code() + " " + firm.name();
                assertTrue(firm.isin().isEmpty() || Isin.valid(firm.isin()), line + " " + firm.isin());
                assertTrue(firm.isin().isEmpty() || isins.add(firm.isin()), line + " stands there twice");
                assertFalse(GROUPS.of(firm.industry()).unknown(), line + " has no industry: " + firm.industry());
                assertTrue(firm.size() >= 0 && firm.size() <= 3, line);
            }
        }
        assertTrue(WORLD.countries().size() >= 55);
    }

    @Test
    void theLargestCompaniesStandFirst() {
        assertEquals("SAP", WORLD.country("DE").orElseThrow().firms().getFirst().name());
        for (Country country : WORLD.countries()) {
            for (Part part : country.parts()) {
                List<Integer> sizes = part.firms().stream().map(Firm::size).toList();
                assertEquals(sizes.stream().sorted().toList(), sizes, country.code() + " " + part.group().label());
            }
        }
    }

    // ── What a country is known for ─────────────────────────────

    @Test
    void germanyIsKnownForCarsAndPharma() {
        assertEquals("Autos", typical("DE").getFirst());
        assertTrue(typical("DE").contains("Pharma und Gesundheit"), typical("DE").toString());
        Part cars = WORLD.country("DE").orElseThrow().typical().getFirst();
        assertTrue(cars.firms().stream().anyMatch(firm -> firm.name().equals("Volkswagen")));
        assertTrue(cars.percent() > 3 * cars.usual(), "far more than in a usual country");
    }

    @Test
    void otherCountriesAreKnownForWhatPeopleKnowThemFor() {
        assertTrue(firstThree("TW").contains("Halbleiter"), typical("TW").toString());
        assertTrue(firstThree("KR").contains("Halbleiter"), typical("KR").toString());
        assertTrue(firstThree("NL").contains("Halbleiter"), typical("NL").toString());
        assertTrue(firstThree("US").contains("Software und Internet"), typical("US").toString());
        assertTrue(firstThree("CH").contains("Pharma und Gesundheit"), typical("CH").toString());
        assertTrue(firstThree("FR").contains("Mode und Luxus"), typical("FR").toString());
        assertTrue(firstThree("JP").contains("Autos"), typical("JP").toString());
        assertEquals("Öl und Gas", typical("NO").getFirst());
        assertEquals("Öl und Gas", typical("SA").getFirst());
        assertEquals("Bergbau und Metalle", typical("AU").getFirst());
    }

    @Test
    void whatEveryKindOfCompanyEndsUpInIsNeverTypical() {
        for (Country country : WORLD.countries()) {
            assertTrue(country.typical().stream().noneMatch(part -> part.group().rest()), country.code());
            if (!country.known()) assertTrue(country.typical().isEmpty(), country.code());
            double all = country.parts().stream().mapToDouble(Part::percent).sum();
            assertEquals(100, all, 0.001, country.code());
        }
    }

    @Test
    void anIndustryHasItsStrongestCountries() {
        List<String> chips = WORLD.strongest(IndustryChoice.ofIndustry("Halbleiter")).stream().map(Country::code).toList();
        assertEquals("TW", chips.getFirst());
        assertTrue(chips.indexOf("KR") < 4 && chips.indexOf("NL") < 4 && chips.contains("US") && chips.contains("DE"), chips.toString());
        List<String> cars = WORLD.strongest(GROUPS.named("Autos").orElseThrow()).stream().map(Country::code).toList();
        assertTrue(cars.indexOf("DE") < 4, cars.toString());
        assertFalse(cars.contains("NO"));
    }

    // ── A country of a few lines ────────────────────────────────

    private static CountryIndustries of(List<String[]> rows, List<String[]> companies) {
        return new CountryIndustries(rows, Map.of("AA", "Beispiel-Index"), new Companies(companies, INDUSTRIES), List.of(),
                isin -> Optional.empty(), GROUPS);
    }

    private static String[] row(String country, String name, int size, String industry) {
        return new String[] {country, "-", name, String.valueOf(size), industry};
    }

    @Test
    void aGiantWeighsMoreThanSmallCompanies() {
        CountryIndustries world = of(List.of(row("AA", "Riese", 0, "Pharma"), row("AA", "Eins", 3, "Banken"), row("AA", "Zwei", 3, "Banken"),
                row("AA", "Drei", 3, "Versorger"), row("AA", "Vier", 3, "Immobilien"),
                row("BB", "Fünf", 2, "Banken"), row("BB", "Sechs", 2, "Banken"), row("BB", "Sieben", 2, "Versorger"),
                row("BB", "Acht", 2, "Immobilien"), row("BB", "Neun", 2, "Chemie")), List.of());
        Country country = world.country("AA").orElseThrow();
        assertEquals("Beispiel-Index", country.basis());
        assertEquals(100.0 * 8 / 12, country.parts().getFirst().percent(), 0.001);
        assertEquals("Pharma und Gesundheit", country.typical().getFirst().group().label(), "one giant is enough");
        Country other = world.country("BB").orElseThrow();
        assertEquals("Banken und Börsen", other.typical().getFirst().group().label(), "two of five are more than chance");
        assertEquals(1, other.typical().size(), "one company of a trade says nothing");
        assertEquals(40, other.percent(GROUPS.named("Banken").orElseThrow()), 0.001);
    }

    @Test
    void tooFewCompaniesSayNothing() {
        CountryIndustries world = of(List.of(row("AA", "Eins", 0, "Pharma"), row("AA", "Zwei", 0, "Pharma")), List.of());
        Country country = world.country("AA").orElseThrow();
        assertFalse(country.known());
        assertTrue(country.typical().isEmpty());
        assertTrue(world.strongest(GROUPS.named("Pharma").orElseThrow()).isEmpty());
    }

    @Test
    void aSecondShareClassIsTheSameCompany() {
        CountryIndustries world = of(List.<String[]>of(row("AA", "Beispiel", 0, "Internet")), List.<String[]>of(
                new String[] {"XX0000DEMOA9", "Beispiel C", "software", "AA", "US", "1", ""},
                new String[] {"XX0000DEMOB7", "Anders", "software", "AA", "US", "2", ""}));
        Country country = world.country("AA").orElseThrow();
        assertEquals(List.of("Beispiel", "Anders"), country.firms().stream().map(Firm::name).toList());
        assertEquals("Beispiel", world.firm("XX0000DEMOA9").orElseThrow().name());
        Part unknown = country.parts().getLast();
        assertTrue(unknown.group().unknown(), "a company nobody has sorted is shown as such, not guessed");
        assertEquals("Ohne Zuordnung", unknown.group().label());
    }

    @Test
    void inventedCompaniesStandBesideTheRealOnesAndHardlyCount() {
        StockSectors sectors = new StockSectors();
        sectors.add(List.of(new StockSectors.Classified("XX0000DEMOA9", "DMA", Sector.DISCRETIONARY, "Fahrzeugbau")));
        CountryIndustries world = CountryIndustries.withInvented(COMPANIES, new Companies(List.<String[]>of(
                new String[] {"XX0000DEMOA9", "Demo Auto", "autos", "DE", "DE", "1", ""}), INDUSTRIES), sectors);
        Country germany = world.country("DE").orElseThrow(), real = WORLD.country("DE").orElseThrow();
        assertEquals(real.firms().size() + 1, germany.firms().size());
        Firm invented = germany.firms().getLast();
        assertEquals("Demo Auto", invented.name(), "however large it is said to be");
        assertEquals("Autohersteller", invented.industry(), "a foreign label gets the name of the directory");
        assertEquals(invented, world.firm("XX0000DEMOA9").orElseThrow());
        assertEquals(real.typical().stream().map(Part::group).toList(), germany.typical().stream().map(Part::group).toList(), "Germany stays Germany");
    }

    // ── Industries in words ─────────────────────────────────────

    @Test
    void anIndustryIsFoundByTheWordsPeopleUse() {
        assertEquals("Autos", named("Autos"));
        assertEquals("Autos", named("Automobilsektor"));
        assertEquals("Halbleiter", named("Chips"));
        assertEquals("Pharma und Gesundheit", named("pharma"));
        assertEquals("Luftfahrt und Rüstung", named("Rüstungsindustrie"));
        assertEquals("Fluggesellschaften", named("Fluggesellschaften"));
        assertEquals("Technologie", named("Technologie"));
        assertEquals("Öl und Gas", named("Öl"));
        assertEquals("", named("Frei erfundenes Gewerbe"));
        assertEquals("", named(""));
    }

    private static String named(String words) {
        return GROUPS.named(words).map(IndustryChoice::label).orElse("");
    }

    /** The events of the world know finer industries of their own; the companies both know connect the two. */
    @Test
    void aChoiceMeansTheIndustriesOfTheImpactChainWithItsCompanies() {
        Set<String> cars = WORLD.chain(GROUPS.named("Autos").orElseThrow());
        assertTrue(cars.containsAll(Set.of("autos", "autozulieferer", "autohandel")), cars.toString());
        assertFalse(cars.contains("chemie") || cars.contains("banken"), cars.toString());
        assertTrue(WORLD.chain(GROUPS.named("Halbleiter").orElseThrow()).containsAll(Set.of("halbleiter", "chipausruester")));
        assertEquals(Set.of("airlines"), WORLD.chain(IndustryChoice.ofIndustry("Fluggesellschaften")));
        assertTrue(WORLD.chain(IndustryChoice.of(Sector.ENERGY)).containsAll(Set.of("oelgas", "gas", "raffinerien", "pipelines")));
        for (IndustryGroup group : GROUPS.all()) {
            assertFalse(WORLD.chain(IndustryChoice.of(group)).isEmpty() && !group.rest(), group.label() + " meets no industry of the chain");
        }
    }

    @Test
    void aSectorHoldsTheCompaniesSortedIntoIt() {
        Country germany = WORLD.country("DE").orElseThrow();
        IndustryChoice technology = GROUPS.named("Technologie").orElseThrow();
        assertEquals(Sector.TECHNOLOGY, technology.sector());
        List<String> names = germany.firms(technology).stream().map(Firm::name).toList();
        assertTrue(names.contains("SAP") && names.contains("Infineon"), names.toString());
        assertFalse(names.contains("BASF"));
    }
}
