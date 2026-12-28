package demo.ui.fx.chart;

import com.aresstack.aitrader.adapter.demo.app.DemoBroker;
import com.aresstack.aitrader.adapter.demo.app.DemoIndexes;
import com.aresstack.aitrader.analysis.contribution.ContributionMatrix;
import com.aresstack.aitrader.analysis.contribution.IndexContributions;
import com.aresstack.aitrader.analysis.contribution.IndexMembershipPort;
import com.aresstack.aitrader.analysis.contribution.MemberPricePort;
import com.aresstack.aitrader.analysis.contribution.MemberSeries;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.ChartStyle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketIndex;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.trading.TradingMode;
import demo.ui.fx.DemoMode;
import demo.ui.fx.HistoricalChartView;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.ToggleButton;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The index contributions in the chart window on the demo market: the matrix lies exactly under
 * the candles (case H), a change of the series while loading shows nothing stale (case I), and a
 * marked span sums up and orders the members.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class IndexContributionViewTest {
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final String DEFAULT_OPTIONS = "points,interval,NET,top,matrix,std,v2";

    /** Lets a test hold back the price series of the members. */
    private static final class Gate {
        volatile CountDownLatch latch = new CountDownLatch(0);
    }

    @Test void matrixFollowsTheChart_andStaleAnswersAreDropped() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
        // A Wednesday afternoon: five days back include a weekend.
        Clock clock = Clock.fixed(Instant.parse("2026-03-04T15:20:00Z"), ZONE);
        DemoBroker broker = DemoBroker.create(TradingEnvironment.forTest(TradingMode.DEMO, clock));
        broker.connect();
        MarketOverview overview = new MarketOverview(broker.instrumentSearchPort(), broker.listingPort(), broker.historicalDataPort(),
                broker.marketDataPort(), List::of);
        Gate gate = new Gate();
        List<String> opened = new ArrayList<>();
        DemoIndexes indexes = new DemoIndexes(clock);
        MarketIndex demoIndex = indexes.collectCatalog(null).byIsin(DemoIndexes.ALL_ISIN).orElseThrow();
        IndexMembershipPort members = isin -> indexes.collectMembers(demoIndex).members().stream()
                .map(member -> new IndexMembershipPort.Membership(member.isin(), member.name(), IndustryGroups.of(member.isin(), member.name().replace("Demo ", "").replace(" AG", "").replace(" SE", "").replace(" Corp", "")), null, null)).toList();
        MemberPricePort prices = (isin, name, request) -> {
            try {
                gate.latch.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            Instrument instrument = overview.findInstruments(isin).instruments().stream()
                    .filter(candidate -> isin.equals(candidate.isin())).findFirst().orElseThrow();
            Listing listing = overview.listings(instrument).getFirst();
            return Optional.of(new MemberPricePort.Prices(overview.history(listing, request).candles(), listing.venue(), "EUR", true));
        };
        IndexContributions service = new IndexContributions(members, prices, DemoMode.indexWeights(), clock, ZONE);
        IndexContributionSupport support = new IndexContributionSupport() {
            @Override public Optional<MarketIndex> indexOf(Instrument instrument) {
                return DemoIndexes.ALL_ISIN.equals(instrument.isin()) ? Optional.of(demoIndex) : Optional.empty();
            }

            @Override public IndexContributions service() {
                return service;
            }

            @Override public void openMember(MemberSeries member, ChartRange range, AggregationPeriod period) {
                opened.add(member.id() + " " + range.name() + " " + period.name());
            }
        };
        AtomicReference<Boolean> reported = new AtomicReference<>();
        HistoricalChartView view = onFx(() -> {
            ConnectionController connection = new ConnectionController(broker);
            connection.connect();
            HistoricalChartView chart = new HistoricalChartView(overview, connection);
            // The options are remembered between sessions; the test starts from the defaults.
            chart.contributionPane().applyOptions(DEFAULT_OPTIONS);
            chart.setIndexContributions(support);
            chart.setOnContributionsChanged(reported::set);
            Stage stage = new Stage();
            Scene scene = new Scene(chart, 1180, 760);
            Theme.DARK.apply(scene);
            stage.setScene(scene);
            stage.show();
            chart.applySettings(new PanelSettings.ChartSettings(ChartRange.FIVE_DAYS, AggregationPeriod.FIFTEEN_MINUTES, ChartStyle.LINE,
                    false, List.of(), List.of()));
            return chart;
        });
        await("the connection", () -> onFx(() -> view.getScene() != null));

        // A share is no index: the switch is not offered.
        Instrument share = overview.findInstruments("Demo Bank").instruments().getFirst();
        onFx(() -> {
            view.showSelection(share, overview.listings(share).getFirst());
            return null;
        });
        await("the share's candles", () -> onFx(() -> view.chart().projection() != null));
        ToggleButton button = onFx(() -> (ToggleButton) view.lookup("#chart-contributions"));
        assertFalse(onFx(button::isVisible), "no index, no switch");
        assertFalse(onFx(view::contributionsShown));

        // The index: the switch appears; switched on, the pane opens under the chart and fills by itself.
        onFx(() -> {
            view.showSelection(DemoIndexes.INSTRUMENT, overview.listings(DemoIndexes.INSTRUMENT).getFirst());
            return null;
        });
        await("the switch for the index", () -> onFx(button::isVisible));
        onFx(() -> {
            button.fire();
            return null;
        });
        assertEquals(Boolean.TRUE, reported.get(), "the window remembers the switch");
        IndexContributionPane pane = view.contributionPane();
        await("the contributions", () -> onFx(() -> pane.result() != null && pane.summary() != null));
        onFx(() -> {
            view.applyCss();
            view.layout();
            return null;
        });
        assertAligned(view, "after loading");

        // The demo index is the exact sum of its members: no difference, all weights known.
        ContributionMatrix matrix = onFx(() -> pane.result().matrix());
        assertTrue(matrix.hasPoints());
        assertEquals(12, matrix.coverage().weighted());
        assertEquals(1.0, matrix.coverage().weightSum(), 1e-9);
        ContributionMatrix.Summary all = onFx(pane::summary);
        assertEquals(0, all.difference(), 0.05, "contributions add up to the index");
        boolean weekend = false;
        for (int column = 1; column < matrix.columns(); column++) weekend |= matrix.opensAfterGap(column);
        assertTrue(weekend, "the series crosses nights and a weekend");

        // Eight rows, the rest as one sum, the difference apart; "Alle" shows every member.
        List<String> labels = onFx(pane::rowLabels);
        assertEquals(11, labels.size(), labels.toString());
        assertEquals("Demo-Index 12 gesamt", labels.get(0));
        assertEquals("Übrige (4)", labels.get(9));
        assertEquals("Differenz zum Index", labels.get(10));

        // Mark a span in the chart: both views show it, the rows are ordered by their part in it.
        int last = matrix.columns() - 1;
        onFx(() -> {
            view.chart().setRangeSelection(true, (from, to) -> {
                pane.setSelection(from, to);
                view.chart().setSelectedRange(from, to);
            });
            pane.setSelection(last - 12, last - 4);
            view.chart().setSelectedRange(last - 12, last - 4);
            return null;
        });
        ContributionMatrix.Summary span = onFx(pane::summary);
        assertEquals(last - 12, span.from());
        assertEquals(last - 4, span.to());
        assertEquals(matrix.index().closes()[last - 4] - matrix.index().closes()[last - 13], span.indexChange(), 1e-6);
        double first = Math.abs(span.lines().get(0).net());
        double second = Math.abs(span.lines().get(1).net());
        assertTrue(first >= second, "largest net contribution first");
        assertTrue(onFx(pane::summaryText).startsWith("Auswahl "), onFx(pane::summaryText));
        assertTrue(onFx(pane::coverageText).contains("12 von 12 Titeln mit Kurs"), onFx(pane::coverageText));
        List<String> details = onFx(() -> pane.detailsAt(1, last - 6));
        assertTrue(details.stream().anyMatch(line -> line.contains("Gewicht zu Beginn") && line.contains("Beitrag")), details.toString());
        assertTrue(details.stream().anyMatch(line -> line.startsWith("Quelle: Demo Xetra")), details.toString());
        onFx(() -> {
            view.applyCss();
            view.layout();
            UiPreview.write(view, "index-contributions-dark.png");
            return null;
        });

        // Zoom and pan: the columns stay under their candles.
        onFx(() -> {
            view.chart().zoomTime(true, 600);
            view.chart().zoomTime(true, 600);
            return null;
        });
        assertAligned(view, "after zooming");
        onFx(() -> {
            view.chart().panCandles(-25);
            return null;
        });
        assertAligned(view, "after panning");

        // Percent view, all rows, cumulative columns and the comparison lines.
        onFx(() -> {
            view.contributionPane().applyOptions("percent,cumulative,NET,all,compare,std,v2");
            return null;
        });
        assertEquals(13, onFx(pane::rowLabels).size(), "index and all twelve members; no difference row in percent");
        onFx(() -> {
            view.chart().resetView();
            view.applyCss();
            view.layout();
            UiPreview.write(view, "index-contributions-percent-dark.png");
            return null;
        });

        // The wheel over the matrix scrolls the list and leaves the chart's time axis alone; Ctrl zooms it.
        double[] before = onFx(() -> pane.cellBounds(10));
        onFx(() -> {
            pane.wheel(400, 60, -40, false);
            return null;
        });
        assertEquals(before[1], onFx(() -> pane.cellBounds(10))[1], 1e-9, "plain wheel must not zoom");
        onFx(() -> {
            pane.wheel(400, 60, 40, true);
            return null;
        });
        assertTrue(onFx(() -> pane.cellBounds(10))[1] > before[1], "Ctrl + wheel zooms the shared time axis");
        onFx(() -> {
            view.chart().resetView();
            view.contributionPane().applyOptions(DEFAULT_OPTIONS);
            return null;
        });

        // Case I: change the interval while the member series are still on their way.
        gate.latch = new CountDownLatch(1);
        service.forget();
        onFx(() -> {
            view.applySettings(new PanelSettings.ChartSettings(ChartRange.FIVE_DAYS, AggregationPeriod.ONE_HOUR, ChartStyle.LINE, false,
                    List.of(), List.of()));
            return null;
        });
        await("the hourly candles", () -> onFx(() -> view.chart().projection() != null && view.chart().period() == AggregationPeriod.ONE_HOUR));
        assertNull(onFx(pane::result), "the old matrix is gone at once");
        assertFalse(onFx(pane::message).isBlank());
        // While that load waits, move on again: its answer must never show.
        onFx(() -> {
            view.applySettings(new PanelSettings.ChartSettings(ChartRange.FIVE_DAYS, AggregationPeriod.THIRTY_MINUTES, ChartStyle.CANDLESTICK,
                    false, List.of(), List.of()));
            return null;
        });
        await("the half-hour candles", () -> onFx(() -> view.chart().projection() != null && view.chart().period() == AggregationPeriod.THIRTY_MINUTES));
        int candles = onFx(() -> view.chart().projection().candleCount());
        gate.latch.countDown();
        await("the new contributions", () -> onFx(() -> pane.result() != null));
        assertEquals(candles, onFx(() -> pane.result().matrix().columns()), "only the matrix of the current interval is shown");
        assertEquals(java.time.Duration.ofMinutes(30), onFx(() -> pane.result().matrix().index().period()));
        assertEquals(-1, (int) onFx(pane::selectionFrom), "a new series starts without the old span");
        assertAligned(view, "after changing the interval");

        // A click on a member's name asks for its own chart with the same range and interval.
        onFx(() -> {
            view.applyCss();
            view.layout();
            return null;
        });
        javafx.scene.Node canvas = onFx(() -> pane.lookup("Canvas"));
        assertNotNull(canvas);
        onFx(() -> {
            // The name of the first member row: below the header and the index row.
            javafx.geometry.Point2D at = canvas.localToScene(60, 18 + 18 + 9);
            javafx.event.Event.fireEvent(canvas, new javafx.scene.input.MouseEvent(javafx.scene.input.MouseEvent.MOUSE_CLICKED, at.getX(), at.getY(),
                    0, 0, javafx.scene.input.MouseButton.PRIMARY, 1, false, false, false, false, false, false, false, true, false, true, null));
            return null;
        });
        assertEquals(1, opened.size());
        assertTrue(opened.get(0).endsWith("FIVE_DAYS THIRTY_MINUTES"), opened.toString());

        // Switched off: the chart is alone again and uses the full width.
        onFx(() -> {
            button.fire();
            view.applyCss();
            view.layout();
            return null;
        });
        assertFalse(onFx(view::contributionsShown));
        assertEquals(Boolean.FALSE, reported.get());
        onFx(() -> {
            view.close();
            ((Stage) view.getScene().getWindow()).close();
            return null;
        });
        service.close();
    }

    /** Case H: every visible cell spans exactly the candle above it. */
    /** Angelo's question: is one share moving or the whole industry? A sum row per industry with its risers and fallers. */
    @Test void byIndustryEachGroupGetsASumRowWithItsRisersAndFallers_andWhatDataCannotAnswerFallsBack() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            Platform.setImplicitExit(false);
        }
        Instant start = Instant.parse("2026-03-02T09:00:00Z");
        Instant[] times = {start, start.plusSeconds(300), start.plusSeconds(600)};
        var index = new com.aresstack.aitrader.analysis.contribution.IndexSeries(times, new double[] {1_000, 1_004, 1_010},
                java.time.Duration.ofMinutes(5));
        List<MemberSeries> members = List.of(
                new MemberSeries("E1", "Strom AG", "Energie", new double[] {10, 10.1, 10.3}, null, null, "Xetra"),
                new MemberSeries("E2", "Netz AG", "Energie", new double[] {20, 20.2, 20.4}, null, null, "Xetra"),
                new MemberSeries("S1", "Programm SE", "Software", new double[] {100, 99, 98}, null, null, "Xetra"));
        var weights = new com.aresstack.aitrader.analysis.contribution.IndexWeights(java.util.Map.of("E1", 0.3, "E2", 0.3, "S1", 0.4), 0,
                com.aresstack.aitrader.analysis.contribution.IndexWeights.Quality.PUBLISHED, "Test", null);
        var withWeights = new IndexContributions.Result(
                com.aresstack.aitrader.analysis.contribution.IndexContributionCalculator.compute(index, members, weights), List.of(), start);
        var withoutWeights = new IndexContributions.Result(
                com.aresstack.aitrader.analysis.contribution.IndexContributionCalculator.compute(index, members, null), List.of(), start);
        List<String> labels = onFx(() -> {
            IndexContributionPane pane = new IndexContributionPane();
            pane.setTimeView(new CandleChart.TimeView(0, 3, 150, 40, -1));
            pane.applyOptions("points,cumulative,GROUP,top,matrix,std,v2");
            pane.setResult(withWeights);
            return pane.rowLabels();
        });
        assertEquals(List.of("Index gesamt", "Energie 2▲ 0▼", "Strom AG", "Netz AG", "Software 0▲ 1▼", "Programm SE", "Differenz zum Index"), labels);
        // A click on an industry box shows only that industry; the second click shows everything again.
        List<List<String>> filtered = onFx(() -> {
            IndexContributionPane pane = new IndexContributionPane();
            pane.setTimeView(new CandleChart.TimeView(0, 3, 150, 40, -1));
            pane.applyOptions("points,cumulative,WEIGHT,top,matrix,std,v2");
            pane.setResult(withWeights);
            ToggleButton software = (ToggleButton) pane.lookupAll(".industry-box").stream()
                    .filter(node -> ((ToggleButton) node).getTooltip().getText().startsWith("Software")).findFirst().orElseThrow();
            software.fire();
            List<String> only = pane.rowLabels();
            ((ToggleButton) pane.lookupAll(".industry-box").stream()
                    .filter(node -> ((ToggleButton) node).getTooltip().getText().startsWith("Software")).findFirst().orElseThrow()).fire();
            return List.of(only, pane.rowLabels());
        });
        assertEquals(List.of("Index gesamt", "Programm SE"), filtered.get(0));
        assertEquals(5, filtered.get(1).size(), filtered.get(1).toString());
        // Without weights "largest weight" cannot be answered: the order in effect is the next available one, not a silent alphabet.
        List<String> fallback = onFx(() -> {
            IndexContributionPane pane = new IndexContributionPane();
            pane.setTimeView(new CandleChart.TimeView(0, 3, 150, 40, -1));
            pane.applyOptions("points,cumulative,WEIGHT,top,matrix,std,v2");
            pane.setResult(withoutWeights);
            return pane.rowLabels();
        });
        assertEquals(List.of("Index gesamt", "Strom AG", "Netz AG", "Programm SE"), fallback);
    }

    private static void assertAligned(HistoricalChartView view, String when) throws Exception {
        onFx(() -> {
            var projection = view.chart().projection();
            assertNotNull(projection, when);
            int first = view.chart().firstVisible();
            int count = view.chart().visibleCandles().size();
            assertTrue(count > 0, when);
            for (int column = first; column < first + count; column++) {
                double[] cell = view.contributionPane().cellBounds(column);
                assertEquals(projection.xOfIndex(column), cell[0] + cell[1] / 2, 1e-6, when + ": column " + column);
            }
            assertEquals(view.chart().getWidth(), view.contributionPane().getWidth(), 0.5, when + ": same width");
            return null;
        });
    }

    private static void await(String what, Callable<Boolean> condition) throws Exception {
        long end = System.currentTimeMillis() + 30_000;
        while (System.currentTimeMillis() < end) {
            if (condition.call()) return;
            Thread.sleep(50);
        }
        throw new AssertionError("Timed out waiting for " + what);
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(30, TimeUnit.SECONDS);
    }
}
