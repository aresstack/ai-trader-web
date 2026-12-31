package com.aresstack.aitrader.adapter.sec;

import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.application.research.sectors.StockSectors;
import com.aresstack.aitrader.domain.Instrument;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Which company a symbol, an ISIN or a broker's name stands for, with and without the SEC's current list. */
class SecDirectoryTest {
    private static final String LIST = """
            {"0":{"cik_str":999001,"ticker":"DEMO","title":"Demo Test Corp"},
             "1":{"cik_str":999003,"ticker":"ALPX","title":"Alphatest Therapeutics, Inc."},
             "2":{"cik_str":999004,"ticker":"TWIN","title":"Twintest Energy Corp /DE/"},
             "3":{"cik_str":999004,"ticker":"TWIN-PC","title":"Twintest Energy Corp /DE/"},
             "4":{"cik_str":999005,"ticker":"SOLO","title":"Solotest Holding N.V."},
             "5":{"cik_str":999006,"ticker":"MIXD","title":"Mixed Test & Sons Company"},
             "6":{"cik_str":999007,"ticker":"SAMA","title":"Sametest Group Inc"},
             "7":{"cik_str":999008,"ticker":"SAMB","title":"Sametest Holdings Ltd"}}
            """;

    private static Instrument share(String isin, String name) {
        return new Instrument("I", name, "", "EUR", isin, "", BigDecimal.ONE, List.of());
    }

    private static SecSymbols symbols() {
        return new SecSymbols(new SecDirectory(address -> new SecHttp.Response(200, LIST)));
    }

    @Test void withoutAContactTheShippedListAnswersAndNothingIsRequested() {
        List<String> requested = new ArrayList<>();
        SecDirectory directory = new SecDirectory(address -> {
            requested.add(address.toString());
            return new SecHttp.Response(403, "");
        }, () -> false);
        assertEquals("0001045810", directory.byTicker("nvda").orElseThrow().paddedCik());
        assertEquals("BRK-B", directory.byTicker("BRK.B").orElseThrow().ticker(), "share classes are written differently elsewhere");
        assertTrue(directory.all().size() > 10_000);
        assertFalse(directory.live());
        assertTrue(requested.isEmpty());
    }

    @Test void aRefusedListIsAskedOnceAndTheShippedOneStandsIn() {
        List<String> requested = new ArrayList<>();
        SecDirectory directory = new SecDirectory(address -> {
            requested.add(address.toString());
            return new SecHttp.Response(403, "");
        });
        assertTrue(directory.byTicker("NVDA").isPresent());
        assertTrue(directory.byTicker("AAPL").isPresent());
        assertEquals(1, requested.size());
    }

    @Test void theCurrentListCountsAndTheShippedOneFillsItsGaps() {
        SecDirectory directory = new SecDirectory(address -> new SecHttp.Response(200, LIST));
        assertEquals("999001", directory.byTicker("DEMO").orElseThrow().cik());
        assertTrue(directory.live());
        assertTrue(directory.byTicker("NVDA").isPresent());
        assertTrue(directory.byTicker("NOPE").isEmpty());
    }

    @Test void aShareOfTheBundledIndexesIsFoundByItsIsin() {
        SecSymbols symbols = new SecSymbols(new SecDirectory(address -> new SecHttp.Response(403, ""), () -> false));
        SymbolMatch match = symbols.symbolOf(share("US67066G1040", "NVIDIA CORP. DL-,001"));
        assertEquals("NVDA", match.symbol());
        assertTrue(match.certain(), "the ISIN names exactly one share");
        assertTrue(symbols.company("US67066G1040", "").orElseThrow().certain());
        SecDirectory.Company reorganised = symbols.company("US30233Q1085", "").orElseThrow().company();
        assertFalse(reorganised.earlierCik().isEmpty(), "the years before stand under the earlier number");
    }

    @Test void aCompanyFromAbroadIsFoundByItsIsinToo() {
        SecSymbols symbols = new SecSymbols(new SecDirectory(address -> new SecHttp.Response(403, ""), () -> false));
        SymbolMatch match = symbols.symbolOf(share("IE00B4BNMY34", "ACCENTURE A DL-,0000225"));
        assertEquals("ACN", match.symbol());
        assertTrue(match.certain());
        assertFalse(symbols.symbolOf(share("DE0000000001", "Demo Test Corp")).known(), "a German share is not looked up by its name");
    }

    @Test void everyMemberOfTheOfferedIndexesWithASymbolIsFoundByItsIsin() {
        SecDirectory directory = new SecDirectory(address -> new SecHttp.Response(403, ""), () -> false);
        List<String> missing = new ArrayList<>();
        for (StockSectors.Classified share : StockSectors.shipped()) {
            if (share.symbol().isEmpty()) continue;
            String meant = directory.byTicker(share.symbol()).map(SecDirectory.Company::cik).orElse("");
            String found = directory.byIsin(share.isin()).map(SecDirectory.Company::cik).orElse("nichts");
            if (!found.equals(meant)) missing.add(share.isin() + " " + share.symbol() + ": " + found + " statt " + meant);
        }
        assertEquals(List.of(), missing, "a new member needs its line in us-shares.tsv");
    }

    @Test void aBrokersNameIsUnderstoodInSpiteOfItsShortenings() {
        SecSymbols symbols = symbols();
        assertEquals("ALPX", symbols.symbolOf(share("US0000000003", "ALPHATEST THERAP. DL-,001")).symbol());
        assertEquals("MIXD", symbols.symbolOf(share("US0000000004", "MIXED TEST+SONS CO. DL 1")).symbol());
        assertFalse(symbols.symbolOf(share("US0000000003", "ALPHATEST THERAP. DL-,001")).certain());
        assertEquals("TWIN", symbols.symbolOf(share("US0000000005", "TWINTEST ENERGY CORP.DL-01")).symbol(), "a preferred share is another security");
        assertFalse(symbols.symbolOf(share("US0000000006", "SAMETEST")).known(), "two companies carry that name");
        assertFalse(symbols.symbolOf(share("US0000000007", "ALPH")).known(), "too short to stand for a longer name");
    }

    @Test void aForeignCompanyFoundByItsNameIsNeverCertain() {
        SecSymbols symbols = symbols();
        assertEquals("SOLO", symbols.company("NL0000000001", "SOLOTEST HOLDING EO-,09").orElseThrow().company().ticker());
        assertFalse(symbols.company("NL0000000001", "SOLOTEST HOLDING EO-,09").orElseThrow().certain());
        assertFalse(symbols.company("NL0000000001", "SOLOTE. HLDG").orElseThrow().certain(), "a cut-off name is a hint, no proof");
        assertTrue(symbols.company("NL0000000001", "SAMETEST").isEmpty(), "two companies carry that name");
        assertTrue(symbols.company("DE0000000001", "Unbekannte Prüf AG").isEmpty());
    }
}
