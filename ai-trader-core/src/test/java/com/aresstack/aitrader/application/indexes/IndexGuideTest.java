package com.aresstack.aitrader.application.indexes;

import com.aresstack.aitrader.application.indexes.IndexGuide.About;
import com.aresstack.aitrader.application.indexes.IndexGuide.Heading;
import com.aresstack.aitrader.domain.MarketIndex;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IndexGuideTest {
    private final IndexGuide guide = IndexGuide.bundled();

    @Test
    void theIndexesEverybodyKnowsAreCalledWhatPeopleCallThem() {
        assertEquals("DAX", name("DE0008469008", "DAX Performance-Index"));
        assertEquals("S&P 500", name("US6488151084", "S&P 500 INDEX,RTH"));
        assertEquals("VIX", name("US12497K1007", "CBOE Binary Opt.Vol.Index"));
        assertEquals("Software Deutschland", name("DE0009660365", "DAXsector Software Performance-In.."));
    }

    @Test
    void belowAHeadingWithTheCountryALineOfBusinessGoesWithoutIt() {
        assertEquals("Software", guide.about("DE0009660365").orElseThrow().brief());
        assertEquals("Banken", guide.about("CH0009094316").orElseThrow().brief());
        assertEquals("Öl und Gas", guide.about("XC0006974759").orElseThrow().brief());
        assertEquals("Global ohne USA", guide.about("XC0006975020").orElseThrow().brief(), "Here the country is part of the name.");
    }

    @Test
    void anIndexNobodyHasWrittenDownKeepsTheBrokersNameWithoutWhatOnlyComputersNeed() {
        assertEquals("ISTOXX EUROPE NEXT", name("XX0000000001", "ISTOXX® EUROPE NEXT INDEX (NET RETURN) (EUR).."));
        assertEquals("Neuer Index 30", name("XX0000000002", "Neuer Index 30 Performance-Index"));
        assertEquals("NEUER MARKT", name("XX0000000003", "NEUER MARKT INDEX,RTH"));
        assertEquals("Index", name("XX0000000004", "Index"), "A name that would be empty stays.");
    }

    @Test
    void everyLineHasAHeadingANameAndASentence() {
        List<About> all = guide.all();
        assertTrue(all.size() >= 128, "Known: " + all.size());
        for (About about : all) {
            assertTrue(about.isin().matches("[A-Z]{2}[A-Z0-9]{9}[0-9]") || about.isin().equals("BRIBOVINDM18"), about.isin());
            assertFalse(about.name().isBlank(), about.isin());
            assertTrue(about.meaning().endsWith("."), about.name() + ": " + about.meaning());
            assertTrue(about.meaning().length() <= 130, about.name() + " takes too long: " + about.meaning().length());
            assertEquals(about.heading().sectors(), !about.sector().isEmpty(), about.name() + " stands for a line of business exactly below such a heading.");
        }
        for (Heading heading : Heading.values()) {
            long main = all.stream().filter(about -> about.heading() == heading && about.main()).count();
            assertTrue(main >= 1 && main <= 6, heading + " shows " + main + " at once.");
        }
    }

    private String name(String isin, String broker) {
        return guide.name(new MarketIndex(isin, broker, "", null, null, null, List.of()));
    }
}
