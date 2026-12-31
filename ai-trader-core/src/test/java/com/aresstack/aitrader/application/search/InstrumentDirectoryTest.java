package com.aresstack.aitrader.application.search;

import com.aresstack.aitrader.domain.Isin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The list shipped with the application: what people type leads to what they mean. */
class InstrumentDirectoryTest {
    private static final InstrumentDirectory KNOWN = InstrumentDirectory.bundled();

    private static List<String> names(String typed) {
        return KNOWN.candidates(SearchQuery.of(typed), RankedInstrumentSearch.MAX_KNOWN).stream().map(KnownInstrument::name).toList();
    }

    @ParameterizedTest(name = "\"{0}\" means {1}")
    @CsvSource(delimiter = '|', quoteCharacter = '"', textBlock = """
            dax                   | DAX Performance-Index
            DAX 40                | DAX Performance-Index
            dax index             | DAX Performance-Index
            dax kurs              | DAX Performance-Index
            846900                | DAX Performance-Index
            WKN 846900            | DAX Performance-Index
            WKN: 846900           | DAX Performance-Index
            DE0008469008          | DAX Performance-Index
            de 000 846 9008       | DAX Performance-Index
            mdax                  | MDAX Performance-Index
            sdax                  | SDAX Performance-Index
            tecdax                | TecDAX
            dow                   | Dow Jones Industrial Average
            dow jones             | Dow Jones Industrial Average
            nasdaq                | Nasdaq 100
            nasdaq 100            | Nasdaq 100
            nasdaq composite      | Nasdaq Composite
            s&p 500               | S&P 500
            sp500                 | S&P 500
            euro stoxx 50         | Euro Stoxx 50
            eurostoxx             | Euro Stoxx 50
            stoxx 600             | Stoxx Europe 600
            nikkei                | Nikkei 225
            hang seng             | Hang Seng
            smi                   | SMI
            atx                   | ATX
            cac 40                | CAC 40
            ibex                  | IBEX 35
            msci world            | MSCI World
            apple                 | Apple
            Apple Aktie           | Apple
            apple inc.            | Apple
            AAPL                  | Apple
            microsoft             | Microsoft
            MSFT                  | Microsoft
            tesla                 | Tesla
            nvidia                | Nvidia
            amazon                | Amazon
            google                | Alphabet A (Google)
            alphabet              | Alphabet A (Google)
            facebook              | Meta Platforms (Facebook)
            meta                  | Meta Platforms (Facebook)
            berkshire             | Berkshire Hathaway B
            telekom               | Deutsche Telekom
            DTE                   | Deutsche Telekom
            deutsche bank         | Deutsche Bank
            deutsche bank ag      | Deutsche Bank
            vw                    | Volkswagen (Vorzugsaktie)
            VOW3                  | Volkswagen (Vorzugsaktie)
            bmw                   | BMW
            mercedes              | Mercedes-Benz Group
            siemens               | Siemens
            siemens energy        | Siemens Energy
            sap                   | SAP
            allianz               | Allianz
            ALV                   | Allianz
            münchener rück        | Münchener Rück
            muenchener rueck      | Münchener Rück
            munchener ruck        | Münchener Rück
            munich re             | Münchener Rück
            basf                  | BASF
            bayer                 | Bayer
            e.on                  | E.ON
            eon                   | E.ON
            rwe                   | RWE
            infineon              | Infineon
            rheinmetall           | Rheinmetall
            rhein                 | Rheinmetall
            lufthansa             | Lufthansa
            porsche               | Porsche AG (Vorzugsaktie)
            loreal                | L'Oréal
            coca cola             | Coca-Cola
            the coca cola company | Coca-Cola
            mcdonalds             | McDonald's
            johnson and johnson   | Johnson & Johnson
            at&t                  | AT&T
            h&m                   | H&M
            m&s                   | Marks & Spencer
            ms                    | Morgan Stanley
            gold                  | Gold (Unze in US-Dollar)
            öl                    | Brent-Öl (Barrel in US-Dollar)
            eur/usd               | Euro in US-Dollar (EUR/USD)
            eurusd                | Euro in US-Dollar (EUR/USD)
            bund future           | Euro-Bund-Future
            """)
    void theFirstOneIsWhatEverybodyMeans(String typed, String meant) {
        List<String> names = names(typed);
        assertFalse(names.isEmpty(), "nothing known for " + typed);
        assertEquals(meant, names.getFirst(), () -> typed + " gave " + names);
    }

    @ParameterizedTest(name = "\"{0}\" means {1} in spite of the typing error")
    @CsvSource({"simens,Siemens", "nividia,Nvidia", "goolge,Alphabet A (Google)", "deutshe bank,Deutsche Bank",
            "rheinmetal,Rheinmetall", "mircosoft,Microsoft", "volkswagn,Volkswagen (Vorzugsaktie)"})
    void typingErrorsAreForgiven(String typed, String meant) {
        assertEquals(meant, names(typed).getFirst());
    }

    @Test
    void theRelativesOfAnIndexFollowIt() {
        assertEquals(List.of("DAX Performance-Index", "DAX Indikation (Société Générale)", "MDAX Performance-Index", "TecDAX",
                "SDAX Performance-Index"), names("dax").subList(0, 5));
    }

    @ParameterizedTest(name = "\"{0}\" is {1} and no company")
    @CsvSource(delimiter = '|', textBlock = """
            DAX          | DAX Performance-Index
            846900       | DAX Performance-Index
            DE0008469008 | DAX Performance-Index
            Gold         | Gold (Unze in US-Dollar)
            Öl           | Brent-Öl (Barrel in US-Dollar)
            Dollar       | Euro in US-Dollar (EUR/USD)
            IBEX         | IBEX 35
            Bund-Future  | Euro-Bund-Future
            4GLD         | Xetra-Gold
            """)
    void anIndexOrACommodityIsNoShare(String typed, String meant) {
        assertEquals(meant, KNOWN.noShare(typed).orElseThrow().name());
    }

    @ParameterizedTest
    @ValueSource(strings = {"Nasdaq", "Dow", "MSCI", "SAP", "Daxor", "Barrick", "DE0007164600", "Gibtesnicht", ""})
    void aCompanyOfThatNameIsNotDeniedToBeOne(String typed) {
        assertTrue(KNOWN.noShare(typed).isEmpty(), () -> KNOWN.noShare(typed).toString());
    }

    @Test
    void nothingIsClaimedForAnUnknownText() {
        assertEquals(List.of(), names("xyzabcq"));
        assertEquals(List.of(), names("…"));
        // Initials alone are no agreement.
        assertFalse(names("u.s. steel").contains("U.S. Bancorp"), () -> names("u.s. steel").toString());
        // Too short for a guess.
        assertEquals(List.of(), names("qzx"));
    }

    @Test
    void aFoundNameKeepsAccidentalOnesOut() {
        // "Chesapeake" contains "sap", "Norwegen" contains "rwe".
        assertTrue(names("sap").stream().allMatch(name -> name.toLowerCase().startsWith("sap")), () -> names("sap").toString());
        assertEquals(List.of("RWE"), names("rwe"));
    }

    @Test
    void theListIsSound() {
        assertTrue(KNOWN.size() > 5_000, () -> "only " + KNOWN.size() + " instruments");
        for (String isin : List.of("DE0008469008", "US0378331005", "XC0009655157")) {
            KnownInstrument instrument = KNOWN.byIsin(isin).orElseThrow();
            assertTrue(Isin.valid(instrument.isin()));
            assertTrue(instrument.wellKnown() && instrument.wellNamed());
        }
        assertEquals("965515", KNOWN.byIsin("XC0009655157").orElseThrow().wkn());
        assertEquals("", KNOWN.byIsin("US0378331005").orElseThrow().wkn(), "a US ISIN does not contain the WKN");
        assertTrue(KNOWN.byIsin("DE0000000000").isEmpty());
        assertTrue(KNOWN.byIsin("").isEmpty());
        assertTrue(KNOWN.byIsin(null).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"dax", "nasdaq", "a", "deutsche telekom aktie kurs heute", "xyzabcq volkswagn"})
    void aSearchTakesNoNoticeableTime(String typed) {
        names(typed);
        long started = System.nanoTime();
        for (int i = 0; i < 10; i++) names(typed);
        long each = (System.nanoTime() - started) / 10_000_000;
        assertTrue(each < 200, () -> typed + " took " + each + " ms");
    }

    @Test
    void aBrokenLineIsReportedAndAnIsinCountsOnce() {
        assertThrows(IllegalStateException.class, () -> InstrumentDirectory.parse(List.of("DE0008469008\tIndex")));
        InstrumentDirectory directory = InstrumentDirectory.of(InstrumentDirectory.parse(List.of("# comment", "",
                "DE0008469008\tIndex\t100\tDAX\tDAX 40|GDAXI", "DE0008469008\tIndex\t1\tSomething else\t")));
        assertEquals(1, directory.size());
        assertEquals(List.of("DAX 40", "GDAXI"), directory.byIsin("de0008469008").orElseThrow().others());
    }
}
