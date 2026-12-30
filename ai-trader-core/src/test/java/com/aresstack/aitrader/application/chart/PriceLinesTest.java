package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PriceLinesTest {
    private static final Instrument SHARE = new Instrument("DEMO1", "Demo Industrie AG", "Xetra", "EUR");

    private static PriceLines.Line line(String id) {
        return new PriceLines.Line(id, PriceLines.Kind.ALARM, new BigDecimal("50"), "Alarm", true);
    }

    @Test void theChartGetsTheLinesOfEverySourceAndAFailingOneIsLeftOut() {
        PriceLines lines = new PriceLines();
        lines.register((instrument, listing) -> List.of(line("a")));
        lines.register((instrument, listing) -> { throw new IllegalStateException("weg"); });
        lines.register((instrument, listing) -> instrument.id().equals("DEMO1") ? List.of(line("b")) : List.of());
        assertEquals(List.of("a", "b"), lines.lines(SHARE, null).stream().map(shown -> shown.line().id()).toList());
        assertTrue(lines.lines(null, null).isEmpty());
    }

    @Test void theChartHearsWhenLinesComeAndGo() {
        PriceLines lines = new PriceLines();
        AtomicInteger changes = new AtomicInteger();
        var listening = lines.listen(changes::incrementAndGet);
        var source = lines.register((instrument, listing) -> List.of(line("a")));
        lines.changed();
        source.close();
        assertEquals(3, changes.get());
        assertTrue(lines.lines(SHARE, null).isEmpty());
        listening.close();
        lines.changed();
        assertEquals(3, changes.get());
    }

    @Test void aDraggedLineGoesBackToItsSource() {
        PriceLines lines = new PriceLines();
        BigDecimal[] moved = new BigDecimal[1];
        lines.register(new PriceLines.Source() {
            @Override public List<PriceLines.Line> lines(Instrument instrument, Listing listing) {
                return List.of(line("a"));
            }

            @Override public void moved(PriceLines.Line line, Instrument instrument, Listing listing, BigDecimal price) {
                moved[0] = price;
            }
        });
        PriceLines.Shown shown = lines.lines(SHARE, null).getFirst();
        shown.source().moved(shown.line(), SHARE, null, new BigDecimal("48.5"));
        assertEquals(new BigDecimal("48.5"), moved[0]);
    }
}
