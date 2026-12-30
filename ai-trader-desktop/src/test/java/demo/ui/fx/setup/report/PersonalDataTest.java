package demo.ui.fx.setup.report;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Isin;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.setup.report.PersonalData.Kind;
import demo.ui.fx.setup.report.PersonalData.Known;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every name and number in here is invented. */
class PersonalDataTest {
    private static final Instrument INDUSTRY = new Instrument("7654321", "Demo Industrie AG", "", "EUR", isin("DE000DEMA10"), "DEMA10", BigDecimal.ONE, List.of(), "DMI", "Aktie");
    private static final Instrument BLOCK = new Instrument("81", "Block", "", "USD", isin("US0DEMB2222"), "", BigDecimal.ONE, List.of(), "NOW", "Aktie");

    private final PersonalData data = new PersonalData(new Known(List.of("7000123456"), List.of(INDUSTRY, BLOCK), "Erika", "ERIKAS-PC", "C:\\Users\\Erika", List.of()));

    private String clean(String text) {
        return data.clean(text, true);
    }

    @Test void keysAndLoginsLeave() {
        assertEquals("GET https://demo.example/v1/news?symbol=[Text]&token=[Zugang] failed", clean("GET https://demo.example/v1/news?symbol=DMX&token=abc123def456 failed"));
        assertEquals("api_key: [Zugang], limit 60", clean("api_key: 8f3kD02mfl, limit 60"));
        assertEquals("Authorization: [Zugang]", clean("Authorization: Bearer abcdefghijklmnop"));
        assertEquals("{\"password\":\"[Zugang]\"}", clean("{\"password\":\"demo!geheim\"}"));
        assertEquals("answer to [Zugang] refused", clean("answer to sk-or-v1-demodemodemo refused"));
        assertEquals("mcpEndpoint=/mcp/[Zugang], toolRegistered=0", clean("mcpEndpoint=/mcp/0a1b2c3d4e5f60718293a4b5c6d7e8f901234567, toolRegistered=0"));
        assertEquals("session [Zugang] closed", clean("session 550e8400-e29b-41d4-a716-446655440000 closed"));
        assertEquals("https://[Zugang]@demo.example/feed", clean("https://erika:demo@demo.example/feed"));
        assertEquals("photoTAN [Zugang] sent", clean("photoTAN 123456 sent"));
    }

    @Test void whatOnlyLooksLikeAKeyStays() {
        for (String line : List.of("Token: fehlt", "api_key=null", "com.aresstack.aitrader.application.search.RankedInstrumentSearch: nothing found",
                "written to aitrader-backup-2026-12-30-0412-vollstaendig.zip", "Interface did not react for 2290 ms; the UI thread was in:",
                "Connected at 2026-12-30T04:10:33.980491933Z", "History update #12, 510 candles, last 1767052799000, expectedClose null",
                "Java 21.0.5, Windows 10.0.22631.4602", "listening on 127.0.0.1:47821", "SHA256 of the file differs")) {
            assertEquals(line, clean(line));
        }
    }

    @Test void accountsAndAmountsLeave() {
        assertEquals("Depot [Konto] gelesen", clean("Depot 7000123456 gelesen"));
        assertEquals("Konto [Konto] gelesen", clean("Konto 12345 gelesen"));
        assertEquals("Überweisung an [Konto]", clean("Überweisung an DE89 3704 0044 0532 0130 00"));
        assertEquals("Kunde unter [Nummer]", clean("Kunde unter 4711471147"));
        assertEquals("Wert [Betrag] EUR, davon [Betrag] € frei", clean("Wert 12.345,67 EUR, davon 1 234,00 € frei"));
        assertEquals("gekauft: [Betrag] Stück zu USD [Betrag]", clean("gekauft: 150 Stück zu USD 12.34"));
        assertEquals("EUR/USD: 1 Handelsplätze", clean("EUR/USD: 1 Handelsplätze"));
        assertEquals("Mail an [E-Mail]", clean("Mail an erika.demo@demo.example"));
    }

    @Test void theUserAndTheComputerLeave() {
        assertEquals("java.nio.file.NoSuchFileException: ~\\.ai-trader\\window.json", clean("java.nio.file.NoSuchFileException: C:\\Users\\Erika\\.ai-trader\\window.json"));
        assertEquals("file:///~/Downloads/x.csv", clean("file:///C:/Users/Erika/Downloads/x.csv"));
        assertEquals("moved to ~\\Desktop", clean("moved to D:\\Users\\Paul\\Desktop"));
        assertEquals("signed in: [Benutzer] on [Rechner]", clean("signed in: erika on Erikas-PC"));
        assertEquals("peer [Adresse]:8080", clean("peer 192.168.178.21:8080"));
        assertEquals("OpenJDK (build 21.0.13.1+2-1), [Adresse].", clean("OpenJDK (build 21.0.13.1+2-1), 10.0.13.1."));
        assertEquals("C:\\Users\\Public\\Documents", clean("C:\\Users\\Public\\Documents"));
        assertEquals("Java: 21.0.13, Ausgabe 1", clean("Java: " + ProgramState.version(Runtime.Version.parse("21.0.13.1+2"))));
        assertEquals("21.0.5", ProgramState.version(Runtime.Version.parse("21.0.5+11-LTS")));
    }

    @Test void anOrdinaryWordIsNoUser() {
        PersonalData other = new PersonalData(new Known(List.of(), List.of(), "user", null, null, List.of()));
        assertEquals("Recovery cancelled by the user", other.clean("Recovery cancelled by the user", true));
    }

    @Test void whatWasTypedOrSaidLeaves() {
        assertEquals("Suche „[Text]“: 0 Treffer", clean("Suche „demo pharma“: 0 Treffer"));
        assertEquals("Suche \"[Text]\": 0 Treffer, davon 0 ohne Details", clean("Suche \"demo pharma\": 0 Treffer, davon 0 ohne Details"));
        assertEquals("Suche nach [Text] beim Broker: HTTP 500", clean("Suche nach demo pharma beim Broker: HTTP 500"));
        assertEquals("Echo der eigenen Antwort: „[Text]“", clean("Echo der eigenen Antwort: „Dein Depot steht gut da.“"));
        assertEquals("KeePass-Eintrag angelegt: [Text]", clean("KeePass-Eintrag angelegt: Erikas Finnhub"));
        // The program's own words say where something went wrong.
        assertEquals("„Nachrichten“ ließ sich nicht öffnen", clean("„Nachrichten“ ließ sich nicht öffnen"));
        assertEquals("Cannot invoke \"String.length()\" because \"this.title\" is null", clean("Cannot invoke \"String.length()\" because \"this.title\" is null"));
    }

    @Test void aSecurityHasTheSameNumberHoweverItIsWritten() {
        assertEquals("Wertpapier 1 (Wertpapier 1, Wertpapier 1) auf 7: Wertpapier 1", clean("DEMO INDUSTRIE AG (" + INDUSTRY.isin() + ", DEMA10) auf 7: 7654321"));
        assertEquals("Wertpapier 2, danach Wertpapier 1", clean("Block, danach Demo Industrie AG"));
        assertEquals("the block now holds DEMOCRACY", clean("the block now holds DEMOCRACY"));
        // Headlines leave out what lawyers add to a name.
        assertEquals("Wertpapier 1 legt Zahlen vor", clean("Demo Industrie legt Zahlen vor"));
        PersonalData broker = new PersonalData(new Known(List.of(), List.of(new Instrument("8", "DEMO ENERGIE AG NA O.N.", "", "EUR")), "", "", "", List.of()));
        assertEquals("Wertpapier 1 steigt, Demo Energiewende nicht", broker.clean("Demo Energie steigt, Demo Energiewende nicht", true));
        assertEquals("Wertpapier 2 81 mal", clean("NOW 81 mal"));
        // One the program does not know is recognised by its number.
        assertEquals("Wertpapier 3: keine Seite", clean(isin("DE000DEMZ77") + ": keine Seite"));
        assertEquals("WKN Wertpapier 3 und WKN Wertpapier 4", clean("WKN DEMZ77 und WKN 123456"));
    }

    @Test void aCompanyIsRecognisedByItsFirstWordAsInAHeadline() {
        PersonalData shares = new PersonalData(new Known(List.of(), List.of(new Instrument("1", "Lumoptic Devices Inc", "", "USD"),
                new Instrument("2", "Marlowick AG", "", "EUR"), new Instrument("3", "Marlowick Motors AG", "", "EUR"),
                new Instrument("4", "Call Pantrivo 80 September 2026", "", "EUR"), new Instrument("5", "Deutsche Demowerke AG", "", "EUR")), "", "", "", List.of()));
        assertEquals("Wertpapier 1 hebt die Prognose an", shares.clean("Lumoptic hebt die Prognose an", true));
        assertEquals("Wertpapier 2 und Wertpapier 3", shares.clean("Marlowick Motors und Marlowick", true));
        // Half the list is called by its country, and what a bank issues by its kind.
        assertEquals("Deutsche Börse: Call gekauft", shares.clean("Deutsche Börse: Call gekauft", true));
    }

    @Test void theUsersOwnLimitsAreKnownHoweverTheyAreWritten() {
        PersonalData own = new PersonalData(new Known(List.of(), List.of(), "", "", "", List.of(new BigDecimal("1750"), new BigDecimal("62.50"))));
        for (String said : List.of("1.750 € · Risiko 40 €", "Einsatz 1750€", "1.750,00 EUR", "höchstens 62,50 €")) assertTrue(own.limit(said), said);
        for (String said : List.of("11.750 €", "1.750 Stück", "1.750,40 €", "62 €", "162,50 €")) assertFalse(own.limit(said), said);
    }

    /** 100 € for a trade tells something about the user, although it is also what everybody may lose with one at first. */
    @Test void eachLimitIsComparedWithItsOwnProposal() {
        TraderProfile usual = TraderProfile.standard();
        BigDecimal loss = usual.lossPerTrade().amount(), stake = usual.stakePerTrade().amount();
        assertEquals(List.of(), ProblemReports.limits(usual));
        assertEquals(List.of(loss), ProblemReports.limits(usual.withStakePerTrade(usual.lossPerTrade())));
        assertEquals(List.of(stake), ProblemReports.limits(usual.withLossPerTrade(usual.stakePerTrade())));
        assertEquals(List.of(new BigDecimal("1750"), new BigDecimal("40")), ProblemReports.limits(usual.withStakePerTrade(Money.eur("1750")).withLossPerTrade(Money.eur("40"))));
    }

    @Test void securitiesStayWhenWanted() {
        assertEquals("Demo Industrie AG (" + INDUSTRY.isin() + "): Depot [Konto]", data.clean("Demo Industrie AG (" + INDUSTRY.isin() + "): Depot 7000123456", false));
    }

    @Test void stepsOfAStackTraceStayAsTheyAre() {
        String step = "\tat java.base/java.util.concurrent.locks.LockSupport.park(LockSupport.java:221)";
        assertEquals(step, clean(step));
        assertEquals("\t... 32 more", clean("\t... 32 more"));
        assertEquals("Caused by: java.io.FileNotFoundException: ~\\a.json", clean("Caused by: java.io.FileNotFoundException: C:\\Users\\Erika\\a.json"));
    }

    @Test void theWordsOfAWindowAreJudgedByThemselves() {
        assertTrue(data.in("Depot 7000123456", PersonalData.PRIVATE));
        assertTrue(data.in("C:\\Users\\Erika\\Sicherungen", PersonalData.PRIVATE));
        assertTrue(data.in("Demo Industrie AG", PersonalData.SECURITIES));
        assertFalse(data.in("Demo Industrie AG", PersonalData.PRIVATE));
        // A price and the name of a page are nobody's secret.
        assertFalse(data.in("97,02 €", PersonalData.PRIVATE));
        assertFalse(data.in("Einstellungen unter „Kürzel“", PersonalData.PRIVATE));
        assertFalse(data.in(null, PersonalData.PRIVATE));
    }

    @Test void everyStandInIsRecognised() {
        for (Kind kind : Kind.values()) {
            if (kind != Kind.SECURITY) assertTrue(PersonalData.STAND_IN.matcher(kind.word()).matches(), kind.word());
        }
        assertTrue(PersonalData.STAND_IN.matcher("Wertpapier 12").matches());
    }

    /** The invented number with its check digit. */
    private static String isin(String number) {
        return IntStream.rangeClosed(0, 9).mapToObj(digit -> number + digit).filter(Isin::valid).findFirst().orElseThrow();
    }
}
