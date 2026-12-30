package com.aresstack.aitrader.adapter.python;

import com.aresstack.aitrader.application.python.PythonLook;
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

    /** Nullable columns, numbers of the decimal module, whole arrays in a cell: nothing breaks, and an empty cell is empty. */
    @Test void cellsOfEveryKindBecomeATable() {
        PythonReport report = run(room, """
                from decimal import Decimal
                show(pd.DataFrame({"name": ["SAP", None], "zahl": [1, None], "anteil": [1.5, None], "ja": [True, None],
                                   "tag": [pd.Timestamp("2026-01-02"), None]}).convert_dtypes())
                show(pd.DataFrame({"reihe": [np.arange(3), None], "betrag": [Decimal("1.25"), None], "offen": ["SAP", np.nan]}))
                """);
        assertEquals(PythonReport.End.OK, report.end(), report.error());
        List<PythonReport.Table> tables = report.parts().stream().map(PythonReport.Table.class::cast).toList();
        assertEquals(List.of(PythonReport.Kind.TEXT, PythonReport.Kind.NUMBER, PythonReport.Kind.NUMBER, PythonReport.Kind.FLAG, PythonReport.Kind.TIME),
                tables.getFirst().columns().stream().map(PythonReport.Column::kind).toList());
        assertEquals(List.of("SAP", 1L, 1.5, true, "02.01.2026"), tables.getFirst().rows().getFirst());
        assertEquals(java.util.Collections.nCopies(5, null), tables.getFirst().rows().getLast());
        assertEquals(PythonReport.Kind.NUMBER, tables.getLast().columns().get(1).kind());
        assertEquals(java.util.Arrays.asList("[0 1 2]", 1.25, "SAP"), tables.getLast().rows().getFirst());
        assertEquals(java.util.Collections.nCopies(3, null), tables.getLast().rows().getLast());
    }

    /** What a script changes beyond its own names is gone with it: the same script brings out the same, whatever ran before. */
    @Test void aResultDoesNotDependOnTheScriptsBeforeIt() {
        String probe = """
                import sys
                from decimal import Decimal
                print(Decimal(100) / Decimal(7), np.geterr(), pd.get_option("display.precision"), pd.get_option("mode.sim_interactive"),
                      sys.getrecursionlimit(), desk.now(), random := np.random.rand())
                """;
        String before = text(run(room, probe));
        PythonReport meddling = run(room, """
                import decimal, sys
                decimal.getcontext().prec = 2
                np.seterr(all="raise")
                np.random.seed(7)
                pd.set_option("display.precision", 1, "mode.sim_interactive", True)
                sys.setrecursionlimit(900)
                desk.now = lambda: "nie"
                print(Decimal := decimal.Decimal(100) / decimal.Decimal(7), desk.now())
                """);
        assertEquals("14 nie\n", text(meddling), meddling.error());
        assertEquals(before, text(run(room, probe)));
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
                assert len(lightgbm.LGBMRegressor(n_estimators=5).fit(x, y).predict(x)) == len(y)
                print(round(scipy.stats.norm.cdf(0), 3))
                """);
        assertEquals(PythonReport.End.OK, report.end(), report.error() + report.place());
        assertEquals("True\nTrue\n0,5\n", text(report));
    }

    /** Models draw for a wide sheet of paper out of habit, and call for a layout that the page undoes. */
    @Test void aChartFitsItsPageWhateverSizeWasAskedFor() throws IOException {
        PythonReport report = run(room, """
                import room
                plt.style.use("ggplot")
                p = desk.prices("Siemens", days=400)
                fig, ax = plt.subplots(figsize=(12, 6))
                ax.bar([f"Eine lange Bezeichnung {n}" for n in range(9)], range(9))
                ax.set_title("Eine Überschrift, die sagt, was man sieht, und deshalb länger ist, als das Fenster breit ist, in dem sie steht")
                ax.set_ylabel("Rendite in Prozent")
                plt.tight_layout()
                plt.subplots_adjust(bottom=0.1)
                plt.show()
                fig.draw_without_rendering()
                sheet = fig.bbox
                assert "\\n" in ax.get_title(loc="left")
                for text in (ax._left_title, ax.yaxis.label, *ax.get_xticklabels()):
                    box = text.get_window_extent()
                    assert box.x0 >= 0 and box.y0 >= 0 and box.x1 <= sheet.x1 and box.y1 <= sheet.y1, (text, box, sheet)
                assert ax.get_xticklabels()[0].get_rotation() == 45
                plt.figure().gca().plot(p.index, p["close"])
                """);
        assertEquals(PythonReport.End.OK, report.end(), report.error() + report.place());
        assertEquals(List.of(), report.notes(), "nothing a reader could do anything about");
        PythonReport.Picture picture = TestRoom.picture(report);
        assertEquals("Eine Überschrift, die sagt, was man sieht, und deshalb länger ist, als das Fenster breit ist, in dem sie steht", picture.title());
        assertEquals(PythonLook.DARK.width() * 2, ImageIO.read(new ByteArrayInputStream(picture.png())).getWidth(), 2, "as wide as the page, two dots each");
    }

    @Test void smallChartsNameFewerDatesAndHeatMapsNoFiguresNobodyCanRead() {
        PythonReport report = run(room, """
                p = desk.prices("Siemens", days=1500)["close"]
                fig, all = plt.subplots(2, 3, figsize=(16, 9))
                for ax in all.flat: ax.plot(p.index, p)
                heat, ax = plt.subplots(figsize=(6, 5))
                ax.imshow(np.zeros((40, 40)))
                for n in range(40): ax.text(n, n, "0.00")
                plt.show()
                fig.draw_without_rendering()
                for ax in all.flat:
                    labels = [label.get_window_extent() for label in ax.get_xticklabels() if label.get_text()]
                    assert len(labels) >= 2 and all_apart(labels), labels
                print(len(ax.texts), len(heat.axes[0].texts))
                """.replace("p = desk", "all_apart = lambda boxes: __builtins__.all(a.x1 < b.x0 for a, b in zip(boxes, boxes[1:]))\np = desk"));
        assertEquals(PythonReport.End.OK, report.end(), report.error() + report.place());
        assertEquals("0 0\n", text(report));
        assertEquals(List.of(), report.notes());
    }

    @Test void aForecastContinuesTheLineOfThePrices() {
        PythonReport report = run(room, """
                p = desk.prices("Siemens", days=200)["close"]
                p = p[p.index.dayofweek < 5]
                axes = p.plot(label="Kurs", title="Prognose")
                days = pd.bdate_range(p.index[-1], periods=20)
                axes.plot(days, [p.iloc[-1]] * 20, label="Prognose")
                axes.plot(days + pd.Timedelta(days=900), [p.iloc[-1]] * 20, label="Zu weit weg")
                axes.set_xlim(p.index[0], days[-1])
                """);
        assertEquals(PythonReport.End.OK, report.end(), report.error() + report.place());
        List<String> lines = TestRoom.picture(report).about().lines().filter(line -> line.startsWith("  ")).toList();
        assertEquals(List.of(false, false, true), lines.stream().map(line -> line.endsWith("außerhalb des Ausschnitts")).toList(), lines.toString());
    }

    @Test void whatIsPrintedAsATableBecomesOne() {
        PythonReport report = run(room, """
                from scipy import stats
                p = desk.prices("Siemens", days=60)
                print("Die letzten Tage:", p.tail(2))
                ranked = pd.DataFrame({"Wert": ["A", "B", "C"], "Rendite %": [1.5, 3.0, 2.25]}).sort_values("Rendite %")
                show(ranked)
                print(stats.linregress([1, 2, 3], [2, 4, 6]))
                print(np.float64(0.5), [np.float64(0.25)])
                {"Rendite %": 12.3456, "Trades": 14, "Zeitraum": "2024 bis 2026", "Jahr": 2025}
                """);
        assertEquals(PythonReport.End.OK, report.end(), report.error() + report.place());
        assertEquals("Die letzten Tage:\n0,5 [0,25]\n", text(report));
        List<PythonReport.Table> tables = report.parts().stream().filter(PythonReport.Table.class::isInstance).map(PythonReport.Table.class::cast).toList();
        assertEquals(2, tables.get(0).rows().size());
        assertEquals(List.of(List.of("A", 1.5), List.of("C", 2.25), List.of("B", 3.0)), tables.get(1).rows(), "row numbers out of order say nothing");
        assertEquals(List.of("slope", 2.0), tables.get(2).rows().getFirst());
        assertEquals(List.of(List.of("Rendite %", "12,35"), List.of("Trades", "14"), List.of("Zeitraum", "2024 bis 2026"), List.of("Jahr", "2025")), tables.get(3).rows());
    }

    /** Between words a figure reads as everywhere else in the program; what is no figure stays as it is. */
    @Test void printedFiguresAreGerman() {
        PythonReport report = run(room, """
                print(f"Der Kurs stieg um {3.456:.1f} % auf {1234567.891:,.2f} EUR, das sind {-0.5:+.1f} Punkte.")
                print("Am 24.12. um 9.30 Uhr, seit dem 01.03.2024, Version 3.14.2, also 12.345 Stück")
                print(f"Der DAX stand bei {24187.4:,.0f}, jetzt bei {24301.6:,.0f}. Umsatz: {1234567:,} Stück, Beta {'0,512'}, Kurs {'1,0662'}.")
                print({"beta": 1.25})
                print([0.5, 1.75])
                """);
        assertEquals("""
                Der Kurs stieg um 3,5 % auf 1.234.567,89 EUR, das sind -0,5 Punkte.
                Am 24.12. um 9.30 Uhr, seit dem 01.03.2024, Version 3.14.2, also 12.345 Stück
                Der DAX stand bei 24.187, jetzt bei 24.302. Umsatz: 1.234.567 Stück, Beta 0,512, Kurs 1,0662.
                {'beta': 1.25}
                [0.5, 1.75]
                """, text(report));
    }

    /** What a script asked for and did not get comes last, whatever it shows in between. */
    @Test void whatIsMissingStandsBelowTheResult() {
        PythonReport report = run(room, """
                c = desk.closes(["SAP", "Unbekannt", "Siemens"], days=60)
                desk.closes(["Unbekannt", "SAP"], days=60)
                print("Verglichen sind", c.shape[1], "Werte.")
                show(c.tail(2))
                """);
        assertEquals(PythonReport.End.OK, report.end(), report.error() + report.place());
        assertEquals(List.of(new PythonReport.Text("Verglichen sind 2 Werte.\n"), new PythonReport.Text("Ohne Unbekannt: Zu „Unbekannt“ gibt es keinen Wert.\n")),
                report.parts().stream().filter(PythonReport.Text.class::isInstance).toList());
        assertInstanceOf(PythonReport.Table.class, report.parts().get(1));
        assertEquals("fertig\n\nOhne Unbekannt: Zu „Unbekannt“ gibt es keinen Wert.\n", text(run(room, "c = desk.closes(['SAP', 'Unbekannt'])\nprint('fertig')")));
    }

    @Test void aColumnHasAsManyDecimalsAsItsFiguresNeed() {
        PythonReport report = run(room, """
                pd.DataFrame({"Kurs": [101.5, 98.25], "Zusammenhang": [0.0, 0.62], "Dollar je Euro": [0.8512, 0.8547], "Anteil": [0.012, 0.031],
                              "Umsatz": [1250000.5, 980000.25], "Fälle": [12.0, 30.0], "Euro in Dollar": [1.0376, 1.0662], "Schwankung %": [0.3211, 0.3498]})
                """);
        assertEquals(List.of(2, 2, 4, 4, 0, 0, 4, 2), TestRoom.table(report).columns().stream().map(PythonReport.Column::digits).toList());
    }

    /** The advisor reads the points of an index in the text of a chart, not a power of ten. */
    @Test void theTextOfAChartKeepsBigFiguresWhole() {
        String about = TestRoom.picture(run(room, "pd.Series([24187.42, 24301.6]).plot(title='DAX')")).about();
        assertTrue(about.contains("erster 24187, letzter 24302"), about);
    }

    @Test void aWrongNameIsAnsweredWithTheRightOnes() {
        String columns = "\nDie Tabelle hat die Spalten: open, high, low, close, volume";
        assertTrue(run(room, "desk.prices('SAP')['Close']").error().endsWith(columns));
        assertTrue(run(room, "desk.prices('SAP').Close").error().endsWith(columns));
        assertTrue(run(room, "desk.prices('SAP').groupby('Sektor').sum()").error().endsWith(columns));
        assertTrue(run(room, "desk.quotes('SAP')").error().contains("\ndesk hat: search, members, market, prices, closes, "));
        assertTrue(run(room, "desk.prices('SAP', start_date='2024-01-01')").error().endsWith("\nEs heißt desk.prices(name, days=365, period='1d', start=None)."));
        assertEquals("KeyError: 'x'", run(room, "{}['x']").error());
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
        assertEquals(List.of(), unknown.place(), "the script is not to blame");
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
        assertTrue(TestRoom.text(report).contains("In 20 Tagen nach 2 Käufen: "), "two reports of one day are one entry, the youngest is too young: " + TestRoom.text(report));
        assertEquals("SAP und Siemens gegen den DAX", TestRoom.picture(report).title());
        assertTrue(TestRoom.text(report).endsWith("3649 True (1, 8)\nOhne Unbekannt: Zu „Unbekannt“ gibt es keinen Wert.\n"), TestRoom.text(report));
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
