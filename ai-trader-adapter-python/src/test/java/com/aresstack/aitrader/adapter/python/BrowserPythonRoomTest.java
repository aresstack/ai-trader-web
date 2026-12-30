package com.aresstack.aitrader.adapter.python;

import com.aresstack.aitrader.application.python.PythonReport;
import com.aresstack.aitrader.application.python.PythonTools;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import javax.imageio.ImageIO;

import static com.aresstack.aitrader.adapter.python.TestRoom.run;
import static com.aresstack.aitrader.adapter.python.TestRoom.text;
import static org.junit.jupiter.api.Assertions.*;

/** What a script can do in the room, tried in a real browser. */
@EnabledIf("com.aresstack.aitrader.adapter.python.TestRoom#browser")
class BrowserPythonRoomTest {
    private static BrowserPythonRoom room;

    @BeforeAll static void open() {
        room = TestRoom.open(TestRoom.limits(Duration.ofSeconds(60)));
    }

    @AfterAll static void close() {
        room.close();
    }

    @Test void showsTheValueOfTheLastLine() {
        PythonReport report = run(room, "a = 6\na * 7");
        assertEquals(PythonReport.End.OK, report.end(), report.error());
        assertEquals("42\n", text(report));
        assertEquals(List.of(), report.origins());
    }

    @Test void workOnPricesBecomesATable() {
        PythonReport report = run(room, """
                prices = desk.prices("Siemens", days=250)
                assert str(prices.index[-1].date()) == "2026-12-30", prices.index[-1]
                prices["gain"] = prices["close"].pct_change()
                prices[["close", "gain"]].tail(3)
                """);
        assertEquals(PythonReport.End.OK, report.end(), report.error());
        PythonReport.Table table = TestRoom.table(report);
        assertEquals(List.of("time", "close", "gain"), table.columns().stream().map(PythonReport.Column::name).toList());
        assertEquals(List.of(PythonReport.Kind.TIME, PythonReport.Kind.NUMBER, PythonReport.Kind.NUMBER),
                table.columns().stream().map(PythonReport.Column::kind).toList());
        assertEquals(1, table.index());
        assertEquals("30.12.2026", table.rows().get(2).get(0));
        assertEquals(List.of("Siemens AG, Tageskurse Xetra"), report.origins());
    }

    @Test void drawsAChartAndSaysWhatItShows() throws IOException {
        PythonReport report = run(room, """
                import matplotlib.pyplot as plt
                closes = desk.closes(["Siemens", "SAP"], days=120)
                closes.plot(title="Zwei Werte")
                plt.ylabel("Euro")
                """);
        assertEquals(PythonReport.End.OK, report.end(), report.error());
        PythonReport.Picture picture = TestRoom.picture(report);
        assertEquals("Zwei Werte", picture.title());
        assertTrue(picture.about().startsWith("Zwei Werte · y: Euro\n  Siemens: 120 Punkte"), picture.about());
        var image = ImageIO.read(new ByteArrayInputStream(picture.png()));
        assertTrue(image.getWidth() > 1000, "wide enough for a sharp screen");
        assertEquals(0xff252930, image.getRGB(2, 2), "drawn on the program's own surface");
    }

    @Test void namesTheMonthsInGerman() {
        PythonReport report = run(room, """
                import matplotlib.pyplot as plt
                from matplotlib.dates import DateFormatter
                course = pd.Series(range(700), index=pd.date_range("2025-01-01", periods=700))
                of_pandas = course.plot(title="May")
                own = plt.figure().gca()
                own.plot(course.index, course)
                own.xaxis.set_major_formatter(DateFormatter("%d. %B"))
                plt.show()
                for axes in (of_pandas, own):
                    print(" ".join(label.get_text() for label in axes.get_xticklabels(which="both")))
                """);
        assertEquals(PythonReport.End.OK, report.end(), report.error());
        String labels = text(report);
        assertTrue(labels.contains("Okt") && labels.contains("Jan\n2025") && labels.contains("01. Oktober"), labels);
        assertFalse(labels.contains("Oct") || labels.contains("May") || labels.contains("January"), labels);
        assertEquals("May", TestRoom.picture(report).title(), "only the dates, not what the script wrote");
    }

    @Test void knowsTheLibrariesOfADataScientist() {
        PythonReport report = run(room, """
                import scipy.stats, statsmodels.api as sm
                from sklearn.linear_model import LinearRegression
                from sklearn.ensemble import RandomForestRegressor
                import lightgbm
                data = desk.closes(["Siemens", "SAP"], days=300)
                gains = data.pct_change().dropna()
                y, x = gains.iloc[:, 0], gains.iloc[:, [1]]
                model = sm.OLS(y, sm.add_constant(x)).fit()
                same = LinearRegression().fit(x, y).coef_[0]
                print(abs(model.params.iloc[1] - same) < 1e-9)
                print(RandomForestRegressor(20, random_state=1).fit(x, y).score(x, y) > 0)
                print(round(scipy.stats.norm.cdf(0), 3))
                """);
        assertEquals(PythonReport.End.OK, report.end(), report.error() + report.place());
        assertEquals("True\nTrue\n0.5\n", text(report));
    }

    @Test void namesTheLineOfAMistake() {
        PythonReport report = run(room, "print('davor')\nx = 1\nx / 0");
        assertEquals(PythonReport.End.ERROR, report.end());
        assertEquals("ZeroDivisionError: division by zero", report.error());
        assertEquals(List.of("Zeile 3: x / 0"), report.place());
        assertEquals("davor\n", text(report), "what came before the mistake is kept");
    }

    @Test void saysWhatThereIsInsteadOfWhatIsMissing() {
        PythonReport unknown = run(room, "desk.prices('Unbekannt')");
        assertEquals(PythonReport.End.ERROR, unknown.end());
        assertEquals("Zu „Unbekannt“ gibt es keinen Wert.", unknown.error());
        PythonReport missing = run(room, "import seaborn");
        assertTrue(missing.error().contains("seaborn") && missing.error().contains("matplotlib"), missing.error());
    }

    @Test void everyScriptStartsAfresh() {
        run(room, "kept = 1");
        assertEquals("NameError: name 'kept' is not defined", run(room, "kept").error());
    }

    @Test void keepsWhatIsTooMuchWithinBounds() {
        PythonReport report = run(room, "print('x' * 1_000_000)\npd.DataFrame({'a': range(50_000)})");
        assertEquals(PythonReport.End.OK, report.end(), report.error());
        assertTrue(report.cut());
        assertEquals(40_000, text(report).length());
        PythonReport.Table table = TestRoom.table(report);
        assertEquals(1_000, table.rows().size());
        assertEquals(49_000, table.moreRows());
    }

    /** What the advisors are told to write must work, word for word. */
    @Test void theExamplesOfTheGuideRun() {
        String guide = PythonTools.guide();
        String examples = guide.substring(guide.indexOf("EXAMPLES\n") + 9, guide.indexOf("HONEST RESULTS"));
        PythonReport report = run(room, examples.strip().replace("desk.signals(", "last = desk.signals(") + "\nshow(table)\nprint(len(rule), rule.notna().all(), last.shape)");
        assertEquals(PythonReport.End.OK, report.end(), report.error() + report.place());
        List<PythonReport.Table> tables = report.parts().stream().filter(PythonReport.Table.class::isInstance).map(PythonReport.Table.class::cast).toList();
        assertEquals("Die mittlere Aktie jedes Sektors", tables.getFirst().title());
        assertEquals(List.of("sector", "Veränderung in einem Monat", "KGV", "dividend_yield"), tables.getFirst().columns().stream().map(PythonReport.Column::name).toList());
        assertEquals(Arrays.asList("Finanzen", 0.5, null, 5.0), tables.getFirst().rows().get(1));
        assertEquals(Set.of("Siemens", "SAP", "Allianz"), tables.getLast().rows().stream().map(row -> row.get(0)).collect(Collectors.toSet()));
        PythonReport.Table purchases = tables.get(1);
        assertEquals("Rendite % nach 20 Tagen", purchases.title());
        assertEquals(List.of("count", 2.0), purchases.rows().getFirst().subList(0, 2), "two reports of one day are one entry, the youngest is too young");
        assertEquals("SAP und Siemens gegen den DAX", TestRoom.picture(report).title());
        assertTrue(TestRoom.text(report).contains("Ohne Unbekannt: Zu „Unbekannt“ gibt es keinen Wert."), TestRoom.text(report));
        assertTrue(TestRoom.text(report).endsWith("3649 True (1, 8)\n"), TestRoom.text(report));
    }

    /** A notebook's habits: display() for several things, and drawing without importing the library. */
    @Test void knowsTheHabitsOfANotebook() {
        try (BrowserPythonRoom fresh = TestRoom.open(TestRoom.limits(Duration.ofSeconds(30)))) {
            PythonReport report = run(fresh, """
                    p = desk.prices("SAP", days=60)
                    display(p.tail(2), p["close"].describe())
                    p["close"].plot(title="Ohne Import")
                    """);
            assertEquals(PythonReport.End.OK, report.end(), report.error());
            assertEquals(2, report.parts().stream().filter(PythonReport.Table.class::isInstance).count());
            assertEquals("Ohne Import", TestRoom.picture(report).title());
        }
    }
}
