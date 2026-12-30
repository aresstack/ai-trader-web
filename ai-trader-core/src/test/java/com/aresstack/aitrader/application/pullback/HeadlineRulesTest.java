package com.aresstack.aitrader.application.pullback;

import com.aresstack.aitrader.domain.pullback.CauseKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The companies in these headlines are invented; the wording is that of financial news. */
class HeadlineRulesTest {
    @ParameterizedTest(name = "{1}")
    @CsvSource(delimiter = '|', quoteCharacter = '\0', textBlock = """
            GUIDANCE   | Nordwerk senkt Prognose für das laufende Jahr
            GUIDANCE   | Nordwerk AG: Gewinnwarnung nach schwachem Oktober
            GUIDANCE   | Aktie im Fokus: Nordwerk brechen ein - Ausblick enttäuscht
            GUIDANCE   | Halden Micro cuts full-year revenue forecast on weak PC demand
            GUIDANCE   | Halden Micro shares fall 9% after soft fourth-quarter outlook
            GUIDANCE   | Halden Micro warns of lower profit as orders slow
            GUIDANCE   | Halden Micro sees Q1 revenue below estimates
            GUIDANCE   | Halden Micro slides as guidance disappoints
            EARNINGS   | Nordwerk: Gewinn bricht im dritten Quartal ein
            EARNINGS   | Nordwerk verfehlt Erwartungen der Analysten
            EARNINGS   | Aktie im Fokus: Nordwerk rutschen nach Zahlen ab
            EARNINGS   | Halden Micro misses third-quarter earnings estimates
            EARNINGS   | Halden Micro reports wider loss
            EARNINGS   | Demo Corp: Pflichtmeldung 8-K – Geschäftsergebnisse; Abschlüsse und Anlagen
            DOWNGRADE  | ANALYSE-FLASH: Musterbank senkt Nordwerk auf 'Neutral' - Ziel 41 Euro
            DOWNGRADE  | Musterbank senkt Ziel für Nordwerk auf 38 Euro
            DOWNGRADE  | Nordwerk von Musterbank herabgestuft
            DOWNGRADE  | Halden Micro downgraded to hold at Sample Securities
            DOWNGRADE  | Sample Securities cuts Halden Micro price target to $41
            CAPITAL    | Nordwerk beschließt Kapitalerhöhung über 300 Millionen Euro
            CAPITAL    | Nordwerk platziert Wandelanleihe
            CAPITAL    | Halden Micro prices $400 million public offering of common stock
            CAPITAL    | Halden Micro announces proposed convertible senior notes offering
            DEAL       | Übernahme von Nordwerk geplatzt
            DEAL       | Kartellamt untersagt Übernahme von Nordwerk durch Südstahl
            DEAL       | Court blocks merger of Halden Micro and Ostrava Systems
            DEAL       | Ostrava Systems walks away from Halden Micro deal
            LEGAL      | Staatsanwaltschaft durchsucht Büros von Nordwerk
            LEGAL      | Nordwerk ruft 200.000 Fahrzeuge zurück: Rückruf wegen Bremsen
            LEGAL      | Halden Micro discloses SEC probe into revenue accounting
            LEGAL      | FDA rejects Halden Bio's migraine drug
            LEGAL      | Halden Bio plunges after late-stage trial fails
            POLITICS   | Nordwerk leidet unter neuen US-Zöllen
            POLITICS   | Strafzölle: Trump droht Autobauern
            POLITICS   | Halden Micro falls after US tightens export curbs to China
            MANAGEMENT | Vorstandschefin von Nordwerk tritt zurück
            MANAGEMENT | Halden Micro CEO steps down unexpectedly
            INSIDER    | Halden Micro CEO sells 12 million dollars of shares
            INSIDER    | Insider-Verkäufe bei Nordwerk
            SECTOR     | AKTIEN IM FOKUS: Chipwerte unter Druck
            SECTOR     | Chip stocks tumble after a rival's weak outlook
            POLITICS   | AKTIEN IM FOKUS: Autowerte schwach wegen neuer Zölle
            MARKET     | Wall Street closes lower as stocks slump
            REPORT     | Halden Micro opens new office in Ohio
            """)
    void readsTheKindFromTheWording(CauseKind expected, String headline) {
        assertEquals(expected, HeadlineRules.read(headline).kind(), headline);
    }

    @Test
    void lawFirmsLookingForClientsExplainNothing() {
        for (String headline : new String[] {
                "SHAREHOLDER ALERT: Sample Law LLP reminds investors who lost money in Halden Micro of deadline",
                "Rosen Law Firm encourages Halden Micro investors to secure counsel",
                "HMIC INVESTOR ALERT: Class Action Lawsuit Filed on Behalf of Halden Micro Investors"}) {
            assertEquals(0, HeadlineRules.read(headline).weight(), headline);
        }
    }

    @Test
    void goodNewsIsNoReasonForAFall() {
        assertEquals(0, HeadlineRules.read("Halden Micro shares jump 12% after record quarter").weight());
        assertEquals(0, HeadlineRules.read("Nordwerk-Aktie springt nach oben").weight());
        assertTrue(HeadlineRules.read("Halden Micro shares fall although rival stock jumps").weight() > 0);
    }

    @Test
    void aHeadlineThatNamesTheFallCountsMoreThanOneThatDoesNot() {
        assertTrue(HeadlineRules.read("Why Halden Micro stock is falling today").weight() > HeadlineRules.read("Halden Micro opens new office").weight());
        assertEquals(CauseKind.REPORT, HeadlineRules.read("Why Halden Micro stock is falling today").kind());
        assertEquals(0, HeadlineRules.read("").weight());
        assertEquals(0, HeadlineRules.read(null).weight());
    }

    @Test
    void recognisesACompanyByTheDistinctivePartOfItsName() {
        assertTrue(HeadlineRules.names("Nordwerk senkt Prognose", "Nordwerk AG"));
        assertTrue(HeadlineRules.names("Halden Micro's chips are late", "Halden Micro Inc."));
        assertFalse(HeadlineRules.names("Nordwerke Kiel melden Kurzarbeit", "Nordwerk AG"));
        assertFalse(HeadlineRules.names("American stocks close lower", "American Sample Corp"));
        assertTrue(HeadlineRules.names("American Sample cuts forecast", "American Sample Corp"));
        assertFalse(HeadlineRules.names("", "Nordwerk AG"));
        assertFalse(HeadlineRules.names("Demo Versicherung AG legt Quartalszahlen vor", "Demo Chemie AG"), "the invented companies share their first name");
        assertTrue(HeadlineRules.names("Demo Chemie AG legt Quartalszahlen vor", "Demo Chemie AG"));
    }

    @Test
    void theNameOfTheCompanyIsNoNews() {
        assertEquals(CauseKind.SECTOR, HeadlineRules.read("Bank-Aktien unter Druck").kind());
        assertEquals(CauseKind.REPORT, HeadlineRules.read("Nordbank-Aktien unter Druck", "Nordbank AG").kind());
        assertEquals(CauseKind.REPORT, HeadlineRules.read("National Sample Bank-Aktien unter Druck", "National Sample Bank Inc.").kind());
        assertEquals(CauseKind.EARNINGS, HeadlineRules.read("Halden Chips verfehlt die Erwartungen: Gewinn sinkt", "Halden Chips").kind());
        assertEquals(CauseKind.EARNINGS, HeadlineRules.read("Halden misses quarterly estimates", "Halden Chips Inc.").kind(), "the short name");
        assertEquals(CauseKind.GUIDANCE, HeadlineRules.read("Profit warning weighs on Halden", "").kind());
        assertEquals(CauseKind.REPORT, HeadlineRules.read(null, "Halden Chips").kind());
    }
}
