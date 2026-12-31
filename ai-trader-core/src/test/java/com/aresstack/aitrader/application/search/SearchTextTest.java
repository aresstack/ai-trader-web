package com.aresstack.aitrader.application.search;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SearchTextTest {
    @Test
    void differentSpellingsBecomeTheSame() {
        assertEquals("muenchener rueck", SearchText.fold("  Münchener   Rück "));
        assertEquals("muenchener rueck", SearchText.fold("MUENCHENER RUECK"));
        // An umlaut written as a letter and a separate mark, as some systems send it.
        assertEquals("muenchener", SearchText.fold("Mu\u0308nchener"));
        assertEquals("l oreal", SearchText.fold("L'Oréal"));
        assertEquals("s p 500", SearchText.fold("S&P 500"));
        assertEquals("orsted", SearchText.fold("Ørsted"));
        assertEquals("", SearchText.fold(" … "));
        assertEquals("", SearchText.fold(null));
    }

    @Test
    void wordsThatSayNothingAreLeftOut() {
        assertEquals(List.of("johnson", "johnson"), SearchText.words("johnson and johnson"));
        assertEquals(List.of("coca", "cola", "company"), SearchText.words("the coca cola company"));
        // Nothing else to go by.
        assertEquals(List.of("and"), SearchText.words("and"));
        assertEquals(List.of(), SearchText.words(""));
    }

    @Test
    void aNameIsKnownWithoutLegalFormAndShareClass() {
        assertEquals(List.of("siemens"), core("SIEMENS AG NA O.N."));
        assertEquals(List.of("daxor"), core("DAXOR CORP. DL-,01"));
        assertEquals(List.of("dax"), core("DAX Performance-Index"));
        assertEquals(List.of("euro", "stoxx", "50"), core("Euro Stoxx 50"));
        assertEquals(List.of("e", "on"), core("E.ON SE NA O.N."));
        assertEquals(List.of("3m"), core("3M Co."));
        assertEquals(List.of("ag"), core("AG"));
    }

    private static List<String> core(String name) {
        return SearchText.core(SearchText.words(SearchText.fold(name)));
    }

    @Test
    void twoNamesOfOneCompanyAreTheSame() {
        assertTrue(SearchText.sameName("Allianz", "ALLIANZ SE NA O.N."));
        assertTrue(SearchText.sameName("Münchener Rück", "MUENCHENER RUECK"));
        assertFalse(SearchText.sameName("DAX", "GERMANY DAX(TR)"));
        assertTrue(SearchText.related("DAX", "GERMANY DAX(TR)"));
        assertTrue(SearchText.related("Porsche AG", "Porsche Automobil Holding SE"));
        assertFalse(SearchText.related("Demo AG", "Muster AG"), "the legal form alone says nothing");
        assertFalse(SearchText.sameName("Porsche AG", "Porsche Automobil Holding SE"));
    }

    @Test
    void countsTypingErrors() {
        assertEquals(0, SearchText.distance("siemens", "siemens", 2));
        assertEquals(1, SearchText.distance("simens", "siemens", 2));
        assertEquals(1, SearchText.distance("nividia", "nvidia", 2));
        assertEquals(1, SearchText.distance("goolge", "google", 2), "swapped letters are one error");
        assertEquals(2, SearchText.distance("volkswagn", "volkswagner", 2));
        assertEquals(3, SearchText.distance("volkswagen", "porsche", 2), "more than allowed counts as one too many");
        assertEquals(2, SearchText.distance("bmw", "volkswagen", 1));
    }
}
