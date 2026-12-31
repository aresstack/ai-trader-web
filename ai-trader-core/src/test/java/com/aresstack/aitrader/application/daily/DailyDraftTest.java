package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.world.WorldDates;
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
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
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
                "Vorsicht: Bis zum Knock-out fehlen nur noch 4,8 %.", "Neu bei den Ideen: Demo Versand mit einem Ziel bei 48,00 € und einem Stopp bei 40,00 €.");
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

    /** Whoever trades the index before the opening knows what New York and Asia did. */
    @Test
    void theOutlookNeverContradictsThePriceOfTheIndexItself() {
        DailyInputs early = DailyFixtures.morning();
        for (double percent : new double[] {0.15, 0.0, -0.1}) {
            List<DailyInputs.Market> markets = new ArrayList<>(early.markets());
            markets.set(2, DailyFixtures.ahead(markets.get(2), "24360", percent, early.now()));
            silent(DailyFixtures.text(DailyFixtures.draft(DailyFixtures.withMarkets(early, markets))), "Auf den DAX");
        }
    }

    @Test
    void theEveningComparesWithTheMorning() {
        DailyDraft evening = DailyFixtures.draft(DailyFixtures.evening(), DailyFixtures.draft(DailyFixtures.morning()).points(), List.of());
        String review = DailyText.plain(evening.part(DailySection.REVIEW).text());
        says(review, "US-Inflation: Gemeldet wurden 3,3 %, mehr als die erwarteten 3,1 %. Die Preise steigen schneller als erwartet.",
                "Erwartet war für den DAX ein Tag im Minus, und so kam es: Er hat 0,9 % verloren.",
                "Demo Industrie hat sich erholt und 1,3 % gewonnen.", "Zu den Zahlen von Demo Halbleiter steht noch kein Ergebnis im Kalender.",
                "Die Idee zu Demo Versand hat ihr Ziel bei 44,00 € erreicht, mit 8,2 % Gewinn.");
        assertEquals(List.of(WatchOutcome.State.CAME_TRUE, WatchOutcome.State.OPEN, WatchOutcome.State.CAME_DIFFERENTLY, WatchOutcome.State.CAME_TRUE),
                evening.outcomes().stream().map(WatchOutcome::state).toList());
        says(DailyFixtures.text(evening), "Die Werte in deinem Depot haben heute zusammen 0,8 % gewonnen, das sind 96,40 €.", "Morgen um 10 Uhr: ifo-Geschäftsklima. Beim letzten Mal waren es 88,4 Punkte.",
                "Worauf ich als Nächstes achten würde");
        // Without a morning report the evening still says what came out.
        says(DailyFixtures.text(DailyFixtures.draft(DailyFixtures.evening())), "US-Inflation, veröffentlicht um 14:30 Uhr: 3,3 %, mehr als die erwarteten 3,1 %. Die Preise steigen schneller als erwartet.");
    }

    @Test
    void whatAShareDidIsToldAsTheAnswerToItsResultsOnlyOnTheDayItAnsweredThem() {
        String earned = "Demo Halbleiter hat 3,20 $ je Aktie verdient, erwartet waren 3,10 $.";
        String answered = earned + " Die Aktie hat 3,4 % gewonnen.";
        LocalDate next = DailyFixtures.TUESDAY.plusDays(1);
        assertEquals(List.of(earned, answered), List.of(outcome(MarketPhase.AFTER_CLOSE, DailyFixtures.TUESDAY), outcome(MarketPhase.AFTER_CLOSE, next)));
        assertEquals(List.of(answered, earned), List.of(outcome(MarketPhase.BEFORE_OPEN, DailyFixtures.TUESDAY), outcome(MarketPhase.BEFORE_OPEN, next)));
    }

    /** What becomes of the results the morning pointed to when the share traded last on {@code session}. */
    private static String outcome(MarketPhase phase, LocalDate session) {
        WatchPoint point = DailyFixtures.draft(DailyFixtures.morning()).points().stream().filter(each -> each.kind() == WatchPoint.Kind.RESULTS).findFirst().orElseThrow();
        DailyInputs in = DailyFixtures.with(DailyFixtures.withDates(DailyFixtures.evening(), DailyFixtures.appointments(DailyFixtures.results(DailyFixtures.TUESDAY, phase, "3.20"))),
                List.of(DailyFixtures.traded(DailyFixtures.chips(), session)));
        return DailyText.plain(ReviewPart.outcome(in, point).text());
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
    void aWeekWithOneAnswerToEverythingSaysItInOneSentence() {
        List<WatchOutcome> came = DailyFixtures.draft(DailyFixtures.evening(), DailyFixtures.draft(DailyFixtures.morning()).points(), List.of()).outcomes().stream()
                .filter(outcome -> outcome.state() == WatchOutcome.State.CAME_TRUE).toList();
        assertEquals(2, came.size());
        says(DailyFixtures.text(DailyFixtures.draft(DailyFixtures.week(), List.of(), came)), "Beide Punkte, auf die wir geachtet haben, sind eingetreten.");
        List<WatchOutcome> more = new ArrayList<>(came);
        more.add(came.getFirst());
        says(DailyFixtures.text(DailyFixtures.draft(DailyFixtures.week(), List.of(), more)), "Alle 3 Punkte, auf die wir geachtet haben, sind eingetreten.");
        List<WatchOutcome> other = more.stream().map(outcome -> new WatchOutcome(outcome.point(), WatchOutcome.State.CAME_DIFFERENTLY, outcome.text())).toList();
        says(DailyFixtures.text(DailyFixtures.draft(DailyFixtures.week(), List.of(), other)), "Alle 3 Punkte, auf die wir geachtet haben, kamen anders.");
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

    /** What a source lists that knows the day and no figure: a summit from the list of politics, a release of the statistical office. */
    private static CalendarEntry bare(String id, EventKind kind, String country, LocalDate day, String title, String story) {
        return DailyFixtures.entry(id, kind, EventSubject.country(country), EventTiming.on(day, MarketPhase.UNKNOWN, MarketSession.BERLIN).withRawText(story), new EventDetails.Economic(title, null, null, null));
    }

    private static final String SUMMIT = "NATO-Gipfel zu den Verteidigungsausgaben";

    private static CalendarEntry summit(LocalDate day) {
        return bare("nato", EventKind.POLITICS, "Belgien", day, SUMMIT, "Die Staaten wollen 4 Prozent ihrer Wirtschaftsleistung zusagen. Mehr Geld hieße mehr Aufträge für Rüstungsfirmen.");
    }

    @Test
    void aDateOfPoliticsIsToldWithWhatItIsAbout() {
        DailyInputs in = DailyFixtures.withDates(DailyFixtures.morning(), DailyFixtures.appointments(summit(DailyFixtures.TUESDAY)));
        DailyDraft morning = DailyFixtures.draft(in);
        says(DailyFixtures.text(morning), "Heute: NATO-Gipfel zu den Verteidigungsausgaben.",
                "Auf „NATO-Gipfel zu den Verteidigungsausgaben“: Die Staaten wollen 4 Prozent ihrer Wirtschaftsleistung zusagen. Mehr Geld hieße mehr Aufträge für Rüstungsfirmen.");
        // A date nobody wrote anything about keeps the words of its topic.
        says(DailyFixtures.text(DailyFixtures.draft(DailyFixtures.withDates(in, DailyFixtures.appointments(bare("g20", EventKind.POLITICS, "USA", DailyFixtures.TUESDAY, "G20 Summit", ""))))),
                "Auf „G20-Gipfel“: Zölle, Gesetze und Wahlen ändern, wie viel Firmen verdienen.");
    }

    @Test
    void aMeetingOfACentralBankSaysWhatIsSpecialAboutItAndWhatItDoesToShares() {
        CalendarEntry meeting = bare("fed", EventKind.CENTRAL_BANK, "USA", DailyFixtures.TUESDAY, "Zinsentscheid der Fed", "Zuletzt hat die Fed im Dezember erhöht. Eine halbe Stunde später spricht ihr Chef vor der Presse.");
        DailyInputs in = DailyFixtures.morning();
        says(DailyFixtures.text(DailyFixtures.draft(DailyFixtures.withDates(in, DailyFixtures.appointments(meeting)))),
                "Heute: Zinsentscheid der Fed. Zuletzt hat die Fed im Dezember erhöht. Eine halbe Stunde später spricht ihr Chef vor der Presse.",
                "Auf „Zinsentscheid der Fed“: Der Leitzins bestimmt, was Kredite kosten und was sicheres Geld abwirft. Höhere Zinsen drücken oft auf Aktien, vor allem auf Technologiewerte, niedrigere helfen ihnen.");
        // Once a source names the rate, the figures say it shorter.
        EventDetails.Reading rate = new EventDetails.Reading(new BigDecimal("4.25"), "%", "");
        CalendarEntry figure = DailyFixtures.entry("rate", EventKind.ECONOMIC_RELEASE, EventSubject.country("USA"), EventTiming.on(DailyFixtures.TUESDAY, MarketPhase.UNKNOWN, MarketSession.BERLIN),
                new EventDetails.Economic("Fed Interest Rate Decision", rate, rate, null));
        String known = DailyFixtures.text(DailyFixtures.draft(DailyFixtures.withDates(in, DailyFixtures.appointments(meeting, figure))));
        says(known, "Heute: Zinsentscheid der Fed. Erwartet werden 4,25 %, beim letzten Mal waren es 4,25 %.");
        silent(known, "Zuletzt hat die Fed");
    }

    @Test
    void whatHasNoFigureIsNotLookedUpInTheEvening() {
        CalendarEntry orders = bare("orders", EventKind.ECONOMIC_RELEASE, "DE", DailyFixtures.TUESDAY, "Verbraucherpreisindex Februar", "");
        List<DailyInputs.Appointment> dates = DailyFixtures.appointments(summit(DailyFixtures.TUESDAY), orders);
        List<WatchPoint> named = DailyFixtures.draft(DailyFixtures.withDates(DailyFixtures.morning(), dates)).points().stream().filter(point -> point.kind() == WatchPoint.Kind.RELEASE).toList();
        assertEquals(2, named.size(), named.toString());
        DailyDraft evening = DailyFixtures.draft(DailyFixtures.withDates(DailyFixtures.evening(), dates), named, List.of());
        assertEquals(List.of(), evening.outcomes());
        silent(DailyFixtures.text(evening), "Im Kalender steht noch kein Ergebnis");
        // Neither does the week count them among what came true.
        DailyDraft week = DailyFixtures.draft(DailyFixtures.withDates(DailyFixtures.week(), dates), named, List.of());
        assertEquals(List.of(), week.outcomes());
        silent(DailyFixtures.text(week), "Punkten, auf die wir geachtet haben", "Im Kalender steht noch kein Ergebnis");

        // Where a figure was expected, its absence is worth a word.
        List<WatchPoint> expected = DailyFixtures.draft(DailyFixtures.withDates(DailyFixtures.morning(), DailyFixtures.appointments(DailyFixtures.prices(DailyFixtures.TUESDAY, null)))).points().stream()
                .filter(point -> point.kind() == WatchPoint.Kind.RELEASE).toList();
        says(DailyFixtures.text(DailyFixtures.draft(DailyFixtures.withDates(DailyFixtures.evening(), DailyFixtures.appointments(DailyFixtures.prices(DailyFixtures.TUESDAY, null))), expected, List.of())),
                "US-Inflation: Im Kalender steht noch kein Ergebnis.");
    }

    @Test
    void theEveningSaysWhereTheNewsAboutADateOfPoliticsPoint() {
        DailyInputs in = DailyFixtures.evening();
        List<DailyInputs.Affair> affairs = new ArrayList<>(in.world().affairs());
        affairs.set(1, new DailyInputs.Affair("ruestungsausgaben", "Rüstungsausgaben", 1, new DailyInputs.Occasion(SUMMIT, "Demo-Kanzlei", "https://example.org/gipfel"), "Ausgaben steigen", true,
                List.of(DailyFixtures.headline("n7", DailyFixtures.TUESDAY, 17, "Staaten einigen sich auf höhere Ausgaben", true, "Demo-Agentur")), List.of(), List.of()));
        DailyDraft evening = DailyFixtures.draft(DailyFixtures.withWorld(in, new DailyInputs.World(12, affairs)));
        says(DailyFixtures.text(evening), "Dazu kommt „Rüstungsausgaben“ mit 1 Meldung heute. Die Meldung deutet darauf hin: Ausgaben steigen. "
                + "Im Kalender stand dazu heute „NATO-Gipfel zu den Verteidigungsausgaben“. „Staaten einigen sich auf höhere Ausgaben“, meldet Demo-Agentur.");
        DailyFact date = evening.facts().stream().filter(fact -> fact.statement().startsWith("Im Kalender stand dazu")).findFirst().orElseThrow();
        assertEquals(List.of("Demo-Kanzlei", "https://example.org/gipfel"), List.of(date.source(), date.url()));
    }

    /** The data of another day with these dates, and with prices nobody looks at here. */
    private static DailyInputs reading(DailyKind kind, LocalDate day, int hour, CalendarEntry... dates) {
        return DailyFixtures.withDates(DailyFixtures.read(DailyFixtures.morning(), kind, DailyFixtures.at(day, hour, 0)), DailyFixtures.appointments(dates));
    }

    private static DailyDraft on(DailyKind kind, LocalDate day, int hour, CalendarEntry... dates) {
        return DailyFixtures.draft(reading(kind, day, hour, dates));
    }

    @Test
    void theEveningBeforeAHolidaySaysThatNothingOpens() {
        says(DailyFixtures.text(on(DailyKind.EVENING, LocalDate.of(2026, 12, 31), 22)), "Morgen bleiben die Börsen in Frankfurt und New York geschlossen: Neujahr.");
        // New York trades on Easter Monday, Frankfurt does not.
        says(DailyFixtures.text(on(DailyKind.EVENING, LocalDate.of(2027, 3, 25), 22)), "Morgen bleiben die Börsen in Frankfurt und New York geschlossen: Karfreitag.",
                "Am Montag bleibt die Börse in Frankfurt geschlossen: Ostermontag.");
    }

    @Test
    void onAHolidayTheMorningLooksAheadToTheNextDayOfTrading() {
        LocalDate newYear = LocalDate.of(2027, 1, 1), monday = LocalDate.of(2027, 1, 4);
        DailyReport holiday = DailyFixtures.report(reading(DailyKind.MORNING, newYear, 9, DailyFixtures.prices(monday, null)));
        String text = DailyText.plain(holiday.text());
        says(text, "Heute bleiben die Börsen in Frankfurt und New York geschlossen: Neujahr.", "Am Montag um 14:30 Uhr: US-Inflation.",
                "Worauf ich als Nächstes achten würde\n", "Auf „US-Inflation“ am Montag um 14:30 Uhr: ");
        silent(text, "Auf den DAX", "Worauf ich heute achten würde");
        // Whether a price holds is seen on Monday.
        assertEquals(Set.of(monday), holiday.watch().stream().map(WatchPoint::day).collect(Collectors.toSet()));
    }

    /** Elections are held on Sundays, and some figures come out while the exchanges rest. */
    @Test
    void whatHappensBetweenTwoDaysOfTradingIsToldBefore() {
        LocalDate sunday = LocalDate.of(2027, 4, 11);
        CalendarEntry election = bare("fr", EventKind.POLITICS, "Frankreich", sunday, "Präsidentschaftswahl in Frankreich", "Gewählt wird in zwei Runden. Der Ausgang bewegt französische Aktien und den Euro.");
        says(DailyFixtures.text(on(DailyKind.EVENING, sunday.minusDays(2), 22, election)), "Am Sonntag: Präsidentschaftswahl in Frankreich.",
                "Auf „Präsidentschaftswahl in Frankreich“ am Sonntag: Gewählt wird in zwei Runden. Der Ausgang bewegt französische Aktien und den Euro.");
        says(DailyFixtures.text(on(DailyKind.WEEK, sunday.minusDays(1), 10, election)), "Morgen: Präsidentschaftswahl in Frankreich.", "Auf „Präsidentschaftswahl in Frankreich“ morgen: Gewählt wird");
        // On Good Friday the exchanges rest, the American figures still come.
        LocalDate friday = LocalDate.of(2027, 3, 26);
        says(DailyFixtures.text(on(DailyKind.EVENING, friday.minusDays(1), 22, DailyFixtures.prices(friday, null))), "Morgen um 13:30 Uhr: US-Inflation.");
        // An evening without anything in between still speaks of the next day of trading.
        says(DailyFixtures.text(on(DailyKind.EVENING, sunday.minusDays(2), 22)), "Am Montag steht kein Termin im Kalender, der die Märkte bewegen dürfte.");
    }

    /** The evening before says of an election on a Sunday what it can move, and nothing of one that moves nothing. */
    @Test
    void anElectionThatHardlyMovesPricesIsLeftOut() {
        List<String> told = new ArrayList<>(), left = new ArrayList<>();
        for (WorldDates.Entry entry : WorldDates.bundled(Clock.systemUTC()).entries()) {
            if (!entry.dayKnown() || !entry.title().toLowerCase(Locale.ROOT).contains("wahl")) continue;
            LocalDate friday = entry.first().with(TemporalAdjusters.previous(DayOfWeek.FRIDAY));
            String text = DailyFixtures.text(on(DailyKind.EVENING, friday, 22, bare("w", entry.kind(), entry.country(), entry.first(), entry.title(), entry.meaning())));
            (text.contains(entry.title()) ? told : left).add(entry.title() + ": " + entry.meaning());
        }
        assertTrue(told.stream().anyMatch(each -> each.contains("Frankreich")) && told.stream().noneMatch(each -> each.contains("kaum")), told.toString());
        assertTrue(left.stream().anyMatch(each -> each.contains("Estland")), left.toString());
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
