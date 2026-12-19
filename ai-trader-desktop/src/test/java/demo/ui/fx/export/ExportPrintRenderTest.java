package demo.ui.fx.export;

import com.aresstack.aitrader.application.export.CsvTable;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import demo.ui.fx.Theme;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.theme.ThemeManager;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Table snapshot, pagination and theme independence of the printouts with synthetic data.
 * Pages are kept as PNGs in build/ui-preview for the visual review.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ExportPrintRenderTest {
    private static final PrintArea AREA = PrintArea.A4;

    @BeforeAll static void start() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @AfterAll static void stop() {
        Platform.exit();
    }

    record Quote(String name, String venue, BigDecimal last, String display, Instant time) {
    }

    @Test void readsVisibleColumnsInDisplayOrderAndSelection() throws Exception {
        CsvTable[] result = onFx(() -> {
            TableView<Quote> table = new TableView<>();
            TableColumn<Quote, String> name = new TableColumn<>("Instrument");
            name.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().name()));
            TableColumn<Quote, String> venue = new TableColumn<>("Börse");
            venue.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().venue()));
            venue.setVisible(false);
            TableColumn<Quote, String> last = new TableColumn<>("Letzter");
            last.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().display()));
            TableData.exportValue(last, Quote::last);
            TableColumn<Quote, Instant> time = new TableColumn<>("Zeit");
            time.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().time()));
            table.getColumns().addAll(List.of(name, venue, last, time));
            table.getItems().addAll(
                    new Quote("Beta; AG", "TST", new BigDecimal("1234.50"), "1.234,5", Instant.parse("2026-12-18T09:00:00Z")),
                    new Quote("Alpha \"X\"", "TST", null, "–", null),
                    new Quote("=Gamma", "TST", new BigDecimal("-2"), "-2", Instant.parse("2026-12-18T10:00:00Z")));
            table.getColumns().remove(time);
            table.getColumns().add(0, time);
            table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
            table.getSelectionModel().selectIndices(2, 0);
            return new CsvTable[]{TableData.of(table, false), TableData.of(table, true)};
        });
        CsvTable all = result[0];
        assertEquals(List.of("Zeit", "Instrument", "Letzter"), all.headers());
        assertEquals(3, all.rows().size());
        assertEquals("1234.5", all.value(0, 2));
        assertEquals(Arrays.asList(null, "Alpha \"X\"", null), all.rows().get(1));
        assertEquals(List.of("Beta; AG", "=Gamma"), result[1].rows().stream().map(row -> row.get(1)).toList());
        String csv = com.aresstack.aitrader.application.export.CsvWriter.write(all,
                com.aresstack.aitrader.application.export.CsvOptions.german());
        assertTrue(csv.contains(";\"Beta; AG\";1234,5\r\n"));
        assertTrue(csv.contains(";'=Gamma;-2\r\n"));
    }

    @Test void paginatesLongTablesWithoutLosingOrClippingRows() throws Exception {
        CsvTable data = syntheticPositions(180);
        List<Pane> pages = onFx(() -> PrintPages.table("Depot Synthetik", data, AREA));
        assertTrue(pages.size() > 2, "180 rows need several pages");
        List<String> texts = PrintPages.texts(pages);
        for (int row = 0; row < data.rows().size(); row++) {
            String name = data.value(row, 0);
            assertEquals(1, texts.stream().filter(name::equals).count(), name + " printed once");
        }
        assertEquals(pages.size(), texts.stream().filter("Instrument"::equals).count(), "header on every page");
        assertTrue(texts.contains("Seite 1 von " + pages.size()));
        onFx(() -> {
            pages.forEach(ExportPrintRenderTest::assertInside);
            return null;
        });
    }

    @Test void wrapsWideTablesInsteadOfCuttingColumns() throws Exception {
        List<String> headers = new ArrayList<>();
        List<String> values = new ArrayList<>();
        for (int i = 0; i < 14; i++) {
            headers.add("Spalte mit langem Namen " + i);
            values.add("Wert " + i + " mit einem ziemlich langen Text, der umbrechen muss");
        }
        CsvTable data = new CsvTable(headers, List.of(values, values));
        List<Pane> pages = onFx(() -> PrintPages.table("Breite Tabelle", data, AREA));
        assertEquals(1, pages.size());
        onFx(() -> {
            assertInside(pages.get(0));
            return null;
        });
        double total = Arrays.stream(PrintPages.columnWidths(data, AREA.width())).sum();
        assertEquals(AREA.width(), total, 0.5);
    }

    @Test void continuesRowsTallerThanAPageOnTheNextPage() throws Exception {
        StringBuilder headline = new StringBuilder();
        for (int i = 0; i < 1500; i++) headline.append("Schlagzeile").append(i).append(' ');
        CsvTable data = new CsvTable(List.of("Zeit", "Überschrift"),
                List.of(List.of("18.12.2026 09:30", headline.toString().trim()), List.of("18.12.2026 09:31", "Kurz")));
        List<Pane> pages = onFx(() -> PrintPages.table("Nachrichten", data, AREA));
        assertTrue(pages.size() > 1);
        List<String> printed = new ArrayList<>();
        for (String text : PrintPages.texts(pages)) {
            if (text.startsWith("Schlagzeile")) printed.addAll(Arrays.asList(text.split("\\s+")));
        }
        assertEquals(Arrays.asList(headline.toString().trim().split("\\s+")), printed);
        assertTrue(PrintPages.texts(pages).contains("Kurz"));
        onFx(() -> {
            pages.forEach(ExportPrintRenderTest::assertInside);
            return null;
        });
    }

    @Test void splitsArticlesBetweenPagesWordForWord() throws Exception {
        StringBuilder body = new StringBuilder();
        Random random = new Random(3);
        for (int paragraph = 0; paragraph < 40; paragraph++) {
            for (int word = 0; word < 60 + random.nextInt(80); word++) body.append("Wort").append(paragraph).append('_').append(word).append(' ');
            body.append("\n\n");
        }
        List<Pane> pages = onFx(() -> PrintPages.article("Synthetische Meldung", "18.12.2026 09:30  |  Testquelle", body.toString(), AREA));
        assertTrue(pages.size() > 1);
        List<String> printed = new ArrayList<>();
        for (String text : PrintPages.texts(pages)) {
            if (text.startsWith("Wort")) printed.addAll(Arrays.asList(text.split("\\s+")));
        }
        assertEquals(Arrays.asList(body.toString().trim().split("\\s+")), printed);
        onFx(() -> {
            pages.forEach(ExportPrintRenderTest::assertInside);
            return null;
        });
    }

    @Test void printsTheVisibleChartWindowInLightColoursInBothThemes() throws Exception {
        File directory = new File("build/ui-preview");
        assertTrue(directory.isDirectory() || directory.mkdirs());
        Theme initial = onFx(() -> ThemeManager.get().theme());
        try {
            List<WritableImage> metal = new ArrayList<>();
            List<WritableImage> dark = new ArrayList<>();
            List<Pane>[] pages = onFx(() -> {
                ThemeManager.get().preview(Theme.DARK);
                CandleChart chart = new CandleChart();
                chart.setDark(true);
                chart.setCaption("Synthetischer Index · Testbörse · EUR · 5 Minuten");
                chart.setPeriod(AggregationPeriod.FIVE_MINUTES);
                chart.setCandles(candles(300));
                Stage stage = new Stage();
                stage.setScene(new Scene(chart, 900, 500));
                stage.show();
                chart.requestFocus();
                chart.fireEvent(key(javafx.scene.input.KeyCode.LEFT));
                chart.fireEvent(key(javafx.scene.input.KeyCode.LEFT));
                List<Candle> visible = chart.visibleCandles();
                CandleChart copy = chart.printCopy();
                assertEquals(visible, copy.visibleCandles(), "print shows the same window");
                assertNotEquals(chart.visibleCandles().get(visible.size() - 1), candles(300).get(299), "panned away from the latest candle");
                stage.close();
                @SuppressWarnings("unchecked")
                List<Pane>[] result = new List[]{
                        PrintPages.chart("Synthetischer Index", "5 Minuten", copy, AREA),
                        PrintPages.table("Watchlist Synthetik", syntheticPositions(30), AREA)};
                return result;
            });
            for (Theme theme : List.of(Theme.METAL, Theme.DARK)) {
                List<WritableImage> target = theme == Theme.METAL ? metal : dark;
                onFx(() -> {
                    ThemeManager.get().preview(theme);
                    target.addAll(PrintPreview.render(pages[0], 1));
                    target.addAll(PrintPreview.render(pages[1], 1));
                    return null;
                });
            }
            for (int i = 0; i < metal.size(); i++) {
                assertTrue(samePixels(metal.get(i), dark.get(i)), "page " + i + " depends on the theme");
            }
            WritableImage chartPage = metal.get(0);
            assertEquals(Color.WHITE, chartPage.getPixelReader().getColor(5, (int) (chartPage.getHeight() / 2)),
                    "chart prints on white");
            write(metal.get(0), new File(directory, "print-chart.png"));
            write(metal.get(1), new File(directory, "print-table.png"));
        } finally {
            onFx(() -> {
                ThemeManager.get().preview(initial);
                return null;
            });
        }
    }

    private static javafx.scene.input.KeyEvent key(javafx.scene.input.KeyCode code) {
        return new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "", "", code,
                false, false, false, false);
    }

    private static void assertInside(Pane page) {
        new Scene(new javafx.scene.Group(page));
        page.applyCss();
        page.layout();
        for (Node child : page.getChildren()) {
            Bounds bounds = child.getBoundsInParent();
            assertTrue(bounds.getMinX() >= -0.5 && bounds.getMinY() >= -0.5
                            && bounds.getMaxX() <= AREA.width() + 0.5 && bounds.getMaxY() <= AREA.height() + 0.5,
                    child + " outside the printable area: " + bounds);
        }
    }

    private static CsvTable syntheticPositions(int count) {
        List<List<String>> rows = new ArrayList<>();
        Random random = new Random(11);
        for (int i = 0; i < count; i++) {
            rows.add(Arrays.asList("Synthetik " + i + (i % 17 == 0 ? " mit einem sehr langen Instrumentennamen, der umbricht" : ""),
                    String.valueOf(1 + random.nextInt(500)),
                    BigDecimal.valueOf(random.nextDouble() * 400).setScale(2, RoundingMode.HALF_UP).toPlainString(),
                    i % 9 == 0 ? null : BigDecimal.valueOf(random.nextDouble() * 9000).setScale(2, RoundingMode.HALF_UP).toPlainString()));
        }
        return new CsvTable(List.of("Instrument", "Menge", "Einstand", "Positionswert"), rows);
    }

    private static List<Candle> candles(int count) {
        Random random = new Random(5);
        List<Candle> candles = new ArrayList<>();
        Instant start = Instant.parse("2026-12-14T08:00:00Z");
        double price = 100;
        for (int i = 0; i < count; i++) {
            double open = price;
            double close = open + random.nextGaussian();
            candles.add(new Candle(start.plusSeconds(300L * i), decimal(open), decimal(Math.max(open, close) + 0.5),
                    decimal(Math.min(open, close) - 0.5), decimal(close), decimal(1000 + random.nextInt(9000))));
            price = close;
        }
        return candles;
    }

    private static BigDecimal decimal(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }

    private static boolean samePixels(WritableImage a, WritableImage b) {
        if (a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) return false;
        PixelReader left = a.getPixelReader();
        PixelReader right = b.getPixelReader();
        for (int y = 0; y < (int) a.getHeight(); y++) {
            for (int x = 0; x < (int) a.getWidth(); x++) if (left.getArgb(x, y) != right.getArgb(x, y)) return false;
        }
        return true;
    }

    private static void write(WritableImage image, File file) throws Exception {
        int width = (int) image.getWidth();
        int height = (int) image.getHeight();
        BufferedImage buffered = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        PixelReader reader = image.getPixelReader();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) buffered.setRGB(x, y, reader.getArgb(x, y));
        }
        ImageIO.write(buffered, "png", file);
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(30, TimeUnit.SECONDS);
    }
}
