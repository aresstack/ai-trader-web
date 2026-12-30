package com.aresstack.aitrader.application.today.cards;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EconomicFigureTest {
    @Test
    void theTitlesOfTheSourcesBecomePlainNames() {
        Map<String, String> expected = Map.ofEntries(
                Map.entry("Non Farm Payrolls", "Arbeitsmarktbericht"), Map.entry("Nonfarm Payrolls Private", ""), Map.entry("ADP Employment Change", "Stellen laut ADP"),
                Map.entry("Unemployment Rate", "Arbeitslosenquote"), Map.entry("Arbeitslosenquote", "Arbeitslosenquote"), Map.entry("Average Hourly Earnings MoM", "Löhne"),
                Map.entry("Core Inflation Rate YoY", "Kerninflation"), Map.entry("CPI", "Inflation"), Map.entry("Verbraucherpreisindex", "Inflation"),
                Map.entry("Core PCE Price Index MoM", "Kerninflation (PCE)"), Map.entry("PCE Price Index YoY", "Inflation (PCE)"),
                Map.entry("Michigan Inflation Expectations Prel", "Erwartete Inflation"), Map.entry("Michigan Consumer Sentiment Prel", "Stimmung der Verbraucher"),
                Map.entry("Index der Erzeugerpreise gewerblicher Produkte", "Erzeugerpreise"), Map.entry("PPI MoM", "Erzeugerpreise"),
                Map.entry("Fed Interest Rate Decision", "Zinsentscheid der US-Notenbank"), Map.entry("FOMC Minutes", "Protokoll der US-Notenbank"),
                Map.entry("Fed Press Conference", "Pressekonferenz der US-Notenbank"), Map.entry("Fed Williams Speech", "Rede aus der US-Notenbank"),
                Map.entry("EZB: Zinsentscheid", "Zinsentscheid der EZB"), Map.entry("ISM Manufacturing PMI", "Industrie-Umfrage (ISM)"), Map.entry("ISM Manufacturing Prices", ""),
                Map.entry("S&P Global Composite PMI Flash", "Umfrage bei Einkaufsmanagern"), Map.entry("GDP Growth Rate QoQ Adv", "Wirtschaftswachstum"), Map.entry("GDP Price Index QoQ Adv", ""),
                Map.entry("Bruttoinlandsprodukt", "Wirtschaftswachstum"), Map.entry("Retail Sales MoM", "Umsätze im Einzelhandel"), Map.entry("Initial Jobless Claims", "Anträge auf Arbeitslosenhilfe"),
                Map.entry("Continuing Jobless Claims", ""), Map.entry("ifo Geschäftsklimaindex", "ifo-Geschäftsklima"), Map.entry("ZEW-Konjunkturerwartungen", "ZEW-Umfrage"),
                Map.entry("Durable Goods Orders MoM", "Bestellungen langlebiger Güter"), Map.entry("JOLTs Job Openings", "Offene Stellen"), Map.entry("EIA Crude Oil Stocks Change", "Ölvorräte der USA"),
                Map.entry("8-Week Bill Auction", ""), Map.entry("Baker Hughes Total Rigs Count", ""));
        expected.forEach((title, name) -> assertEquals(name, EconomicFigure.of(title).map(EconomicFigure::name).orElse(""), title));
    }

    @Test
    void theCountryIsWrittenTheWayOneSaysIt() {
        assertEquals("Inflation im Euroraum", EconomicFigure.of("CPI").orElseThrow().in("Eurozone"));
        assertEquals("Inflation in Deutschland", EconomicFigure.of("CPI").orElseThrow().in("DE"));
        assertEquals("ifo-Geschäftsklima", EconomicFigure.of("ifo Geschäftsklima").orElseThrow().in("DE"));
        assertTrue(EconomicFigure.reach("USA") > EconomicFigure.reach("DE"));
        assertTrue(EconomicFigure.reach("DE") > EconomicFigure.reach("Japan"));
    }
}
