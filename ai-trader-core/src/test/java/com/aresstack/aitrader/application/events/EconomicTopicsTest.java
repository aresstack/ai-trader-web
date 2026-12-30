package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The catalogue that turns the providers' titles into plain German. */
class EconomicTopicsTest {
    private final EconomicTopics topics = EconomicTopics.standard();

    @Test void everyTopicSaysWhatIsMeasuredAndWhyItMatters() {
        assertTrue(topics.topics().size() > 40);
        for (EconomicTopics.Topic topic : topics.topics()) {
            assertFalse(topic.what().isBlank(), topic + " says nothing about what is measured");
            assertFalse(topic.why().isBlank(), topic + " does not say why it matters");
            assertEquals(topic.higher().isBlank(), topic.lower().isBlank(), topic + " explains only one direction");
            for (String text : List.of(topic.name("USA"), topic.what(), topic.why(), topic.higher(), topic.lower())) {
                assertFalse(text.contains("—") || text.contains(" – "), topic + ": " + text);
            }
        }
    }

    @ParameterizedTest @CsvSource(delimiter = '|', textBlock = """
            Inflation Rate YoY             | USA         | inflation           | HIGH   | US-Inflation                       | Inflation zum Vorjahr
            CPI s.a                        | USA         | inflation           | HIGH   | US-Inflation                       | Preisindex, saisonbereinigt
            Cleveland CPI MoM              | USA         | fruehschaetzung     | LOW    | US-Schnellschätzung der Konjunktur | Inflation zum Vormonat, geglättet
            Verbraucherpreisindex          | Deutschland | inflation           | HIGH   | Inflation Deutschland              | Verbraucherpreisindex
            Verbraucherpreisindex          | China       | inflation           | MEDIUM | Inflation China                    | Verbraucherpreisindex
            Core PCE Price Index YoY       | USA         | pce                 | HIGH   | US-Konsum und PCE-Inflation        | Kernrate zum Vorjahr
            Core PCE Prices QoQ Final      | USA         | wachstum            | MEDIUM | US-Wirtschaftswachstum             | Kernrate der Preise im Quartal (endgültig)
            GDP Growth Rate QoQ Adv        | USA         | wachstum            | HIGH   | US-Wirtschaftswachstum             | Wachstum zum Vorquartal, aufs Jahr gerechnet (erste Schätzung)
            Non Farm Payrolls              | USA         | arbeitsmarktbericht | HIGH   | US-Arbeitsmarktbericht             | Neue Stellen
            Unemployment Rate              | USA         | arbeitsmarktbericht | HIGH   | US-Arbeitsmarktbericht             | Arbeitslosenquote
            Arbeitslosenquote              | Deutschland | arbeitslosigkeit    | MEDIUM | Arbeitslosigkeit Deutschland       | Arbeitslosenquote
            ADP Employment Change          | USA         | adp                 | MEDIUM | ADP-Stellenbericht                 | Neue Stellen bei Privatfirmen
            ADP Employment Change Weekly   | USA         | adp-woche           | LOW    | ADP-Stellenzahl der Woche          | Neue Stellen je Woche
            Fed Interest Rate Decision     | USA         | zinsentscheid       | HIGH   | Zinsentscheid der Fed              | Leitzins, obere Grenze
            Zinsentscheid der EZB          | Euroraum    | zinsentscheid       | HIGH   | Zinsentscheid der EZB              | Zinsentscheid der EZB
            ISM Manufacturing PMI          | USA         | ism-industrie       | HIGH   | ISM-Index der US-Industrie         | Gesamtindex
            S&P Global Services PMI Final  | USA         | einkaufsmanager     | LOW    | US-Einkaufsmanagerindex            | Dienstleister (endgültig)
            Retail Sales MoM               | USA         | einzelhandel        | HIGH   | US-Einzelhandelsumsatz             | Umsatz zum Vormonat
            Umsatz im Einzelhandel         | Deutschland | einzelhandel        | LOW    | Einzelhandelsumsatz Deutschland    | Umsatz im Einzelhandel
            Auftragseingang im Bauhauptgewerbe | Deutschland | immobilien      | LOW    | Immobilienmarkt Deutschland        | Auftragseingang im Bauhauptgewerbe
            ifo-Geschäftsklimaindex        | Deutschland | ifo                 | MEDIUM | ifo-Geschäftsklima                 | ifo-Geschäftsklimaindex
            10-Year Note Auction           | USA         | anleiheauktion      | LOW    | US-Anleiheauktion                  | Staatsanleihe über 10 Jahre
            Fed Cook Speech                | USA         | notenbank-rede      | LOW    | Rede aus der US-Notenbank          | Rede von Cook (Fed)
            Christmas                      | USA         | feiertag            | LOW    | US-Feiertag                        | Weihnachten
            Großer Verfallstag             | USA         | verfallstag         | HIGH   | US-Verfallstag                     | Großer Verfallstag
            """)
    void aTitleOfAProviderGetsAGermanNameAndAWeight(String title, String country, String id, EconomicTopics.Weight weight, String name, String row) {
        EconomicTopics.Topic topic = topics.of(title, country).orElseThrow();
        assertEquals(id, topic.id());
        assertEquals(weight, topic.weight(title, country));
        assertEquals(name, topic.name(country));
        assertEquals(row, topic.rowName(title));
    }

    /** Titles as they stood in the calendar of one real fortnight; every one has to be known. */
    @Test void nothingFromARealCalendarStaysEnglishWithoutExplanation() {
        for (String title : List.of("10-Year Note Auction", "17-Week Bill Auction", "2-Year FRN Auction", "5-Year TIPS Auction", "30-Year Bond Auction",
                "15-Year Mortgage Rate", "API Crude Oil Stock Change", "Atlanta Fed GDPNow", "Average Hourly Earnings MoM", "Baker Hughes Total Rigs Count",
                "Balance of Trade", "Building Permits MoM Final", "Challenger Job Cuts", "Chicago PMI", "Construction Spending MoM", "Consumer Credit Change",
                "Consumer Inflation Expectations", "Continuing Jobless Claims", "Corporate Profits QoQ Final", "Dallas Fed Services Revenues Index",
                "Durable Goods Orders ex Defense MoM", "EIA Cushing Crude Oil Stocks Change", "EIA Natural Gas Stocks Change", "EIA Short-Term Energy Outlook",
                "Existing Home Sales", "Exports", "FOMC Minutes", "Factory Orders ex Transportation", "Fed Balance Sheet", "GDP Price Index QoQ Final",
                "Goods Trade Balance Adv", "House Price Index YoY", "JOLTs Job Quits", "LMI Logistics Managers Index", "MBA Purchase Index",
                "Michigan 5 Year Inflation Expectations Prel", "Monthly Budget Statement", "NFIB Business Optimism Index", "NY Fed Bill Purchases 1 to 4 months",
                "New Home Sales MoM", "Non Defense Goods Orders Ex Air", "Participation Rate", "Personal Income MoM", "Quarterly Grain Stocks - Corn",
                "RCM/TIPP Economic Optimism Index", "Real Consumer Spending QoQ Final", "Real Earnings MoM", "Redbook YoY", "Reserve Balances with Fed Banks",
                "Retail Inventories Ex Autos MoM Adv", "S&P/Case-Shiller Home Price MoM", "Total Vehicle Sales", "Used Car Prices YoY", "Wholesale Sales MoM")) {
            EconomicTopics.Topic topic = topics.of(title, "USA").orElseThrow(() -> new AssertionError("no topic for " + title));
            assertFalse(topic.rowName(title).startsWith(title), title + " has no German name");
        }
    }

    @Test void aMeetingWithoutAKnownTitleStillHasAnExplanation() {
        assertEquals("zinsentscheid", topics.of(EventKind.CENTRAL_BANK, "Geldpolitische Sitzung", "Schweiz").orElseThrow().id());
        assertEquals("politik", topics.of(EventKind.POLITICS, "Entscheidung über den Haushalt", "USA").orElseThrow().id());
        assertTrue(topics.of(EventKind.ECONOMIC_RELEASE, "Gästeübernachtungen im Inland", "Deutschland").isEmpty());
    }

    @ParameterizedTest @CsvSource(delimiter = '|', textBlock = """
            2.7     | %         | 2,7 %
            3.0     | %         | 3,0 %
            227     | K         | 227 Tsd.
            8.140   | M         | 8,14 Mio.
            -98.2   | $ B       | −98,2 Mrd. $
            6.54    | $ T       | 6,54 Bio. $
            -34     | Bcf       | −34 Mrd. Kubikfuß
            52.5    | ''        | 52,5
            1250    | ''        | 1.250
            """)
    void figuresReadLikeInAGermanNewspaper(String value, String unit, String text) {
        assertEquals(text, EconomicFigures.value(new EventDetails.Reading(new BigDecimal(value), unit, "")));
    }

    @ParameterizedTest @CsvSource(delimiter = '|', textBlock = """
            Dec 2026   | Dezember
            Q3 2026    | 3. Quartal
            Dec 2024   | Dezember 2024
            12/19 2026 | Woche bis 19. Dezember
            01/02 2026 | Woche bis 2. Januar
            Q3 26      | Q3 26
            """)
    void periodsAreNamedInGerman(String period, String text) {
        assertEquals(text, EconomicFigures.period(period, LocalDate.of(2027, 1, 8)));
    }
}
