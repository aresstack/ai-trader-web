package com.aresstack.aitrader.application.indexes;

import com.aresstack.aitrader.application.briefing.CompanyDirectory;
import com.aresstack.aitrader.application.impact.IndustryGroup;
import com.aresstack.aitrader.application.impact.IndustryGroups;
import com.aresstack.aitrader.application.indexes.BranchGuide.Business;
import com.aresstack.aitrader.application.research.sectors.StockSectors;
import com.aresstack.aitrader.application.research.sectors.StockSectors.Classified;
import com.aresstack.aitrader.domain.MarketScope.Branch;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import org.junit.jupiter.api.Test;

import java.text.Collator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The thirty lines of business of the market overview. */
class BranchGuideTest {
    private final BranchGuide guide = BranchGuide.bundled();

    @Test
    void everyIndustryHasItsPlaceAndNoLineOfBusinessIsMadeUp() {
        List<String> industries = CompanyDirectory.bundled().industries();
        Set<String> placed = new HashSet<>();
        for (Business business : guide.all()) {
            assertTrue(industries.containsAll(business.industries()), business.name() + ": " + business.industries());
            assertFalse(business.industries().isEmpty(), business.name());
            placed.addAll(business.industries());
        }
        assertEquals(Set.copyOf(industries), placed);
        assertEquals(guide.all().stream().map(Business::name).sorted(Collator.getInstance(Locale.GERMAN)).toList(), guide.all().stream().map(Business::name).toList());
    }

    /** One word per thing: whoever comes from the globe finds the same line of business under the same name. */
    @Test
    void theSameIndustriesHaveTheSameNameAsOnTheGlobe() {
        for (Business business : guide.all()) {
            for (IndustryGroup group : IndustryGroups.bundled().all()) {
                if (business.industries().equals(Set.copyOf(group.industries()))) assertEquals(group.label(), business.name());
            }
        }
    }

    @Test
    void everyIndexOfOneLineOfBusinessStandsForOneOfThem() {
        for (IndexGuide.About about : IndexGuide.bundled().all()) {
            if (!about.sector().isEmpty()) assertTrue(guide.named(about.sector()).isPresent(), about.name() + " stands for " + about.sector());
        }
    }

    /** Comdirect may list another index under one of its seventeen names tomorrow. */
    @Test
    void everyNameOfComdirectLeadsToALineOfBusiness() {
        for (String name : List.of("Automobile", "Banken", "Biotechnologie", "Chemie", "Einzelhandel", "Energie", "Essen & Trinken", "Freizeit", "Gesundheit",
                "Halbleiter", "Hardware", "Immobilien", "Industrie", "Internet", "IT-Services", "Kommunikation", "Software")) {
            assertTrue(guide.named(guide.lines(List.of(name)).getFirst()).isPresent(), name);
        }
        assertEquals(List.of("Lebensmittel und Getränke"), guide.lines(List.of("Essen & Trinken")));
        assertEquals(List.of("Wasser"), guide.lines(List.of("Wasser")), "What is new keeps its name.");
    }

    @Test
    void aCompanyBelongsToTheLinesOfItsOwnIndustryTheNarrowestFirst() {
        assertEquals(List.of("Software", "Technologie"), of("DE0007164600"));
        assertEquals(List.of("Chemie"), of("DE000BASF111"));
        assertEquals(List.of("Elektrotechnik", "Industrie"), of("DE0007236101"));
        assertEquals(List.of("Biotech", "Pharma und Gesundheit"), guide.of(new Classified("XX0000000001", "", Sector.HEALTH, "Biotechnologie")));
        // The invented companies of the demo mode use words of their own, and of some companies only the sector is known.
        assertEquals(List.of("Lebensmittel und Getränke"), guide.of(new Classified("XX0000000002", "", Sector.STAPLES, "Nahrungsmittel")));
        assertEquals(List.of("Pharma und Gesundheit"), guide.of(new Classified("XX0000000003", "", Sector.HEALTH, null)));
        assertEquals(List.of(), guide.of(new Classified("XX0000000004", "", Sector.STAPLES, null)), "Nobody can say what it makes.");
    }

    @Test
    void whatAnotherWindowMeansIsFoundUnderItsNameOrMadeUpOfSeveral() {
        assertEquals(Optional.of("Pharma und Gesundheit"), guide.exactly(Branch.of(Sector.HEALTH)).map(Business::name));
        assertEquals(Optional.of("Immobilien"), guide.exactly(Branch.of(Sector.REAL_ESTATE)).map(Business::name));
        assertEquals(List.of("Elektronik und Geräte", "Halbleiter", "Software", "Technologie"), guide.within(Branch.of(Sector.TECHNOLOGY)));
        assertEquals(List.of("Banken", "Finanzdienste", "Versicherungen"), guide.within(Branch.of(Sector.FINANCIALS)));
        assertEquals(List.of("Öl und Gas"), guide.within(Branch.of(Sector.ENERGY)));
        assertEquals(List.of("Reisen und Freizeit"), guide.within(Branch.of(Sector.INDUSTRIALS, "Fluggesellschaften")), "An industry is found where it is a part.");
        for (Sector sector : Sector.values()) assertFalse(guide.within(Branch.of(sector)).isEmpty(), sector.label());
        for (String industry : CompanyDirectory.bundled().industries()) {
            assertFalse(guide.within(Branch.of(StockSectors.sectorOf(industry).orElseThrow(), industry)).isEmpty(), industry);
        }
    }

    @Test
    void theWayBackLeadsToTheSameLineOfBusiness() {
        for (Business business : guide.all()) {
            assertEquals(Optional.of(business), guide.exactly(business.branch()));
            assertEquals(Optional.of(business.branch()), guide.branch(business.name()));
            assertTrue(guide.within(business.branch()).contains(business.name()), business.name());
        }
        assertEquals(Optional.of(Branch.of(Sector.FINANCIALS)), guide.branch("Finanzen"));
        assertEquals(Optional.empty(), guide.branch("Wasser"));
    }

    @Test
    void aLineOfBusinessIsFoundByWhatComdirectAndPeopleCallIt() {
        for (String word : List.of("lebensmittel", "Essen und Trinken", "Essen & Trinken", "Trinken", "BIER", " getränke ")) {
            assertEquals(List.of("Lebensmittel und Getränke"), called(word), word);
        }
        assertEquals(List.of("Halbleiter"), called("chips"));
        assertEquals(List.of("Pharma und Gesundheit"), called("Gesundheit"));
        assertEquals(List.of(), called("DAX"), "An index is looked for elsewhere.");
        assertEquals(List.of(), called("Lebensmittel USA"), "Every word has to fit.");
    }

    private List<String> called(String text) {
        return guide.all().stream().map(Business::name).filter(name -> guide.called(name, text)).toList();
    }

    private List<String> of(String isin) {
        return guide.of(new StockSectors().find(isin).orElseThrow());
    }
}
