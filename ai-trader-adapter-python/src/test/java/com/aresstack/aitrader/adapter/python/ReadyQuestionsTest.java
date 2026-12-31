package com.aresstack.aitrader.adapter.python;

import com.aresstack.aitrader.adapter.browser.BrowserChoice;
import com.aresstack.aitrader.application.python.PythonData;
import com.aresstack.aitrader.application.python.PythonFrame;
import com.aresstack.aitrader.application.python.PythonReport;
import com.aresstack.aitrader.application.python.ReadyQuestion;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

import static com.aresstack.aitrader.adapter.python.TestRoom.run;
import static com.aresstack.aitrader.adapter.python.TestRoom.text;
import static org.junit.jupiter.api.Assertions.*;

/** The questions that need no script of their own, each answered in the real room about invented shares. */
@EnabledIf("com.aresstack.aitrader.adapter.python.TestRoom#browser")
class ReadyQuestionsTest {
    private static final LocalDate TODAY = TestRoom.NOW.toLocalDate();
    /** What a sentence for a person never contains: a figure with a point, or what Python calls nothing. */
    private static final Pattern MACHINE = Pattern.compile("(?<![\\d.])\\d+\\.\\d+(?![\\d.])|\\b(nan|inf|None|NaT|Timestamp|np)\\b");
    private static BrowserPythonRoom room;

    @BeforeAll static void open() {
        room = new BrowserPythonRoom(() -> BrowserChoice.get().current(), ReadyQuestionsTest::data, TestRoom.limits(Duration.ofSeconds(60)));
    }

    @AfterAll static void close() {
        room.close();
    }

    private static PythonReport ask(ReadyQuestion question, String about) {
        return run(room, question.script(about, about));
    }

    private static String answer(ReadyQuestion question, String about) {
        PythonReport report = ask(question, about);
        assertEquals(PythonReport.End.OK, report.end(), report.error() + report.place());
        return text(report);
    }

    @ParameterizedTest @EnumSource(ReadyQuestion.class) void answersInSentencesBeforeItShowsAnything(ReadyQuestion question) {
        String about = question.about() == ReadyQuestion.About.LIST ? "Meine Werte" : "Muster AG";
        PythonReport report = ask(question, about);
        assertEquals(PythonReport.End.OK, report.end(), report.error() + report.place());
        assertInstanceOf(PythonReport.Text.class, report.parts().getFirst());
        String first = ((PythonReport.Text) report.parts().getFirst()).text().strip().split("\n\n")[0];
        assertTrue(first.contains(about) && first.endsWith(".") && first.length() <= 420, first);
        assertFalse(MACHINE.matcher(text(report)).find(), text(report));
        assertTrue(report.parts().stream().anyMatch(PythonReport.Picture.class::isInstance), "a chart belongs to every answer");
        for (PythonReport.Part part : report.parts()) {
            if (part instanceof PythonReport.Table table) {
                assertFalse(table.title().isEmpty());
                assertTrue(table.rows().size() > 0, table.title());
                for (int column = 0; column < table.columns().size(); column++) {
                    int at = column;
                    assertTrue(table.rows().stream().anyMatch(row -> row.get(at) != null), "nothing in " + table.columns().get(column).name() + " of " + table.title());
                }
            }
        }
    }

    @ParameterizedTest @EnumSource(value = ReadyQuestion.class, names = {"EARNINGS", "TOGETHER"}, mode = EnumSource.Mode.EXCLUDE)
    void aShareThatIsTradedSinceAFewWeeksSaysNothingYet(ReadyQuestion question) {
        PythonReport report = ask(question, "Neuling AG");
        assertEquals(PythonReport.End.ERROR, report.end(), text(report));
        assertEquals("Von Neuling AG gibt es erst 40 Handelstage. Das reicht für diese Frage nicht.", report.error());
        assertEquals(List.of(), report.place(), "a line of the script would help nobody");
    }

    /** A bond-like share: no question may take a quiet price for an error or for a crash. */
    @Test void aQuietShareIsMeasuredByItsOwnMoves() {
        String slump = answer(ReadyQuestion.SLUMP, "Ruhig AG");
        assertTrue(slump.contains("Für einen Tag mit mehr als 5 % Minus gibt es in dieser Zeit kein Beispiel. Deshalb zählen hier schon Tage mit mehr als "), slump);
        assertFalse(slump.contains("mehr als 5 % Minus stand"), slump);
        String setbacks = answer(ReadyQuestion.SETBACKS, "Ruhig AG");
        assertTrue(Pattern.compile("um mindestens [2-8] %").matcher(setbacks).find(), setbacks);
        PythonReport still = ask(ReadyQuestion.SLUMP, "Starr AG");
        assertEquals("Starr AG ist in dieser Zeit fast nie an einem Tag um mehr als 1 % gefallen. Daraus lässt sich nichts ablesen.", still.error());
        for (ReadyQuestion question : List.of(ReadyQuestion.MOVES, ReadyQuestion.VOLATILITY)) {
            assertEquals("Der Kurs von Fest AG hat sich in dieser Zeit so gut wie nicht bewegt.", ask(question, "Fest AG").error());
        }
    }

    @Test void aShareThatFallsRightNowIsToldSo() {
        String text = answer(ReadyQuestion.SETBACKS, "Sturz AG");
        assertTrue(Pattern.compile("Zurzeit läuft so ein Rückgang: Seit dem [\\d.]+ ging es bis zu \\d+ % abwärts, jetzt sind es \\d+ %\\.").matcher(text).find(), text);
        text = answer(ReadyQuestion.VOLATILITY, "Sturz AG");
        assertTrue(text.startsWith("Sturz AG schwankt zurzeit viel stärker als üblich"), text);
        text = answer(ReadyQuestion.MOVES, "Sturz AG");
        assertTrue(text.contains("-mal so stark wie im Schnitt dieser Jahre. Die Spannen können also weiter ausfallen"), text);
        text = answer(ReadyQuestion.MARKET, "Sturz AG");
        assertTrue(text.startsWith("Dass Sturz AG im letzten Monat um ") && text.contains("kam vor allem von der Aktie selbst"), text);
    }

    /** Bad days come in clusters. Only the first one counts as a case, yet the last one was the last. */
    @Test void theDaysOfACrashAreOneCase() {
        String text = answer(ReadyQuestion.SLUMP, "Sturz AG");
        String yesterday = DateTimeFormatter.ofPattern("dd.MM.yyyy").format(sessions(2).getFirst());
        assertTrue(text.contains("Zuletzt gab es so einen Tag am " + yesterday + " mit -6,0 %. Seitdem ging es 2,0 % aufwärts."), text);
        List<String> counted = found("in \\d+ von (\\d+) Fällen höher.*?(?s:.*)aus (\\d+) Tagen werden so (\\d+) Fälle\\. Beim letzten sind die 20 Handelstage noch nicht vorbei\\.", text);
        int known = Integer.parseInt(counted.get(0)), days = Integer.parseInt(counted.get(1)), cases = Integer.parseInt(counted.get(2));
        assertTrue(cases == known + 1 && days == cases + 6, counted + ": seven days of the crash are one case, and nobody knows yet how it ends");
    }

    /** Ways of known turning points: how deep it went, and what is said about today, can be counted by hand. */
    @Test void aSetbackIsHeldAgainstTheEarlierOnes() {
        String text = answer(ReadyQuestion.SETBACKS, "Zacken AG");
        assertTrue(text.startsWith("Fällt Zacken AG um mindestens 12 %, ist üblicherweise nach 14 % Schluss. Vier von fünf Rückgängen endeten, bevor 14 % verloren waren."), text);
        assertTrue(text.contains("Bis zum Tief dauerte es üblicherweise 8 Wochen."), text);
        assertTrue(text.contains("Seit dem " + DateTimeFormatter.ofPattern("dd.MM.yyyy").format(sessions(41).getFirst()) + " ging es 15 % abwärts, und tiefer als jetzt stand der Kurs seitdem nicht. "
                + "Von 10 früheren ging nur einer noch tiefer, bis 32 %.\n\nGezählt sind 10 Rückgänge "), text);
        text = answer(ReadyQuestion.SETBACKS, "Treppe AG");
        String top = DateTimeFormatter.ofPattern("dd.MM.yyyy").format(sessions(40 * 22 + 1).getFirst());
        assertTrue(text.contains("Zurzeit läuft kein solcher Rückgang. Gegenüber dem höchsten Stand dieser Jahre vom " + top + " liegt der Kurs 73 % tiefer.\n\n"), text);
        assertTrue(text.contains("Das alte Hoch hat der Kurs nach mehr als der Hälfte der Fälle bis heute nicht wieder erreicht."), text);
    }

    @Test void theShareIsComparedWithItsOwnIndex() {
        assertTrue(answer(ReadyQuestion.MARKET, "Muster AG").contains("Bewegt sich der MDAX in einer Woche um 1 %"));
        assertTrue(answer(ReadyQuestion.MARKET, "American Inc").contains("der S&P 500"), "without an index the currency decides");
    }

    @Test void withoutHourlyPricesTheDaysAreEnough() {
        String text = answer(ReadyQuestion.HOURS, "American Inc");
        assertTrue(text.startsWith("Kurse für jede Stunde gibt es hier gerade nicht, nur die der Tage.\n\nUnter den Wochentagen ist der "), text);
    }

    @Test void reportsWithoutFiguresStillTellTheReaction() {
        PythonReport report = ask(ReadyQuestion.EARNINGS, "American Inc");
        assertEquals(PythonReport.End.OK, report.end(), report.error() + report.place());
        assertEquals(List.of("day", "move", "5 Tage danach %", "20 Tage danach %"), TestRoom.table(report).columns().stream().map(PythonReport.Column::name).toList());
        assertFalse(text(report).contains("Die nächsten Zahlen"), text(report));
        report = ask(ReadyQuestion.EARNINGS, "Neuling AG");
        assertEquals("Zu Neuling AG sind keine früheren Quartalsberichte bekannt.", report.error());
    }

    @Test void whatHasNoPricesIsNamedBelowTheComparison() {
        PythonReport report = ask(ReadyQuestion.TOGETHER, "Meine Werte");
        String text = text(report);
        assertTrue(text.startsWith("Die 4 Werte aus „Meine Werte“ laufen "), text);
        assertEquals(new PythonReport.Text("Ohne Unbekannt AG: Zu „Unbekannt AG“ gibt es keinen Wert.\n"), report.parts().getLast());
        // Two of them follow the same market closely.
        assertTrue(text.contains("Am ähnlichsten laufen MDAX und Muster AG") || text.contains("Am ähnlichsten laufen Muster AG und MDAX"), text);
        report = ask(ReadyQuestion.TOGETHER, "Zwei neue");
        assertEquals("In „Zwei neue“ stehen keine zwei Werte mit Kursen aus einem halben Jahr.", report.error());
    }

    /** An index counts in points, whole ones when they are thousands, and is spoken of with its article. */
    @Test void anIndexIsNotMeasuredInMoney() {
        PythonReport report = ask(ReadyQuestion.MOVES, "MDAX");
        String text = text(report), points = "\\d{2,3}\\.\\d{3}";
        assertTrue(Pattern.compile("^Nach einem Monat stand der MDAX in .*? Vom Kurs jetzt \\(" + points + " Punkte\\) aus sind das " + points + " bis " + points + " Punkte\\.").matcher(text).find(), text);
        assertTrue(TestRoom.table(report).columns().stream().map(PythonReport.Column::name).toList().containsAll(List.of("Punkte von", "Punkte bis")));
        assertTrue(answer(ReadyQuestion.SETBACKS, "MDAX").startsWith("Fällt der MDAX um mindestens "));
        assertTrue(answer(ReadyQuestion.SLUMP, "MDAX").contains(" Minus stand der MDAX in "));
        assertTrue(answer(ReadyQuestion.VOLATILITY, "MDAX").startsWith("Der MDAX schwankt zurzeit "));
        assertTrue(answer(ReadyQuestion.HOURS, "MDAX").startsWith("Am meisten bewegt sich der MDAX in der Stunde ab 09:00 Uhr"));
        text = answer(ReadyQuestion.PRODUCT, "MDAX");
        assertTrue(Pattern.compile("Dafür muss der MDAX bis dahin mindestens um 6,0 % steigen, auf " + points + " Punkte\\.").matcher(text).find(), text);
        assertTrue(text.contains("Mit einem ETF auf den MDAX hätte es sich in "), text);
        assertFalse(text.contains("Umgerechnet"), text);
    }

    /** What happens to an exchange rate happens in its last decimals, and hardly ever by a tenth. */
    @Test void anExchangeRateKeepsItsDecimals() {
        PythonReport report = ask(ReadyQuestion.MOVES, "EUR/USD");
        String text = text(report);
        assertTrue(Pattern.compile("Vom Kurs jetzt \\([01],\\d{4} USD\\) aus sind das [01],\\d{4} bis [01],\\d{4} USD\\.").matcher(text).find(), text);
        assertTrue(text.contains(" stand der Kurs nie mindestens 10 % höher und ") && !text.contains(" in 0 "), text);
        List<PythonReport.Column> columns = TestRoom.table(report).columns();
        assertEquals(List.of(0, 2, 2, 2, 4, 4), columns.stream().map(PythonReport.Column::digits).toList(), columns.toString());
    }

    // ── Warrants and certificates ──────────────────────────────

    private static List<String> found(String pattern, String text) {
        Matcher found = Pattern.compile(pattern).matcher(text);
        assertTrue(found.find(), pattern + " in " + text);
        return IntStream.rangeClosed(1, found.groupCount()).mapToObj(found::group).toList();
    }

    @Test void aWarrantIsHeldToItsLastDayAndAnEndlessOneForAMonth() {
        PythonReport report = ask(ReadyQuestion.PRODUCT, "Muster Put");
        String text = text(report);
        String day = DateTimeFormatter.ofPattern("dd.MM.yyyy").format(TODAY.plusDays(120));
        assertTrue(text.contains("hätte sich dieser Put auf Muster AG gelohnt, jetzt gekauft und bis zum letzten Tag, dem " + day + ", gehalten."), text);
        // It costs 6 % of the share and pays the way down from there.
        assertTrue(text.contains("Dafür muss Muster AG bis dahin mindestens um 6,0 % fallen, auf "), text);
        assertFalse(text.contains("Mit Muster AG selbst"), "whoever wants falling prices has nothing from the share");
        PythonReport.Table table = TestRoom.table(report);
        assertEquals(List.of("nach einer Woche", "nach zwei Wochen", "nach einem Monat", "nach drei Monaten", "am letzten Tag"), table.rows().stream().map(List::getFirst).toList());
        // Held for months some of them are worth nothing in the end, after a week none is.
        assertTrue(number(table, "Totalverlust von 100", 0) == 0 && number(table, "Totalverlust von 100", 4) > 20, table.rows().toString());

        assertTrue(answer(ReadyQuestion.PRODUCT, "Muster Turbo").contains("gelohnt, jetzt gekauft und nach einem Monat verkauft."));
    }

    /** The share rose over these years. A put looks worse for it than it would without, a call better. */
    @Test void theTrendOfTheYearsIsTold() {
        List<String> put = found("Ohne diesen Trend wären es (\\d+) statt (\\d+) von 100 gewesen", answer(ReadyQuestion.PRODUCT, "Muster Put"));
        assertTrue(Integer.parseInt(put.get(0)) > Integer.parseInt(put.get(1)), put.toString());
        List<String> call = found("Ohne diesen Trend wären es (\\d+) statt (\\d+) von 100 gewesen", answer(ReadyQuestion.PRODUCT, "Muster AG"));
        assertTrue(Integer.parseInt(call.get(0)) < Integer.parseInt(call.get(1)), call.toString());
    }

    /** What only repeats its share, by its price or by the moves of every day, cannot do better or worse than the share. */
    @ParameterizedTest @ValueSource(strings = {"Muster Index", "Muster Faktor 1"}) void whatFollowsTheShareOneToOneDoesAsWellAsTheShare(String product) {
        String text = answer(ReadyQuestion.PRODUCT, product);
        List<String> certificate = found("^In (\\d+) von 100 .*? Im Schnitt wäre es (.*?) gewesen", text);
        assertEquals(certificate, found("Mit Muster AG selbst hätte es sich in (\\d+) von 100 gelohnt, im Schnitt wäre es (.*?) gewesen", text), text);
    }

    /** Every order costs something, the payout on the last day does not. */
    @Test void theFeesAreTakenOff() {
        PythonReport report = ask(ReadyQuestion.PRODUCT, "Muster teuer");
        String text = text(report);
        PythonReport.Table table = TestRoom.table(report);
        assertEquals(risen(30, 1.03), number(table, "gelohnt von 100", 2), 0.5001, "10 euros for buying and 20 for selling have to come in first");
        assertEquals(risen(120, 1.01), number(table, "gelohnt von 100", 4), 0.5001);
        assertEquals(risen(120, 1.02), Integer.parseInt(found("Mit Muster AG selbst hätte es sich in (\\d+) von 100 gelohnt", text).getFirst()), 0.5001, "the share is bought and sold for 10 each");
        assertTrue(text.contains("Dafür muss Muster AG bis dahin mindestens um 1,0 % steigen, auf "), text);
        assertTrue(text.contains("Gebühren sind abgezogen, bei 1000 € Einsatz 10,00 € für den Kauf und 20,00 € für den Verkauf, die Auszahlung am letzten Tag ist frei."), text);

        assertTrue(answer(ReadyQuestion.PRODUCT, "Muster Put").contains("Gebühren sind nicht abgezogen."));
        assertTrue(answer(ReadyQuestion.PRODUCT, "Muster Turbo").contains("Gebühren fallen bei 2000 € Einsatz nicht an."));
        assertTrue(answer(ReadyQuestion.PRODUCT, "Muster Faktor 1").contains("Gebühren sind abgezogen, bei 2000 € Einsatz angenommene 10,00 € für den Kauf und 10,00 € für den Verkauf."));
        String capped = answer(ReadyQuestion.PRODUCT, "Muster am Deckel");
        assertTrue(capped.startsWith("In 0 von 100 "), capped);
        assertTrue(capped.contains("Selbst im besten Fall zahlt die Bank am letzten Tag weniger aus, als der Kauf mit Gebühr kostet."), capped);
    }

    /** In how many of 100 periods this long the share rose to more than this multiple of its price. */
    private static double risen(int days, double times) {
        List<Double> close = numbers(prices("Muster AG", 3650), "close");
        int period = sessions(days, close.size()), periods = close.size() - period;
        return 100.0 * IntStream.range(0, periods).filter(start -> close.get(start + period) > close.get(start) * times).count() / periods;
    }

    /** So many trading days a number of calendar days is on average. */
    private static int sessions(int days, int count) {
        List<?> time = prices("Muster AG", 3650).columns().get("time");
        return (int) Math.round((double) days * (count - 1) / ChronoUnit.DAYS.between((LocalDate) time.getFirst(), (LocalDate) time.getLast()));
    }

    /** Counted here once more, day by day. */
    @Test void aKnockOutCountsWhetherItWasTouchedOnTheWay() {
        PythonFrame prices = prices("Muster AG", 3650);
        List<Double> close = numbers(prices, "close"), low = numbers(prices, "low");
        int days = sessions(30, close.size());
        int touched = 0, better = 0, periods = close.size() - days;
        for (int start = 0; start < periods; start++) {
            boolean out = false;
            for (int day = start + 1; day <= start + days; day++) out |= low.get(day) <= close.get(start) * 0.95;
            if (out) touched++;
            else if (close.get(start + days) > close.get(start)) better++;
        }
        PythonReport report = ask(ReadyQuestion.PRODUCT, "Muster Turbo");
        PythonReport.Table table = TestRoom.table(report);
        assertEquals("nach einem Monat", table.rows().get(2).getFirst());
        assertEquals(100.0 * touched / periods, number(table, "ausgeknockt von 100", 2), 0.5001);
        assertEquals(100.0 * better / periods, number(table, "gelohnt von 100", 2), 0.5001, "without a spread and a time value it pays as soon as the share stands higher");
        assertTrue(text(report).contains("Der Knock-out kommt, sobald Muster AG "), text(report));
        assertTrue(text(report).contains(" berührt, das sind 5,0 % weniger als jetzt."), text(report));
    }

    /** Of some knock-outs something is left, and the fees may eat up what was never knocked out. */
    @Test void aKnockOutIsNoMatterOfWhatIsLeft() {
        double touched = number(TestRoom.table(ask(ReadyQuestion.PRODUCT, "Muster Turbo")), "ausgeknockt von 100", 2);
        for (String product : List.of("Muster Mini", "Muster Mini teuer")) {
            PythonReport report = ask(ReadyQuestion.PRODUCT, product);
            assertEquals(touched, number(TestRoom.table(report), "ausgeknockt von 100", 2), "the barrier is the same");
            assertEquals(touched, Integer.parseInt(found("in (\\d+) von 100 ein Knock-out", text(report)).getFirst()), text(report));
        }
    }

    /** The table ends at three times the price. What pays only beyond it can still pay. */
    @Test void aWarrantFarAwayPaysBeyondTheTable() {
        String call = answer(ReadyQuestion.PRODUCT, "Muster weit weg");
        assertTrue(call.startsWith("In 0 von 100 "), call);
        assertTrue(call.contains("Dafür müsste Muster AG bis dahin um mehr als 200 % steigen, auf über "), call);
        String put = answer(ReadyQuestion.PRODUCT, "Muster Put weit weg");
        assertTrue(put.contains("Dafür müsste Muster AG bis dahin um mehr als 80 % fallen, auf unter "), put);
        assertFalse((call + put).contains("Selbst im besten Fall"), call + put);
    }

    /** Whatever multiplies within a year is not cut off where the table ends: a certificate that is its share stays its share. */
    @Test void aShareThatMultipliesIsFollowedBeyondTheTable() {
        String text = answer(ReadyQuestion.PRODUCT, "Rakete AG");
        assertEquals(found("^In (\\d+) von 100 .*? Im Schnitt wäre es (.*?) gewesen", text),
                found("Mit Rakete AG selbst hätte es sich in (\\d+) von 100 gelohnt, im Schnitt wäre es (.*?) gewesen", text), text);
    }

    @Test void aCertificateLosesItsBonusAtTheBarrier() {
        String text = answer(ReadyQuestion.PRODUCT, "Muster Bonus");
        assertTrue(text.contains("hätte sich dieses Bonus-Zertifikat auf Muster AG gelohnt"), text);
        assertTrue(Pattern.compile("In \\d+ von 100 hätte Muster AG vorher die Barriere bei [\\d,]+ EUR berührt, damit wäre der Bonus verloren").matcher(text).find(), text);
    }

    @Test void whatDoesNotFitTheQuestionIsToldSo() {
        assertEquals("Ein Express-Zertifikat kann an mehreren Tagen vorzeitig enden. Dafür passt diese Rechnung nicht.", ask(ReadyQuestion.PRODUCT, "Muster Express").error());
        assertEquals("Call auf Muster AG läuft heute aus.", ask(ReadyQuestion.PRODUCT, "Muster am Ende").error());
        assertEquals("American Inc ist kein Optionsschein, kein Knock-out und kein Zertifikat.", ask(ReadyQuestion.PRODUCT, "American Inc").error());
    }

    private static double number(PythonReport.Table table, String column, int row) {
        int at = table.columns().stream().map(PythonReport.Column::name).toList().indexOf(column);
        assertTrue(at >= 0, column + " in " + table.columns());
        return ((Number) table.rows().get(row).get(at)).doubleValue();
    }

    private static List<Double> numbers(PythonFrame frame, String column) {
        return frame.columns().get(column).stream().map(value -> ((Number) value).doubleValue()).toList();
    }

    // ── The invented market ────────────────────────────────────

    /** A share: how far it moves in a day, how much of the market is in it, how long it has been traded. */
    private record Share(String currency, String index, double start, double move, double beta, int sessions) {
    }

    private static final Map<String, Share> SHARES = Map.ofEntries(
            Map.entry("MDAX", new Share("", "", 25_000, 0, 1, 2600)),
            Map.entry("S&P 500", new Share("", "", 6_000, 0, 1, 2600)),
            Map.entry("Muster AG", new Share("EUR", "MDAX", 80, 0.009, 1.3, 2600)),
            Map.entry("American Inc", new Share("USD", "", 200, 0.012, 0.8, 2600)),
            Map.entry("Ruhig AG", new Share("EUR", "MDAX", 50, 0.005, 0.1, 2600)),
            Map.entry("Starr AG", new Share("EUR", "MDAX", 50, 0.001, 0, 2600)),
            Map.entry("Fest AG", new Share("EUR", "MDAX", 50, 0, 0, 2600)),
            Map.entry("Sturz AG", new Share("EUR", "MDAX", 40, 0.012, 1, 2600)),
            Map.entry("EUR/USD", new Share("USD", "", 1.06, 0.003, 0, 2600)),
            Map.entry("Zacken AG", new Share("EUR", "MDAX", 100, 0, 0, 2600)),
            Map.entry("Treppe AG", new Share("EUR", "MDAX", 200, 0, 0, 2600)),
            Map.entry("Rakete AG", new Share("EUR", "MDAX", 20, 0, 0, 2600)),
            Map.entry("Neuling AG", new Share("EUR", "MDAX", 20, 0.02, 1, 40)));

    /** Where the price turned, every 40 sessions; the last one is today's. */
    private static final Map<String, List<Integer>> WAYS = Map.of(
            "Zacken AG", List.of(100, 87, 110, 95, 120, 104, 130, 112, 140, 121, 150, 130, 160, 138, 170, 147, 180, 156, 190, 130, 200, 170),
            "Treppe AG", List.of(200, 170, 185, 150, 165, 130, 145, 115, 130, 100, 112, 88, 99, 78, 88, 68, 77, 60, 68, 52, 60, 47, 54),
            "Rakete AG", List.of(20, 18, 22, 30, 55, 90, 120, 130, 125, 140, 150, 145, 155, 150, 160));

    private static PythonFrame data(String source, Map<String, Object> question) {
        String name = String.valueOf(question.get("name"));
        return switch (source) {
            case "prices" -> question.get("period").equals("1h") ? hours(name) : prices(name, ((Number) question.get("days")).intValue());
            case "closes" -> closes(question);
            case "earnings" -> earnings(name);
            case "members" -> members(String.valueOf(question.get("index")));
            case "product" -> product(name, (List<?>) question.get("days"), Boolean.TRUE.equals(question.get("touched")));
            default -> throw new PythonData.Missing("Dazu hat das Programm keine Daten.");
        };
    }

    /** What one piece brings at a price of the share, both as a multiple of the share's price now. */
    private interface Payout {
        double worth(double share, double timeLeft, boolean touched);
    }

    /**
     * @param days    until its last day; null without one
     * @param barrier as a multiple of the share's price now; null where there is none
     */
    private record Product(String kind, boolean rises, Integer days, Double barrier, Double factor, Payout payout) {
    }

    private static final Map<String, Product> PRODUCTS = Map.ofEntries(
            Map.entry("Muster Put", new Product("Put", false, 120, null, null, (share, left, touched) -> Math.max(0, 1 - share) + 0.06 * left)),
            Map.entry("Muster Turbo", new Product("Turbo Long", true, null, 0.95, null, (share, left, touched) -> touched || share <= 0.95 ? 0 : share - 0.95)),
            Map.entry("Muster Index", new Product("Index-Zertifikat", true, null, null, null, (share, left, touched) -> share)),
            Map.entry("Muster teuer", new Product("Index-Zertifikat", true, 120, null, null, (share, left, touched) -> share)),
            Map.entry("Muster am Deckel", new Product("Discount-Zertifikat", true, 120, null, null, (share, left, touched) -> Math.min(share, 0.9) - 0.005 * left)),
            Map.entry("Muster Faktor 1", new Product("Faktor Long", true, null, null, 1.0, (share, left, touched) -> share)),
            Map.entry("Muster Bonus", new Product("Bonus-Zertifikat", true, 300, 0.8, null, (share, left, touched) -> touched || share <= 0.8 ? share : Math.max(share, 1.1 - 0.1 * left))),
            Map.entry("Muster Express", new Product("Express-Zertifikat", true, 300, null, null, (share, left, touched) -> share)),
            Map.entry("Muster am Ende", new Product("Call", true, 0, null, null, (share, left, touched) -> share)),
            Map.entry("Muster weit weg", new Product("Call", true, 120, null, null, (share, left, touched) -> Math.max(0, share - 3.5) + 0.02 * left)),
            Map.entry("Muster Put weit weg", new Product("Put", false, 120, null, null, (share, left, touched) -> Math.max(0, 0.15 - share) + 0.02 * left)),
            Map.entry("Muster Mini", new Product("Turbo Long", true, null, 0.95, null, (share, left, touched) -> touched || share <= 0.95 ? 0.03 : share - 0.9)),
            Map.entry("Muster Mini teuer", new Product("Turbo Long", true, null, 0.95, null, (share, left, touched) -> touched || share <= 0.95 ? 0.03 : share - 0.9)),
            Map.entry("Rakete AG", new Product("Index-Zertifikat", true, 365, null, null, (share, left, touched) -> share)));

    /** The stake and what an order of this size costs: buying, selling, an order of the share. The others are asked without. */
    private static final Map<String, List<Double>> FEES = Map.of("Muster teuer", List.of(1000.0, 10.0, 20.0, 10.0), "Muster am Deckel", List.of(1000.0, 10.0, 10.0, 10.0),
            "Muster Turbo", List.of(2000.0, 0.0, 0.0, 10.0), "Muster Faktor 1", List.of(2000.0, 10.0, 10.0, 10.0), "Muster Mini teuer", List.of(20.0, 0.0, 12.0, 0.0));

    /** Whoever asks for a share gets a call on it, but for the American one. */
    private static PythonFrame product(String name, List<?> days, boolean touched) {
        if (name.equals("American Inc")) throw new PythonData.Missing("American Inc ist kein Optionsschein, kein Knock-out und kein Zertifikat.");
        Product product = PRODUCTS.getOrDefault(name, new Product("Call", true, 120, null, null, (share, left, out) -> Math.max(0, share - 1) + 0.06 * left));
        String underlying = SHARES.containsKey(name) ? name : "Muster AG";
        double now = closing(underlying).values().stream().reduce((first, second) -> second).orElseThrow();
        TreeSet<Double> prices = new TreeSet<>();
        for (int step = 0; step <= 280; step++) prices.add(0.2 + step * 0.01);
        if (product.barrier() != null) prices.addAll(List.of(product.barrier(), product.barrier() + 1e-9));
        Map<String, List<?>> columns = columns("underlying", prices.stream().map(price -> price * now).toList());
        TreeSet<Integer> columnsOf = new TreeSet<>();
        for (Object day : days) columnsOf.add(Math.min(((Number) day).intValue(), product.days() == null ? 9999 : product.days()));
        for (int day : columnsOf) {
            double left = product.days() == null ? 1 : product.days() == 0 ? 0 : 1 - day / (double) product.days();
            columns.put(String.valueOf(day), prices.stream().map(price -> product.payout().worth(price, left, touched)).toList());
        }
        double price = product.payout().worth(1, 1, false);
        Map<String, Object> about = new LinkedHashMap<>();
        about.put("name", product.kind() + " auf " + underlying);
        about.put("kind", product.kind());
        about.put("rises", product.rises());
        about.put("underlying", underlying);
        about.put("underlying_name", underlying);
        about.put("price", now);
        about.put("price_currency", share(underlying).currency());
        about.put("currency", "EUR");
        about.put("bid", price);
        about.put("ask", price);
        about.put("barrier", product.barrier() == null ? null : product.barrier() * now);
        about.put("watched", product.barrier() != null);
        about.put("factor", product.factor());
        about.put("last_day", product.days() == null ? "" : TODAY.plusDays(product.days()).toString());
        about.put("days", product.days());
        List<Double> fees = FEES.getOrDefault(name, Arrays.asList(null, null, null, null));
        for (int one = 0; one < 4; one++) about.put(List.of("stake", "fee_buy", "fee_sell", "fee_share").get(one), fees.get(one));
        about.put("fees_assumed", name.equals("Muster Faktor 1"));
        return new PythonFrame(columns, about, product.kind());
    }

    private static PythonFrame members(String list) {
        List<String> names = list.equals("Zwei neue") ? List.of("Neuling AG", "Unbekannt AG") : List.of("Muster AG", "MDAX", "Unbekannt AG", "Ruhig AG", "American Inc");
        return new PythonFrame(columns("name", names, "isin", names), Map.of(), "");
    }

    private static Share share(String name) {
        Share share = SHARES.get(name);
        if (share == null) throw new PythonData.Missing("Zu „" + name + "“ gibt es keinen Wert.");
        return share;
    }

    private static List<LocalDate> sessions(int count) {
        List<LocalDate> sessions = new ArrayList<>();
        for (LocalDate day = TODAY; sessions.size() < count; day = day.minusDays(1)) {
            if (day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY) sessions.add(day);
        }
        Collections.reverse(sessions);
        return sessions;
    }

    /** Closing prices by day, the same on every call: the market's moves, its own on top and now and then a bad day. */
    private static Map<LocalDate, Double> closing(String name) {
        Share share = share(name);
        Random market = new Random(7), own = new Random(name.hashCode());
        Map<LocalDate, Double> closing = new LinkedHashMap<>();
        double price = share.start();
        List<LocalDate> all = sessions(2600);
        List<Integer> way = WAYS.get(name);
        if (way != null) {
            all = sessions((way.size() - 1) * 40 + 1);
            for (int at = 0; at < all.size(); at++) {
                int from = way.get(at / 40), to = way.get(Math.min(at / 40 + 1, way.size() - 1));
                closing.put(all.get(at), from + (to - from) * (at % 40) / 40.0);
            }
            return closing;
        }
        for (int at = 0; at < all.size(); at++) {
            double gain = share.beta() * (0.0003 + 0.009 * market.nextGaussian()) + share.move() * own.nextGaussian();
            if (share.move() > 0.005 && at % 190 == 100) gain = -0.07;
            if (name.equals("Sturz AG") && at >= all.size() - 15) gain = at % 2 == 0 ? -0.06 : 0.02;
            price *= 1 + gain;
            if (at >= all.size() - share.sessions()) closing.put(all.get(at), price);
        }
        return closing;
    }

    private static PythonFrame prices(String name, int days) {
        List<Object> time = new ArrayList<>(), open = new ArrayList<>(), high = new ArrayList<>(), low = new ArrayList<>(), close = new ArrayList<>(), volume = new ArrayList<>();
        Random span = new Random(11);
        double before = share(name).start();
        for (Map.Entry<LocalDate, Double> day : closing(name).entrySet()) {
            double price = day.getValue(), wide = 1 + Math.abs(span.nextGaussian()) * 0.004 + 0.001;
            if (!day.getKey().isBefore(TODAY.minusDays(days))) {
                time.add(day.getKey());
                open.add(before);
                close.add(price);
                high.add(Math.max(before, price) * wide);
                low.add(Math.min(before, price) / wide);
                volume.add(100_000L);
            }
            before = price;
        }
        return new PythonFrame(columns("time", time, "open", open, "high", high, "low", low, "close", close, "volume", volume),
                Map.of("name", name, "isin", name, "currency", share(name).currency(), "index", share(name).index(), "last_finished", true), name + ": Tageskurse");
    }

    private static PythonFrame hours(String name) {
        if (share(name).currency().equals("USD")) throw new PythonData.Missing("Stundenkurse gibt es gerade nicht.");
        List<Object> time = new ArrayList<>(), high = new ArrayList<>(), low = new ArrayList<>();
        for (LocalDate day : sessions(10)) {
            for (int hour = 9; hour < 17; hour++) {
                time.add(day.atTime(LocalTime.of(hour, 0)));
                high.add(100 * (1 + (hour == 9 ? 0.012 : 0.004)));
                low.add(100.0);
            }
        }
        return new PythonFrame(columns("time", time, "open", low, "high", high, "low", low, "close", high, "volume", low), Map.of("name", name), name + ": Stundenkurse");
    }

    private static PythonFrame closes(Map<String, Object> question) {
        Map<String, Map<LocalDate, Double>> found = new LinkedHashMap<>();
        Map<String, Object> missing = new LinkedHashMap<>();
        for (Object name : (List<?>) question.get("names")) {
            try {
                found.put(name.toString(), closing(name.toString()));
            } catch (PythonData.Missing none) {
                missing.put(name.toString(), none.getMessage());
            }
        }
        List<LocalDate> days = sessions(((Number) question.get("days")).intValue() * 5 / 7);
        Map<String, List<?>> columns = columns("time", days);
        found.forEach((name, closing) -> columns.put(name, new ArrayList<>(days.stream().map(closing::get).toList())));
        return new PythonFrame(columns, Map.of("currency", Map.of(), "missing", missing), "Schlusskurse");
    }

    /** Of the American company only the days are known, as of many a company. */
    private static PythonFrame earnings(String name) {
        if (name.equals("Neuling AG")) throw new PythonData.Missing("Zu Neuling AG sind keine früheren Quartalsberichte bekannt.");
        boolean figures = !share(name).currency().equals("USD");
        List<LocalDate> all = sessions(2600), days = new ArrayList<>();
        for (int report = 0; report < 8; report++) days.add(all.get(all.size() - 8 - report * 63));
        List<Object> nothing = new ArrayList<>(Collections.nCopies(8, null)), empty = new ArrayList<>(Collections.nCopies(8, ""));
        return new PythonFrame(columns("day", days, "period", empty, "eps", figures ? List.of(1.2, 1.1, 1.0, 1.3, 0.9, 0.8, 1.0, 0.7) : nothing,
                "eps_forecast", figures ? Collections.nCopies(8, 1.0) : nothing, "revenue", nothing, "revenue_forecast", nothing, "currency", empty,
                "surprise", figures ? List.of(20.0, 10.0, 0.0, 30.0, -10.0, -20.0, 0.0, -30.0) : nothing,
                "verdict", figures ? List.of("besser als erwartet", "besser als erwartet", "wie erwartet", "besser als erwartet", "schlechter als erwartet",
                        "schlechter als erwartet", "wie erwartet", "schlechter als erwartet") : empty,
                "session", days, "move", List.of(4.5, -3.0, 0.5, 6.25, -5.5, -2.0, 1.0, -7.0), "two_days", Collections.nCopies(8, false)),
                Map.of("name", name, "isin", name, "next", figures ? TODAY.plusDays(20).toString() : ""), name + ": 8 Quartalsberichte");
    }

    private static Map<String, List<?>> columns(Object... namesAndValues) {
        Map<String, List<?>> columns = new LinkedHashMap<>();
        for (int at = 0; at < namesAndValues.length; at += 2) columns.put(namesAndValues[at].toString(), (List<?>) namesAndValues[at + 1]);
        return columns;
    }
}
