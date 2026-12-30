package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.domain.briefing.daily.DailyFact;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyPart;
import com.aresstack.aitrader.domain.briefing.daily.DailyReport;
import com.aresstack.aitrader.domain.briefing.daily.DailySection;
import com.aresstack.aitrader.domain.briefing.daily.WatchOutcome;
import com.aresstack.aitrader.domain.briefing.daily.WatchPoint;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The report the program writes from its data alone. */
class DailyDraftTest {
    private static void says(String text, String... sentences) {
        for (String sentence : sentences) assertTrue(text.contains(sentence), () -> "Missing: " + sentence + "\nin:\n" + text);
    }

    private static void silent(String text, String... words) {
        for (String word : words) assertFalse(text.contains(word), () -> "Should not say: " + word + "\nin:\n" + text);
    }

    @Test
    void theMorningTellsTheNightTheOwnValuesAndTheDay() {
        DailyDraft morning = DailyFixtures.draft(DailyFixtures.morning());
        assertEquals(List.of(DailySection.MARKETS, DailySection.MINE, DailySection.WORLD, DailySection.DATES, DailySection.WATCH), morning.sections());
        says(DailyFixtures.text(morning),
                "Die Wall Street hat gestern nachgegeben: Der S&P 500 verlor 0,6 % und der Nasdaq 100 1,1 %.",
                "Asiens Börsen geben heute früh nach: Der Nikkei 225 liegt 0,8 % im Minus und der Hang Seng 1,3 %.",
                "Demo Industrie hat gestern 4,2 % verloren, etwa dreimal so viel wie an einem normalen Tag.",
                "Das wichtigste Thema ist „Handelsstreit zwischen den USA und China“ mit 5 Meldungen seit gestern Abend. Die Meldungen deuten darauf hin: Neue Zölle und Gegenzölle.",
                "Von deinen Werten hat Demo Industrie dadurch Gegenwind: Teurere Einfuhr trifft Hersteller, die viel in die USA liefern.",
                "Um 14:30 Uhr: US-Inflation. Erwartet werden 3,1 %, beim letzten Mal waren es 3,0 %.",
                "Auf den DAX: Die Vorgaben aus New York und Asien sind schwach, ein Tag im Minus liegt nahe.");
        assertEquals(List.of(WatchPoint.Kind.MARKET_DOWN, WatchPoint.Kind.RESULTS, WatchPoint.Kind.RELEASE, WatchPoint.Kind.RECOVERS),
                morning.points().stream().map(WatchPoint::kind).toList());
        // The opening in Frankfurt, results after the close in New York at an unknown minute, the documented time, the end of the day.
        assertEquals(Arrays.asList(LocalTime.of(9, 0), null, LocalTime.of(14, 30), LocalTime.of(22, 0)), morning.points().stream().map(WatchPoint::until).toList());
    }

    @Test
    void aWarrantIsToldWithItsUnderlyingItsTimeAndWhatIsToDo() {
        String mine = DailyText.plain(DailyFixtures.draft(DailyFixtures.morning()).part(DailySection.MINE).text());
        says(mine, "Demo Industrie hat gestern 4,2 % verloren", "Dein Call auf Demo Industrie hat gestern 18,5 % verloren und läuft noch 45 Tage, bis zum 17. April.",
                "Bis zum letzten Tag muss Demo Industrie noch 9,8 % steigen, damit du im Plus bist.",
                "Jeder Tag ohne Bewegung kostet etwa 2,2 % vom Wert, der Wechsel in einen Schein mit längerer Laufzeit rückt näher.");
        assertTrue(mine.indexOf("Demo Industrie hat gestern") < mine.indexOf("Dein Call"), mine);
    }

    @Test
    void everyValueHasItsParagraphAndAWarrantStaysWithItsUnderlying() {
        DailyReport morning = DailyFixtures.report(DailyFixtures.morning());
        List<String> mine = paragraphs(morning, DailySection.MINE);
        assertEquals(2, mine.size(), mine.toString());
        says(mine.getFirst(), "Demo Industrie hat gestern 4,2 % verloren", "Dein Call auf Demo Industrie hat gestern 18,5 % verloren", "der Wechsel in einen Schein");
        assertTrue(mine.getLast().startsWith("Demo Halbleiter hat gestern"), mine.toString());
        // What all of them did stands before the first one.
        DailyReport evening = DailyFixtures.report(DailyFixtures.evening());
        assertEquals("Die Werte in deinem Depot haben heute zusammen 0,8 % gewonnen, das sind 96,40 €.", paragraphs(evening, DailySection.MINE).getFirst());
        // The markets are read as one, dates and points to watch one by one.
        assertEquals(1, paragraphs(morning, DailySection.MARKETS).size());
        for (DailySection section : List.of(DailySection.DATES, DailySection.WATCH)) {
            for (String paragraph : paragraphs(morning, section)) assertTrue(paragraph.matches("(Um|Heute|Nach|Auf|Außerdem) .*"), paragraph);
        }
        assertTrue(paragraphs(morning, DailySection.WATCH).size() > 1);
        String written = DailyText.plain(morning.text());
        assertTrue(written.contains("\nDemo Industrie hat gestern"), written);
    }

    private static List<String> paragraphs(DailyReport report, DailySection section) {
        return DailyText.plain(report.text(report.part(section).orElseThrow())).lines().toList();
    }

    @Test
    void aBarrierInAnotherCurrencyIsComparedWithThePriceTheWarrantKnows() {
        DailyInputs.Value morning = knockOutInKroner("384.00");
        DailyDraft draft = DailyFixtures.draft(DailyFixtures.with(DailyFixtures.morning(), List.of(morning)));
        WatchPoint barrier = draft.points().stream().filter(point -> point.kind() == WatchPoint.Kind.HOLDS_ABOVE).findFirst().orElseThrow();
        assertEquals("die Marke von 372,00 DKK", DailyText.plain(barrier.expected()));

        says(evening(barrier, knockOutInKroner("390.00")), "Demo Nordisk A/S hat die Marke von 372,00 DKK gehalten und steht bei 390,00 DKK.");
        says(evening(barrier, knockOutInKroner("370.50")), "Demo Nordisk A/S ist unter die Marke von 372,00 DKK gefallen und steht bei 370,50 DKK.");
        // The product is gone and with it the price in kroner; the euros of the home market say nothing about the mark.
        says(evening(barrier, morning.underlying()), "Demo Nordisk A/S: Zum Vergleich fehlt ein Kurs.");
    }

    private static String evening(WatchPoint point, DailyInputs.Value own) {
        return DailyFixtures.text(DailyFixtures.draft(DailyFixtures.with(DailyFixtures.evening(), List.of(own)), List.of(point), List.of()));
    }

    /** A knock-out with its barrier in kroner on a share the program follows in Germany, in euros. */
    private static DailyInputs.Value knockOutInKroner(String price) {
        DailyInputs.Value kroner = DailyFixtures.share("i9", "Demo Nordisk A/S", "DK000DEMO091", "DEMON", "DK", false, price, "DKK", -0.4, -1.2, 1.1, null);
        DailyInputs.Value product = DailyFixtures.warrant(kroner, 210, "372.00");
        DailyInputs.Value euros = DailyFixtures.share("i9", "Demo Nordisk A/S", "DK000DEMO091", "DEMON", "DK", false, "51.50", "EUR", -0.4, -1.2, 1.1, null);
        return new DailyInputs.Value(product.key(), product.name(), product.isin(), product.symbol(), product.country(), product.held(), product.price(), product.currency(), product.session(),
                product.running(), product.early(), product.percent(), product.week(), product.usual(), product.low(), product.causes(), product.product(), euros, product.advice(), product.source(),
                product.at());
    }

    @Test
    void aSentenceEndsOnceAlsoBehindAnAbbreviation() {
        EventDetails.Reading before = new EventDetails.Reading(new BigDecimal("128"), "Tsd.", "Jan");
        DailyInputs in = DailyFixtures.withDates(DailyFixtures.morning(), DailyFixtures.appointments(DailyFixtures.entry("jobs", EventKind.ECONOMIC_RELEASE, EventSubject.country("US"),
                EventTiming.at(DailyFixtures.TUESDAY, LocalTime.of(8, 30), MarketSession.NEW_YORK), new EventDetails.Economic("Nonfarm Payrolls", before, null, null))));
        String text = DailyFixtures.text(DailyFixtures.draft(in));
        says(text, "beim letzten Mal waren es 128 Tsd.".replace("beim", "Beim"));
        silent(text, "..");
    }

    @Test
    void everyWarrantInTheDepotIsToldHoweverManyThereAre() {
        DailyInputs in = DailyFixtures.morning();
        List<DailyInputs.Value> values = new ArrayList<>(in.values());
        List<String> underlyings = List.of("Alpha", "Beta", "Gamma", "Delta", "Epsilon", "Zeta");
        for (int i = 0; i < underlyings.size(); i++) {
            DailyInputs.Value under = DailyFixtures.share("u" + i, "Demo " + underlyings.get(i) + " AG", "DE000DEMO1" + i + "0", "", "DE", false, "50.00", "EUR", -1.0 - i / 10.0, 1.0, 1.5, "20.00");
            values.add(DailyFixtures.renamed(DailyFixtures.warrant(under, 100 + i, null), "w" + i, "DEMO Call " + i));
        }
        DailyDraft draft = DailyFixtures.draft(DailyFixtures.with(in, values));
        String mine = DailyText.plain(draft.part(DailySection.MINE).text());
        for (String underlying : underlyings) says(mine, "Dein Call auf Demo " + underlying + " hat gestern 18,5 % verloren und läuft noch 1");
        // The first are told at length, the others in one sentence each.
        assertTrue(mine.split("damit du im Plus bist", -1).length - 1 <= 3, mine);
        assertEquals(7, draft.musts().size());
    }

    @Test
    void beforeNewYorkTellsWhatCameOutAndTheAmericanShares() {
        DailyInputs in = DailyFixtures.beforeNewYork();
        String waiting = DailyFixtures.text(DailyFixtures.draft(in));
        says(waiting, "Der DAX liegt 0,5 % im Minus bei 24.202 Punkten", "Demo Halbleiter liegt in Deutschland 2,6 % im Plus bei 190,20 €.",
                "US-Inflation kam um 14:30 Uhr, das Ergebnis steht noch nicht im Kalender.",
                "Nach Börsenschluss in New York legt Demo Halbleiter Quartalszahlen vor, erwartet werden 3,10 $ Gewinn je Aktie.",
                "Vorsicht: Bis zum Knock-out fehlen nur noch 4,8 %.", "Neu bei den Ideen: Demo Versand mit einem Ziel bei 48,00 €.");
        DailyInputs out = DailyFixtures.withDates(in, DailyFixtures.appointments(DailyFixtures.prices(DailyFixtures.TUESDAY, "3.3"), DailyFixtures.results(DailyFixtures.TUESDAY, null)));
        says(DailyFixtures.text(DailyFixtures.draft(out)), "US-Inflation, veröffentlicht um 14:30 Uhr: 3,3 %, mehr als die erwarteten 3,1 %. Die Preise steigen schneller als erwartet.");
    }

    @Test
    void whatTradesAheadOfAnOpeningIsToldAndGivesTheDirection() {
        DailyInputs noon = DailyFixtures.beforeNewYork();
        List<DailyInputs.Market> markets = new ArrayList<>(noon.markets());
        markets.set(0, DailyFixtures.ahead(markets.get(0), "5838.1", 0.44, noon.now()));
        markets.set(1, DailyFixtures.ahead(markets.get(1), "20541.4", 0.6, noon.now()));
        DailyDraft waiting = DailyFixtures.draft(DailyFixtures.withMarkets(noon, markets));
        assertTrue(DailyFixtures.text(waiting).startsWith("Marktlage\nVor der Eröffnung liegt der S&P 500 0,4 % im Plus und der Nasdaq 100 0,6 %. Der DAX liegt"), DailyFixtures.text(waiting));
        says(DailyFixtures.text(waiting), "Auf den S&P 500: Die Vorgaben vor der Eröffnung sind freundlich, ein Tag im Plus liegt nahe.");
        WatchPoint america = waiting.points().stream().filter(point -> point.key().equals("US")).findFirst().orElseThrow();
        assertEquals(WatchPoint.Kind.MARKET_UP, america.kind());
        assertEquals(LocalTime.of(15, 30), america.until());

        DailyInputs early = DailyFixtures.morning();
        markets = new ArrayList<>(early.markets());
        markets.set(2, DailyFixtures.ahead(markets.get(2), "24110", -0.86, early.now()));
        String morning = DailyFixtures.text(DailyFixtures.draft(DailyFixtures.withMarkets(early, markets)));
        says(morning, "Vor der Eröffnung liegt der DAX 0,9 % im Minus bei 24.110 Punkten.",
                "Auf den DAX: Die Vorgaben aus New York, Asien und dem Handel vor der Eröffnung sind schwach, ein Tag im Minus liegt nahe.");
    }

    @Test
    void theEveningComparesWithTheMorning() {
        DailyDraft evening = DailyFixtures.draft(DailyFixtures.evening(), DailyFixtures.draft(DailyFixtures.morning()).points(), List.of());
        String review = DailyText.plain(evening.part(DailySection.REVIEW).text());
        says(review, "US-Inflation: Gemeldet wurden 3,3 %, mehr als die erwarteten 3,1 %. Die Preise steigen schneller als erwartet.",
                "Erwartet war für den DAX ein Tag im Minus, und so kam es: Er hat 0,9 % verloren.",
                "Demo Industrie hat sich erholt und 1,3 % gewonnen.", "Zu den Zahlen von Demo Halbleiter steht noch kein Ergebnis im Kalender.",
                "Die Idee zu Demo Versand hat ihr Ziel bei 44,00 € erreicht.");
        assertEquals(List.of(WatchOutcome.State.CAME_TRUE, WatchOutcome.State.OPEN, WatchOutcome.State.CAME_DIFFERENTLY, WatchOutcome.State.CAME_TRUE),
                evening.outcomes().stream().map(WatchOutcome::state).toList());
        says(DailyFixtures.text(evening), "Die Werte in deinem Depot haben heute zusammen 0,8 % gewonnen, das sind 96,40 €.", "Morgen um 10 Uhr: ifo-Geschäftsklima. Beim letzten Mal waren es 88,4 Punkte.",
                "Worauf ich als Nächstes achten würde");
        // Without a morning report the evening still says what came out.
        says(DailyFixtures.text(DailyFixtures.draft(DailyFixtures.evening())), "US-Inflation, veröffentlicht um 14:30 Uhr: 3,3 %, mehr als die erwarteten 3,1 %. Die Preise steigen schneller als erwartet.");
    }

    @Test
    void theWeekLooksBackAndAhead() {
        DailyDraft week = DailyFixtures.draft(DailyFixtures.week(), List.of(), DailyFixtures.draft(DailyFixtures.evening(), DailyFixtures.draft(DailyFixtures.morning()).points(), List.of()).outcomes()
                .stream().filter(outcome -> outcome.state() != WatchOutcome.State.OPEN).toList());
        String text = DailyFixtures.text(week);
        says(text, "Der DAX hat in dieser Woche 1,7 % verloren", "Am Dienstag: US-Inflation: Gemeldet wurden 3,3 %", "Was aus der Woche wurde\nVon 3 Punkten, auf die wir geachtet haben: 2 sind eingetreten und 1 kam anders.",
                "Wegen der Zeitumstellung öffnet die Wall Street am Montag schon um 14:30 Uhr.", "Am Mittwoch nach Börsenschluss in New York legt Demo Halbleiter Quartalszahlen vor", "Worauf ich nächste Woche achten würde");
        silent(text, "gestern", "heute");
    }

    @Test
    void anEventWithoutAClearDirectionIsToldAsACase() {
        DailyDraft morning = DailyFixtures.draft(DailyFixtures.morning());
        List<String> world = morning.facts().stream().filter(fact -> fact.section() == DailySection.WORLD).map(fact -> DailyText.plain(fact.statement())).toList();
        assertTrue(world.contains("Dazu kommt „Zinspolitik der EZB“ mit 1 Meldung seit gestern Abend."), world.toString());
        assertTrue(world.contains("Wohin es geht, ist offen."), world.toString());
        // One headline as an example, where two minutes have room for it.
        assertTrue(world.contains("„USA drohen China mit neuen Zöllen auf Maschinen“, meldet Demo-Agentur."), world.toString());
        assertTrue(world.contains("Für den Fall „Zinsen sinken“ gilt: Für Banken aus dem Euroraum wäre das meist Gegenwind: Kredite werden schneller billiger als Einlagen."), world.toString());
        // A connection without a source is called a guess, and an English headline is left to the evidence.
        assertTrue(world.contains("Von deinen Werten hat Demo Autobau vermutlich Gegenwind: Autos werden in China teurer."), world.toString());
        assertTrue(world.stream().anyMatch(statement -> statement.contains("China says")), world.toString());
        silent(DailyFixtures.text(morning), "China says");
        // The reason was told for the own share already.
        assertTrue(world.stream().noneMatch(statement -> statement.startsWith("Für Maschinenbau")), world.toString());
    }

    @Test
    void aDateSaysHowFarThePriceUsuallyJumps() {
        says(DailyFixtures.text(DailyFixtures.draft(DailyFixtures.morning())), "Auf die Zahlen von Demo Halbleiter: Der Kurs springt danach meist um 6,2 %, nach oben oder nach unten.",
                "Auf „US-Inflation“ um 14:30 Uhr: Steigen die Preise schneller als erwartet, hält die Notenbank die Zinsen eher hoch.");
    }

    @Test
    void whatACompanyDoesWithItsSharesIsToldForTheOwnValuesOnly() {
        EventSubject own = EventSubject.company("DMI", "DE000DEMO018", "Demo Industrie AG");
        EventSubject other = EventSubject.company("DEMOX", "", "Demo Großkonzern Inc.");
        EventTiming today = EventTiming.on(DailyFixtures.TUESDAY, MarketPhase.UNKNOWN, MarketSession.BERLIN).withRawText("Aktiensplit 1:4");
        String text = DailyFixtures.text(DailyFixtures.draft(DailyFixtures.withDates(DailyFixtures.morning(), DailyFixtures.appointments(
                DailyFixtures.entry("s1", EventKind.STOCK_SPLIT, own, today, EventDetails.NONE), DailyFixtures.entry("s2", EventKind.STOCK_SPLIT, other, today, EventDetails.NONE),
                DailyFixtures.entry("l1", EventKind.LISTING, EventSubject.company("", "", "Demo Neuland AG"), today, EventDetails.NONE)))));
        says(text, "Heute wird die Aktie von Demo Industrie geteilt, der Kurs sinkt dabei im selben Verhältnis.");
        silent(text, "Demo Großkonzern", "Demo Neuland");
    }

    @Test
    void noReportIsLongerThanTwoMinutesOfReading() {
        for (DailyInputs in : List.of(DailyFixtures.morning(), DailyFixtures.beforeNewYork(), DailyFixtures.evening(), DailyFixtures.week())) {
            String text = DailyFixtures.draft(in).parts().stream().map(DailyPart::text).collect(Collectors.joining(" "));
            assertTrue(text.split("\\s+").length <= 300, in.kind() + ": " + text.split("\\s+").length);
        }
    }

    @Test
    void theUsersAmountsStayInTheProgram() {
        DailyDraft evening = DailyFixtures.draft(DailyFixtures.evening());
        assertTrue(evening.facts().stream().anyMatch(fact -> fact.statement().contains("96,40")));
        assertTrue(evening.shareable().stream().map(DailyFact::statement).noneMatch(statement -> statement.contains("96,40") || statement.contains("Depot")));
    }

    @Test
    void everySentenceNamesTheStatementsItRestsOn() {
        for (DailyInputs in : List.of(DailyFixtures.morning(), DailyFixtures.beforeNewYork(), DailyFixtures.evening(), DailyFixtures.week())) {
            DailyDraft draft = DailyFixtures.draft(in);
            List<String> ids = draft.facts().stream().map(DailyFact::id).toList();
            assertEquals(ids.size(), ids.stream().distinct().count());
            draft.parts().forEach(part -> part.sentences().forEach(sentence -> {
                assertFalse(sentence.facts().isEmpty(), sentence.text());
                assertTrue(ids.containsAll(sentence.facts()), sentence.text());
            }));
        }
    }

    @Test
    void withoutAnyDataTheReportSaysSoInsteadOfInventing() {
        for (DailyKind kind : DailyKind.values()) {
            DailyInputs empty = new DailyInputs(kind, DailyFixtures.at(DailyFixtures.TUESDAY, 12, 0), DailyFixtures.BERLIN, List.of(), List.of(), List.of(), null, null, List.of(), List.of(), List.of("Keine Verbindung."));
            DailyDraft draft = DailyFixtures.draft(empty);
            says(DailyFixtures.text(draft), "Auf deiner Watchlist und im Depot steht noch kein Wert");
            silent(DailyFixtures.text(draft), "%", "null", "NaN");
        }
    }

    @Test
    void everyPartHasAnAdvisorWhoExists() {
        List<String> staff = Advisor.staff().stream().map(Advisor::id).toList();
        for (DailySection section : DailySection.values()) assertTrue(staff.contains(section.advisor()), section.name());
    }
}
