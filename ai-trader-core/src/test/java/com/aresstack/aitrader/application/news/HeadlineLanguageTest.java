package com.aresstack.aitrader.application.news;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Only what is certainly foreign may cost a translation. All headlines are invented. */
class HeadlineLanguageTest {
    @ParameterizedTest
    @ValueSource(strings = {
            "Demo Industrie hebt Prognose an",
            "AKTIE IM FOKUS: Demo Chip bricht nach Zahlen ein",
            "ROUNDUP: Notenbank senkt Leitzins",
            "Fed senkt den Leitzins um einen Viertelpunkt",
            "Fed-Entscheid im Blick",
            "Boeing: Streik beendet",
            "Boeing-Aktie im Fokus",
            "Demo Bank belässt Demo Chip auf 'Buy' - Ziel 200 Dollar",
            "Analystenhaus stuft Demo Chip auf 'Outperform'",
            "Wall Street schließt mit Rekord",
            "Deal geplatzt: Demo Pharma und Demo Labor trennen sich",
            "EQS-Adhoc: Demo AG passt Dividende an",
            "Halbleiterhersteller kündigen Milliardeninvestition an",
            "Trump droht mit Zöllen",
            "US-Regierung verschärft Zölle auf Waren aus China",
            "Erfundene Meldung: ausgedachter Gipfel endet ohne Ergebnis"})
    void germanStaysGerman(String headline) {
        assertEquals("de", HeadlineLanguage.of(headline));
        assertFalse(HeadlineLanguage.foreign(headline));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Demo Chip beats quarterly estimates",
            "US will impose tariffs on imported chips",
            "Demo Motors to plant new factory in Ohio, CEO says",
            "Fed chair signals further rate cuts",
            "Oil rises as tankers avoid the Strait of Hormuz",
            "Demo Pharma sued over drug pricing",
            "Why Demo Chip stock is falling today",
            "Demo Software raises full-year outlook",
            "China's exports slump",
            "Boeing shares slide after strike vote",
            "French presidential election: challenger takes narrow lead",
            "Simulated headline: demo markets open little changed"})
    void englishIsForeign(String headline) {
        assertEquals("en", HeadlineLanguage.of(headline));
        assertTrue(HeadlineLanguage.foreign(headline));
    }

    @Test
    void otherLanguagesAreForeignToo() {
        assertEquals("fr", HeadlineLanguage.of("La Bourse de Paris termine en hausse dans le sillage des banques"));
        assertEquals("es", HeadlineLanguage.of("Las acciones del banco suben tras los resultados"));
        assertTrue(HeadlineLanguage.foreign("Il titolo sale dopo i conti della banca"));
    }

    @Test
    void namesAloneTellNothing() {
        assertEquals("", HeadlineLanguage.of("Demo Inc. (DEMO)"));
        assertEquals("", HeadlineLanguage.of("DAX"));
        assertEquals("", HeadlineLanguage.of(""));
        assertEquals("", HeadlineLanguage.of(null));
        assertFalse(HeadlineLanguage.foreign("Demo Chip Q3 2026"));
    }
}
