package com.aresstack.aitrader.application.pullback;

import com.aresstack.aitrader.domain.pullback.CauseKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.stream.Stream;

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
            DRUG       | FDA rejects Halden Bio's migraine drug
            DRUG       | Halden Bio plunges after late-stage trial fails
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

    /** Read for the company named in the headline; Ostrava Systems and Südstahl are somebody else. */
    @ParameterizedTest(name = "{1}")
    @CsvSource(delimiter = '|', quoteCharacter = '\0', textBlock = """
            INSOLVENCY   | Nordwerk meldet Insolvenz an
            INSOLVENCY   | Nordwerk stellt Antrag auf Gläubigerschutz
            INSOLVENCY   | Insolvenz von Nordwerk: Anleger gehen leer aus
            INSOLVENCY   | Zulieferer Nordwerk ist pleite
            INSOLVENCY   | Nordwerk geht das Geld aus
            INSOLVENCY   | Halden Micro files for Chapter 11 protection
            INSOLVENCY   | Halden Micro raises substantial doubt about ability to continue as going concern
            INSOLVENCY   | Halden Micro skips interest payment, shares sink
            INSOLVENCY   | Halden Micro: Pflichtmeldung 8-K – wesentlicher Vertrag beendet; Insolvenzverfahren; vorzeitige Fälligkeit einer Verbindlichkeit
            ACCOUNTS     | Nordwerk verschiebt Jahresabschluss
            ACCOUNTS     | Wirtschaftsprüfer verweigert Nordwerk das Testat
            ACCOUNTS     | Halden Micro to restate two years of results
            ACCOUNTS     | Halden Micro auditor resigns
            ACCOUNTS     | Halden Micro: Pflichtmeldung 8-K – frühere Abschlüsse nicht mehr verlässlich
            SHORT_SELLER | Leerverkäufer erhebt schwere Vorwürfe gegen Nordwerk
            SHORT_SELLER | Halden Micro sinks after short-seller report
            ORDER_LOST   | Nordwerk verliert Großauftrag an Südstahl
            ORDER_LOST   | Südstahl storniert Auftrag bei Nordwerk
            ORDER_LOST   | Großkunde springt ab: Nordwerk unter Druck
            ORDER_LOST   | Nordwerk bricht ein, weil Großkunde Südstahl Insolvenz anmeldet
            ORDER_LOST   | Halden Micro loses $300 million contract
            ORDER_LOST   | Halden Micro shares drop as Ostrava cancels orders
            DRUG         | Halden Bio: Studie zu Alzheimer-Wirkstoff gescheitert
            DRUG         | FDA places clinical hold on Halden Bio study
            DRUG         | Halden Bio stock drops on side effects of weight-loss pill
            DIVIDEND_CUT | Nordwerk streicht die Dividende
            DIVIDEND_CUT | Nordwerk setzt Dividende für 2027 aus
            DIVIDEND_CUT | Halden Micro slashes dividend by half
            DIVIDEND_CUT | Halden Micro suspends quarterly dividend to preserve cash
            WRITE_DOWN   | Nordwerk schreibt zwei Milliarden Euro auf Südstahl ab
            WRITE_DOWN   | Halden Micro takes $2 billion writedown
            WRITE_DOWN   | Halden Micro: Pflichtmeldung 8-K – wesentliche Wertminderung
            INCIDENT     | Cyberangriff legt Nordwerk lahm
            INCIDENT     | Explosion in Werk von Nordwerk
            INCIDENT     | Warnstreik bei Nordwerk
            INCIDENT     | Halden Air falls after plane crash
            INCIDENT     | Workers at Halden Micro vote to strike
            INCIDENT     | Halden Micro halts production after fire
            DELAY        | Nordwerk verschiebt Produktionsstart des neuen Modells
            DELAY        | Halden Micro delays launch of AI chip
            PURCHASE     | Nordwerk übernimmt Südstahl für drei Milliarden Euro
            PURCHASE     | Halden Micro falls after agreeing to buy Ostrava Systems for $5 billion
            COMPETITION  | Preiskampf belastet Nordwerk
            COMPETITION  | Halden Micro drops as rival unveils cheaper chip
            COMPETITION  | Halden Micro loses market share in China
            INDEX_EXIT   | Nordwerk muss den Dax verlassen
            INDEX_EXIT   | Ostrava Systems to replace Halden Micro in Nasdaq-100
            SPIN_OFF     | Nordwerk: Abspaltung der Stahlsparte vollzogen
            SPIN_OFF     | Halden Micro completes spin-off of storage unit
            LEGAL        | Halden Bio gets FDA warning letter for Ohio plant
            LEGAL        | Halden Micro: Pflichtmeldung 8-K – Hinweis auf Börsenausschluss oder Regelverstoß
            DOWNGRADE    | Halden Micro cut to sell by Sample Securities
            EARNINGS     | Halden Micro shares sink despite strong results
            """)
    void readsTheNarrowerKindsToo(CauseKind expected, String headline) {
        assertEquals(expected, HeadlineRules.read(headline, company(headline)).kind(), headline);
    }

    /** Words that sound like a reason and are none, or are another one. */
    @ParameterizedTest(name = "{1}")
    @CsvSource(delimiter = '|', quoteCharacter = '\0', textBlock = """
            REPORT      | Insolvenz von Südstahl trifft Nordwerk
            REPORT      | Nordwerk-Aktie fällt: Zulieferer Südstahl ist insolvent
            REPORT      | Halden Micro shares fall on Ostrava Systems bankruptcy
            REPORT      | Droht Nordwerk die Insolvenz?
            REPORT      | Is Halden Micro going bankrupt?
            COMPETITION | Halden Micro slides after rival Ostrava cuts outlook
            COMPETITION | Nordwerk fällt nach Gewinnwarnung des Konkurrenten Südstahl
            GUIDANCE    | Halden Micro cuts outlook as rivals gain ground
            GUIDANCE    | Halden Micro cuts forecast as orders slow
            GUIDANCE    | Halden Micro cuts outlook but keeps dividend
            REPORT      | Halden Micro cuts 500 jobs to protect dividend
            REPORT      | Nordwerk: Dividendenabschlag drückt den Kurs
            REPORT      | Halden Micro trades lower ex-dividend
            REPORT      | Nordwerk-Aktie verliert trotz Großauftrag
            REPORT      | Nordwerk kündigt Vertrag mit Südstahl an
            REPORT      | Halden Micro loses 5% after contract win
            REPORT      | Nordwerk verliert Vorstand für Technik
            EARNINGS    | Halden Bio drug sales miss estimates
            EARNINGS    | Halden Micro misses estimates in quarterly report
            REPORT      | Workers and Halden Micro strike deal
            REPORT      | Halden Micro brand in China grows
            REPORT      | Südstahl übernimmt Nordwerk
            REPORT      | Ostrava Systems agrees to buy Halden Micro
            REPORT      | Finanzvorstand übernimmt Leitung von Nordwerk
            REPORT      | Halden Micro to buy back $2 billion of shares
            REPORT      | Halden Micro to sell chip unit for $2 billion
            REPORT      | Nordwerk steigt in den MDAX auf
            DEAL        | Übernahme von Nordwerk durch Wettbewerber geplatzt
            """)
    void isNotFooledByAWord(CauseKind expected, String headline) {
        assertEquals(expected, HeadlineRules.read(headline, company(headline)).kind(), headline);
    }

    private static String company(String headline) {
        return Stream.of("Nordwerk", "Halden Micro", "Halden Bio", "Halden Air").filter(headline::contains).findFirst().orElseThrow();
    }

    /** Nothing would be worse than to call the wrong company bankrupt or a fraud: in doubt the headline speaks for itself, but it is not lost. */
    @Test
    void graveNewsNeedsTheNameOfTheCompany() {
        for (String headline : new String[] {"Halden Micro files for bankruptcy", "Halden Micro to restate two years of results"}) {
            assertTrue(HeadlineRules.read(headline, "Halden Micro Inc.").kind().grave(), headline);
            assertEquals(new HeadlineRules.Reading(CauseKind.REPORT, 0.6), HeadlineRules.read(headline, "Ostrava Systems"), headline);
            assertEquals(new HeadlineRules.Reading(CauseKind.REPORT, 0.6), HeadlineRules.read(headline), headline);
        }
        assertEquals(CauseKind.COMPETITION, HeadlineRules.read("Halden Micro falls after rival restates results", "Halden Micro").kind());
        assertTrue(HeadlineRules.read("Is Halden Micro going bankrupt?", "Halden Micro").weight() < 0.6, "a question says nothing");
    }

    @Test
    void everyKindThatNewsCanTellHasItsWordsAndAWeight() {
        for (CauseKind kind : CauseKind.values()) {
            if (kind == CauseKind.DIVIDEND || kind == CauseKind.SPLIT || kind == CauseKind.REPORT) continue;
            assertTrue(HeadlineWords.KINDS.containsKey(kind), kind.label());
            assertTrue(HeadlineRules.weight(kind) > 0, kind.label());
        }
    }

    @Test
    void aQuestionSaysNothingExceptThatThePriceFell() {
        assertEquals(0.45, HeadlineRules.read("Why Is Halden Micro Stock Down 9% Today?").weight());
        assertEquals(0.45, HeadlineRules.read("Nordwerk-Aktie bricht ein: Einstiegschance?").weight());
        assertEquals(0.2, HeadlineRules.read("Should You Buy Halden Micro Stock After Its 20% Drop?").weight());
    }

    @Test
    void whatFundsReportOfTheirHoldingsExplainsNothing() {
        assertEquals(0, HeadlineRules.read("Sample Advisors LLC acquires 12,000 shares of Halden Micro").weight());
        assertEquals(0, HeadlineRules.read("10,000 Shares in Halden Micro Inc. (NASDAQ:HMIC) Bought by Sample Wealth Partners").weight());
        assertEquals(CauseKind.INSIDER, HeadlineRules.read("Insider Selling: Halden Micro Inc. (NASDAQ:HMIC) CEO Sells 10,000 Shares of Stock").kind());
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
