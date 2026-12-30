package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.chart.PriceLines.Kind;
import com.aresstack.aitrader.application.chart.PriceLines.Line;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.aresstack.aitrader.application.product.ProductWorld.*;
import static org.junit.jupiter.api.Assertions.*;

class ProductLinesTest {
    private final ProductWorld world = new ProductWorld();
    private final PriceLines charts = new PriceLines();
    private final ProductMemory memory = ProductMemory.forgetful();
    private List<InstrumentRef> watched = List.of();
    private final List<String> told = new ArrayList<>();
    private BigDecimal dollar = new BigDecimal("0.8");
    private Instant now = NOW;
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };
    private final CurrencyRates rates = new CurrencyRates() {
        @Override public Optional<ExchangeRate> rate(String from, String to) {
            if (from.equals(to)) return CurrencyRates.none().rate(from, to);
            return Optional.ofNullable(dollar).map(value -> new ExchangeRate(from, to, value, ExchangeRate.Kind.QUOTED, null, NOW, "Test", DataQuality.LIVE));
        }
        @Override public Optional<ExchangeRate> rateOn(String from, String to, LocalDate day) { return rate(from, to); }
        @Override public String missing(String from, String to) { return ""; }
        @Override public Subscription onChange(Runnable listener) { return () -> { }; }
    };

    @BeforeEach void trading() {
        world.tradedNow();
        world.curve = straight(world.links.get("DEMO-W").terms().orElseThrow());
    }

    private ProductLines lines() {
        ProductLines lines = new ProductLines(world.service, world.situations(clock), Holdings.of(world.data), () -> watched, rates, charts, memory, world.environment(clock));
        charts.register(lines);
        return lines;
    }

    /** Asks as a chart does: once more after everything has been worked out. */
    private List<String> shown(ProductLines lines, Listing venue) {
        lines.lines(SHARE, venue);
        return lines.lines(SHARE, venue).stream().map(line -> line.label() + " @ " + line.price().stripTrailingZeros().toPlainString()).toList();
    }

    @Test void theMarksOfAHeldProductStandInTheChartOfTheShare() {
        world.holds("DEMO-W", "300", "1.00");
        ProductLines lines = lines();
        assertEquals(List.of("Basispreis"), lines.lines(SHARE, HOME).stream().map(Line::label).toList(), "what the terms say is there at once");
        assertEquals(List.of("Basispreis @ 110", "Gewinnschwelle am 19.06. @ 120"), shown(lines, HOME));
        assertEquals(List.of(Kind.STRIKE, Kind.BREAK_EVEN), lines.lines(SHARE, HOME).stream().map(Line::kind).toList());
        assertEquals(List.of(), lines.lines(WARRANT, WARRANT_VENUE), "the product's own chart has other prices");
    }

    @Test void inAChartInEurosTheyStandInEuros() {
        world.holds("DEMO-W", "300", "1.00");
        ProductLines lines = lines();
        assertEquals(List.of("Basispreis 110,00 $ @ 88", "Gewinnschwelle am 19.06. 120,00 $ @ 96"), shown(lines, GERMANY));
        dollar = null;
        assertEquals(List.of(), shown(lines, GERMANY), "without a rate no line is better than a wrong one");
    }

    @Test void theProductLookedAtLastIsShownToo() {
        world.links.put("DEMO-X", call(product("DEMO-X", "Demo Call", "DEMOX1"), "130"));
        ProductLines lines = lines();
        assertEquals(List.of(), shown(lines, HOME), "a product nobody holds or looks at");
        lines.look(WARRANT);
        assertEquals(List.of("Basispreis @ 110", "Gewinnschwelle am 19.06. bei Kauf jetzt @ 122.2"), shown(lines, HOME));
        lines.look(world.links.get("DEMO-X").instrument());
        assertEquals("Basispreis @ 130", shown(lines, HOME).getFirst());
        world.holds("DEMO-W", "300", "1.00");
        assertEquals(List.of("DEMOW1: Basispreis", "DEMOX1: Basispreis"),
                lines.lines(SHARE, HOME).stream().filter(line -> line.kind() == Kind.STRIKE).map(Line::label).toList());
        lines.look(SHARE);
        assertEquals(2, lines.shown(SHARE).size(), "a share is not a product");
    }

    @Test void aWatchedProductIsOfferedButNotDrawn() {
        world.links.put("DEMO-X", call(product("DEMO-X", "Demo Call", "DEMOX1"), "130"));
        ProductLines lines = lines();
        assertEquals(List.of(), lines.own(SHARE), "a search has shown them once, that is all");
        watched = List.of(InstrumentRef.of(SHARE), InstrumentRef.ofWkn("DEMOX1", ""));
        assertEquals(List.of(world.links.get("DEMO-X")), lines.own(SHARE));
        assertEquals(List.of(), lines.shown(SHARE));
        lines.show(world.links.get("DEMO-X"), true);
        assertEquals(List.of(world.links.get("DEMO-X")), lines.shown(SHARE));
    }

    @Test void whatIsSwitchedOffByHandStaysOff() {
        world.holds("DEMO-W", "300", "1.00");
        ProductLines lines = lines();
        assertEquals(1, lines.shown(SHARE).size());
        lines.show(world.links.get("DEMO-W"), false);
        assertEquals(List.of(), shown(lines, HOME));
        assertEquals(Map.of("DEMOW1", false), memory.current().marks());
        lines.show(world.links.get("DEMO-W"), true);
        assertEquals(2, shown(lines, HOME).size());
    }

    @Test void aProductLeavesTheChartWithItsLastDay() {
        world.holds("DEMO-W", "300", "1.00");
        ProductLines lines = lines();
        now = Instant.parse("2026-06-19T21:00:00Z");
        assertEquals(1, lines.shown(SHARE).size());
        now = Instant.parse("2026-06-20T06:00:00Z");
        assertEquals(List.of(), lines.shown(SHARE), "nothing but the day has changed");
    }

    @Test void aKnockOutHasOneLineForStrikeAndBarrier() {
        ProductLink turbo = link(WARRANT, terms(WARRANT, ProductType.TURBO_LONG, "80", "80", null));
        world.links.put("DEMO-W", turbo);
        world.curve = straight(turbo.terms().orElseThrow());
        world.holds("DEMO-W", "300", "1.00");
        assertEquals(List.of("Knock-out @ 80", "Gewinnschwelle @ 90"), shown(lines(), HOME));
        world.quotes.put("NAS", quote(HOME, "79", "79", "79", DataQuality.LIVE, NOW));
        assertEquals(List.of(), shown(lines(), HOME), "nothing is left of it");
    }

    @Test void aStopOnTheProductStandsWhereTheShareBringsItThere() {
        world.holds("DEMO-W", "300", "1.00");
        List<Line> own = List.of(new Line("s", Kind.STOP, new BigDecimal("1.50"), "", true), new Line("o", Kind.ORDER, new BigDecimal("2.50"), "Verkauf 2,50", true),
                new Line("i", Kind.IDEA, new BigDecimal("3"), "", false));
        charts.register(new PriceLines.Source() {
            @Override public List<Line> lines(Instrument instrument, Listing listing) {
                return instrument.id().equals("DEMO-W") ? own : List.of();
            }
            @Override public void moved(Line line, Instrument instrument, Listing listing, BigDecimal price) {
                told.add(line.id() + " " + instrument.id() + " " + listing.id().value() + " " + price);
            }
        });
        ProductLines lines = lines();
        assertEquals(List.of("Basispreis @ 110", "Gewinnschwelle am 19.06. @ 120", "Schein: Stopp 1,50 € @ 95", "Schein: Verkauf 2,50 @ 105"), shown(lines, HOME));
        List<Line> drawn = lines.lines(SHARE, HOME);
        assertTrue(drawn.get(2).movable());
        assertFalse(drawn.get(3).movable(), "an order is changed where its price stands");
        lines.moved(drawn.get(2), SHARE, HOME, new BigDecimal("97"));
        lines.moved(lines.lines(SHARE, GERMANY).get(2), SHARE, GERMANY, new BigDecimal("80"));
        assertEquals(List.of("s DEMO-W DEMO-W.STU 1.70", "s DEMO-W DEMO-W.STU 2.00"), told);
    }

    @Test void whileThereAreNoPricesTheMarksStayWhereTheyAre() {
        world.holds("DEMO-W", "300", "1.00");
        ProductLines lines = lines();
        List<String> before = shown(lines, HOME);
        assertEquals(2, before.size());
        world.quotes.clear();
        now = now.plusSeconds(120);
        assertEquals(before, shown(lines, HOME), "the connection is down for a moment");
        world.positions = List.of();
        world.holds("DEMO-W", "200", "1.00");
        assertEquals(List.of("Basispreis @ 110"), shown(lines, HOME), "for what is held now nothing is known yet");
        world.tradedNow();
        now = now.plusSeconds(120);
        assertEquals(before, shown(lines, HOME));
    }

    @Test void theChartsAreAskedAgainOnlyWhenSomethingIsDifferent() {
        world.holds("DEMO-W", "300", "1.00");
        ProductLines lines = lines();
        int[] changes = {0};
        charts.listen(() -> changes[0]++);
        lines.lines(SHARE, HOME);
        assertEquals(1, changes[0], "the break-even has arrived");
        int valued = world.valued.size();
        for (int k = 0; k < 20; k++) lines.lines(SHARE, HOME);
        assertEquals(valued, world.valued.size(), "nothing is worked out twice within a minute");
        now = NOW.plusSeconds(61);
        lines.lines(SHARE, HOME);
        assertEquals(valued + 1, world.valued.size());
        assertEquals(1, changes[0], "the same marks as before");
        world.positions = List.of();
        world.holds("DEMO-W", "300", "2.00");
        assertEquals("Gewinnschwelle am 19.06. @ 130", shown(lines, HOME).get(1), "bought more, paid more");
        world.links.put("DEMO-W", call(WARRANT, "115"));
        world.linked.accept(world.links.get("DEMO-W"));
        assertEquals("Basispreis @ 115", shown(lines, HOME).getFirst());
    }
}
