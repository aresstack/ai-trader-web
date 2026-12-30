package demo.ui.fx.trading;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.cost.CostModule;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.VolumeOperator;
import demo.ui.fx.Theme;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static demo.ui.fx.trading.FxHarness.onFx;
import static demo.ui.fx.trading.TradePlanFeeCaseTest.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the order ticket, the news list and the depot hand over to the trading system. */
class TradingHandOverTest {
    @TempDir Path home;

    @Test void theOrderTicketNamesFeeFreePiecesAndRemainder() {
        TradingTestDesk.Data data = new TradingTestDesk.Data();
        data.holdReferencePosition("1000");
        TradingDesk desk = TradingTestDesk.desk(data, new FixtureCostPlanning(TradingFixtures.tariff()), new TradingTestDesk.Plans());

        String small = OrderTicketNote.describe(desk, TradingTestDesk.PRODUCT, TradingFixtures.PRODUCT_LISTING, OrderDraft.Side.SELL,
                OrderDraft.Type.LIMIT, new BigDecimal("400"), new BigDecimal("840.00"), null);
        assertTrue(small.contains("Gebühr laut Preisliste: 3,90 €"), small);
        assertTrue(small.contains("1.000 Stück, 0 reserviert, 1.000 frei"), small);
        assertTrue(small.contains("Danach frei: 600 Stück."), small);

        String free = OrderTicketNote.describe(desk, TradingTestDesk.PRODUCT, TradingFixtures.PRODUCT_LISTING, OrderDraft.Side.SELL,
                OrderDraft.Type.LIMIT, new BigDecimal("500"), new BigDecimal("1060.00"), null);
        assertTrue(free.contains("Gebühr laut Preisliste: 0,00 €"), free);

        String tooMany = OrderTicketNote.describe(desk, TradingTestDesk.PRODUCT, TradingFixtures.PRODUCT_LISTING, OrderDraft.Side.SELL,
                OrderDraft.Type.LIMIT, new BigDecimal("1200"), new BigDecimal("2520.00"), null);
        assertTrue(tooMany.contains("Es fehlen 200 freie Stück"), tooMany);
    }

    @Test void anOrderInDollarsNamesTheFeeInTheMoneyItIsChargedIn() {
        Listing dollars = new Listing(new ListingId("DEMO-DC1.DEMO-NY"), "DEMO-DC1", TradingFixtures.PRODUCT_LISTING.exchangeId(), "Demo New York",
                "USD", BigDecimal.ONE);
        TradingDesk desk = TradingTestDesk.desk(new TradingTestDesk.Data(),
                CostModule.create(TradingTestDesk.environment(), TradingFixtures::tariff, new DollarRate()), new TradingTestDesk.Plans());

        String note = OrderTicketNote.describe(desk, TradingTestDesk.PRODUCT, dollars, OrderDraft.Side.SELL, OrderDraft.Type.LIMIT,
                new BigDecimal("400"), new BigDecimal("840.00"), Money.of("672.00", "EUR"));
        assertTrue(note.startsWith("Gebühr laut Preisliste: 3,90 €"), note);

        // Nobody knows the account's currency: the fee is stated in the one of the order.
        String converted = OrderTicketNote.describe(desk, TradingTestDesk.PRODUCT, dollars, OrderDraft.Side.SELL, OrderDraft.Type.LIMIT,
                new BigDecimal("400"), new BigDecimal("840.00"), null);
        assertTrue(converted.startsWith("Gebühr laut Preisliste: 4,88 USD"), converted);
    }

    /** One euro is 1.25 dollars on every day. */
    private static final class DollarRate implements CurrencyRates {
        @Override public Optional<ExchangeRate> rate(String from, String to) {
            return rateOn(from, to, LocalDate.of(2026, 3, 2));
        }

        @Override public Optional<ExchangeRate> rateOn(String from, String to, LocalDate day) {
            BigDecimal value = from.equals(to) ? BigDecimal.ONE : new BigDecimal(from.equals("EUR") ? "1.25" : "0.8");
            return Optional.of(new ExchangeRate(from, to, value, ExchangeRate.Kind.REFERENCE, day, TradingFixtures.NOW, "Testkurs", DataQuality.FIXTURE));
        }

        @Override public String missing(String from, String to) {
            return "";
        }

        @Override public Subscription onChange(Runnable listener) {
            return () -> { };
        }
    }

    @Test void anUnconfirmedTariffAndAMissingDeskNeverReadAsFree() {
        TradingTestDesk.Data data = new TradingTestDesk.Data();
        TradingDesk unverified = TradingTestDesk.desk(data, new FixtureCostPlanning(TradingFixtures.tariff(VolumeOperator.GTE, false)),
                new TradingTestDesk.Plans());
        String note = OrderTicketNote.describe(unverified, TradingTestDesk.PRODUCT, TradingFixtures.PRODUCT_LISTING, OrderDraft.Side.BUY,
                OrderDraft.Type.LIMIT, new BigDecimal("500"), new BigDecimal("1060.00"), null);
        assertTrue(note.startsWith("Gebühr laut Preisliste: unbekannt"), note);

        String none = OrderTicketNote.describe(TradingDesk.unavailable(), TradingTestDesk.PRODUCT, TradingFixtures.PRODUCT_LISTING,
                OrderDraft.Side.SELL, OrderDraft.Type.LIMIT, new BigDecimal("500"), new BigDecimal("1060.00"), null);
        assertTrue(note.contains("unbekannt") && none.contains("unbekannt"), none);
        assertTrue(!none.contains("0,00"), none);
        assertEquals("", OrderTicketNote.describe(null, null, null, null, null, null, null, null));
    }

    @Test void venuesAreListedByNetProceedsAndAnUnknownOneIsNotRanked() {
        com.aresstack.aitrader.application.trading.cost.CostPlanning costs = com.aresstack.aitrader.application.trading.cost.CostModule
                .create(TradingTestDesk.environment(), com.aresstack.aitrader.adapter.local.cost.CostStorage.tariffs(home.resolve("trading")));
        com.aresstack.aitrader.domain.Listing other = new com.aresstack.aitrader.domain.Listing(
                new com.aresstack.aitrader.domain.ListingId("DEMO-DC1.DEMO-FRA"), "DEMO-DC1", "DEMO-FRA", "Demo Frankfurt", "EUR", BigDecimal.ONE);
        List<com.aresstack.aitrader.domain.trading.cost.VenueProceeds> rows = com.aresstack.aitrader.application.trading.cost.VenueComparison
                .forSale(costs, List.of(TradingFixtures.quote(other, "2.13", "2.15"),
                        TradingFixtures.quote(TradingFixtures.PRODUCT_LISTING, "2.12", "2.14")), new BigDecimal("500"),
                        TradingFixtures.ISSUER, "WARRANT", TradingFixtures.NOW);
        List<String> lines = rows.stream().map(ExitPlanView::venueLine).toList();
        assertEquals(2, lines.size(), lines.toString());
        // The venue with the tariff rule wins although the other one bids a cent more but has no known fee.
        assertTrue(lines.get(0).contains("Demo Stuttgart") && lines.get(0).contains("1.060,00 € nach Gebühren"), lines.toString());
        assertTrue(lines.get(1).startsWith("– Demo Frankfurt") && lines.get(1).contains("Gebühr nicht bekannt"), lines.toString());
    }

    @EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
    @Test void aMessageBecomesTheStartOfANewThesis() throws Exception {
        TradingTestDesk.Data data = new TradingTestDesk.Data();
        TradingDesk desk = TradingTestDesk.desk(data, new FixtureCostPlanning(TradingFixtures.tariff()), new TradingTestDesk.Plans());
        try (FxHarness fx = FxHarness.create(home, desk, Map.of(TradingTestDesk.UNDERLYING, List.of(TradingFixtures.UNDERLYING_LISTING)))) {
            TradePlanView view = onFx(() -> new TradePlanView(fx.context, fx.workspace));
            fx.show(view, Theme.DARK, 900, 700);
            onFx(() -> {
                TradingActions.planFor(fx.context, fx.workspace, TradingTestDesk.UNDERLYING, TradingFixtures.UNDERLYING_LISTING,
                        "Demo-Meldung: Auftragseingang unter Erwartung", "Demo-Agentur", TradingFixtures.NOW);
                return null;
            });
            onFx(() -> {
                assertEquals("Demo Industrie AG – Handelsplan", view.titleProperty().getValue());
                assertEquals("Demo-Meldung: Auftragseingang unter Erwartung", text(view, "#plan-idea"));
                view.details().turnTo(PlanDetails.Page.REASONS);
                assertEquals("Demo-Agentur", text(view, "#plan-source"));
                assertEquals("02.03.2026", text(view, "#plan-published"));
                // The message is a suggestion: nothing is kept until the user saves it.
                assertTrue(desk.plans().plans().isEmpty());
                view.close();
                return null;
            });
        }
    }

    @EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
    @Test void aConfirmationIsDrawnAsItsOwnMarkOnTheChart() throws Exception {
        FxHarness.startToolkit();
        java.util.List<com.aresstack.aitrader.domain.Candle> candles = new java.util.ArrayList<>();
        java.time.Instant start = java.time.Instant.parse("2026-02-02T08:00:00Z");
        for (int day = 0; day < 20; day++) {
            BigDecimal close = new BigDecimal(100 + day);
            candles.add(new com.aresstack.aitrader.domain.Candle(start.plus(java.time.Duration.ofDays(day)), close.subtract(BigDecimal.ONE),
                    close.add(BigDecimal.ONE), close.subtract(new BigDecimal("2")), close, BigDecimal.TEN));
        }
        long marked = onFx(() -> {
            demo.ui.fx.chart.CandleChart chart = new demo.ui.fx.chart.CandleChart();
            chart.setPeriod(com.aresstack.aitrader.domain.AggregationPeriod.ONE_DAY);
            chart.setCandles(candles);
            javafx.stage.Stage stage = new javafx.stage.Stage();
            stage.setScene(new javafx.scene.Scene(chart, 900, 520));
            stage.show();
            chart.layout();
            long before = pixels(chart.snapshot(null, null));
            chart.setSignalMarks(List.of(new demo.ui.fx.chart.CandleChart.SignalMark(start.plus(java.time.Duration.ofDays(10)).plusSeconds(30_000),
                    new BigDecimal("110"), true, "S1")));
            chart.layout();
            javafx.scene.image.WritableImage image = chart.snapshot(null, null);
            demo.ui.fx.UiPreview.write(chart, "chart-signal-mark.png");
            stage.close();
            return pixels(image) - before;
        });
        assertTrue(marked > 10, "the confirmation mark is drawn in its own colour: " + marked);
    }

    /** Pixels in the colour of an entry confirmation. */
    private static long pixels(javafx.scene.image.WritableImage image) {
        javafx.scene.paint.Color wanted = javafx.scene.paint.Color.web("#3fb0ff");
        long count = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                javafx.scene.paint.Color colour = image.getPixelReader().getColor(x, y);
                if (Math.abs(colour.getRed() - wanted.getRed()) + Math.abs(colour.getGreen() - wanted.getGreen())
                        + Math.abs(colour.getBlue() - wanted.getBlue()) < 0.12) count++;
            }
        }
        return count;
    }
}
