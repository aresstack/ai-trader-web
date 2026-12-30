package com.aresstack.aitrader.application.ideas.sources;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HeadlineToneTest {
    private static void all(HeadlineTone tone, List<String> headlines) {
        for (String headline : headlines) assertEquals(tone, HeadlineTone.of(headline), headline);
    }

    @Test void goodNews() {
        all(HeadlineTone.GOOD, List.of("Demo AG hebt Prognose nach starkem Quartal an", "Demo AG übertrifft Erwartungen im dritten Quartal", "Demo AG erhält Großauftrag aus Kanada",
                "Demo AG startet Aktienrückkauf über 500 Millionen Euro", "Bank stuft Demo AG auf Kaufen hoch", "Demo Corp beats estimates, shares jump", "Demo Corp raises full-year guidance",
                "Demo Corp wins $2 billion defense contract", "FDA approves Demo Corp's heart drug", "Demo Corp reports record revenue", "Demo Corp upgraded at Big Bank",
                "Demo AG legt Rechtsstreit bei und hebt Prognose an"));
    }

    @Test void badNews() {
        all(HeadlineTone.BAD, List.of("Gewinnwarnung: Demo AG senkt Prognose", "Demo AG verfehlt Erwartungen, Gewinn bricht ein", "Staatsanwaltschaft ermittelt gegen Demo AG",
                "Demo AG beschließt Kapitalerhöhung", "Demo Corp cuts outlook", "Demo Corp misses revenue estimates", "Demo Corp downgraded to sell", "Demo Corp prices public offering of common stock",
                "Regulator sues Demo Corp over pricing"));
    }

    @Test void whatTheWordsDoNotSettleStaysOpen() {
        all(HeadlineTone.OPEN, List.of("", "Demo AG lädt zur Hauptversammlung", "Demo Corp beats estimates but cuts outlook", "Demo Corp appoints new CFO", "Demo AG legt Zahlen vor",
                "5 stocks to watch this week", "Demo Corp settles lawsuit"));
    }
}
