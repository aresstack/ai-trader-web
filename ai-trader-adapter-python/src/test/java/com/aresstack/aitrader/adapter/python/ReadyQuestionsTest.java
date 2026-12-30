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

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.regex.Pattern;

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
        assertTrue(slump.contains("Mehr als 5 % Minus an einem Tag gab es in dieser Zeit nie."), slump);
        assertFalse(slump.contains("mehr als 5 % Minus stand"), slump);
        String setbacks = answer(ReadyQuestion.SETBACKS, "Ruhig AG");
        assertTrue(Pattern.compile("um mindestens [2-8] %").matcher(setbacks).find(), setbacks);
        PythonReport still = ask(ReadyQuestion.SLUMP, "Starr AG");
        assertEquals("Starr AG ist in dieser Zeit fast nie an einem Tag um mehr als 1 % gefallen. Daraus lässt sich nichts ablesen.", still.error());
    }

    @Test void aShareThatFallsRightNowIsToldSo() {
        String text = answer(ReadyQuestion.SETBACKS, "Sturz AG");
        assertTrue(text.contains("Zurzeit läuft so ein Rückgang: Seit dem "), text);
        text = answer(ReadyQuestion.VOLATILITY, "Sturz AG");
        assertTrue(text.startsWith("Sturz AG schwankt zurzeit viel stärker als üblich"), text);
        text = answer(ReadyQuestion.MOVES, "Sturz AG");
        assertTrue(text.contains("-mal so stark wie im Schnitt dieser Jahre. Die Spannen können also weiter ausfallen"), text);
        text = answer(ReadyQuestion.MARKET, "Sturz AG");
        assertTrue(text.startsWith("Dass Sturz AG im letzten Monat um ") && text.contains("kam vor allem von der Aktie selbst"), text);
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

    /** An index counts in points, and a big one is told in thousands. */
    @Test void anIndexIsNotMeasuredInMoney() {
        String text = answer(ReadyQuestion.MOVES, "MDAX");
        assertTrue(Pattern.compile("Vom Kurs jetzt \\([\\d.]+,\\d\\d Punkte\\)").matcher(text).find(), text);
    }

    // ── The invented market ────────────────────────────────────

    /** A share: how far it moves in a day, how much of the market is in it, how long it has been traded. */
    private record Share(String currency, String index, double start, double move, double beta, int sessions) {
    }

    private static final Map<String, Share> SHARES = Map.of(
            "MDAX", new Share("", "", 25_000, 0, 1, 2600),
            "S&P 500", new Share("", "", 6_000, 0, 1, 2600),
            "Muster AG", new Share("EUR", "MDAX", 80, 0.009, 1.3, 2600),
            "American Inc", new Share("USD", "", 200, 0.012, 0.8, 2600),
            "Ruhig AG", new Share("EUR", "MDAX", 50, 0.005, 0.1, 2600),
            "Starr AG", new Share("EUR", "MDAX", 50, 0.001, 0, 2600),
            "Sturz AG", new Share("EUR", "MDAX", 40, 0.012, 1, 2600),
            "Neuling AG", new Share("EUR", "MDAX", 20, 0.02, 1, 40));

    private static PythonFrame data(String source, Map<String, Object> question) {
        String name = String.valueOf(question.get("name"));
        return switch (source) {
            case "prices" -> question.get("period").equals("1h") ? hours(name) : prices(name, ((Number) question.get("days")).intValue());
            case "closes" -> closes(question);
            case "earnings" -> earnings(name);
            case "members" -> members(String.valueOf(question.get("index")));
            default -> throw new PythonData.Missing("Dazu hat das Programm keine Daten.");
        };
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
