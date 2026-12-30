package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.application.insider.InsiderDeals;
import com.aresstack.aitrader.application.insider.InsiderLedger;
import com.aresstack.aitrader.application.insider.InsiderPeriod;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;
import com.aresstack.aitrader.domain.insider.InsiderTransactionType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The invented American insiders: written like real reports, at the prices of the demo, and never from the future. */
class DemoUsInsidersTest {
    private static final Instant NOW = Instant.parse("2026-03-02T15:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 2);

    private static List<InsiderTransaction> reports(String symbol, Instant now) {
        return new DemoInsiderTrades(Clock.fixed(now, ZoneId.of("UTC"))).load(symbol, Set.of());
    }

    private static String said(String symbol) {
        return InsiderDeals.of(new InsiderLedger(reports(symbol, NOW)).records(), TODAY).tally(InsiderPeriod.QUARTER.from(TODAY), InsiderPeriod.QUARTER.span()).text();
    }

    @Test void theCompaniesHaveDifferentStories() {
        assertTrue(said("ARVX").matches("In 90 Tagen haben 3 Insider für zusammen .* \\$ gekauft, einer hat für .* \\$ verkauft\\. Ein Verkauf ist angekündigt"), said("ARVX"));
        assertTrue(said("QNDL").matches("In 90 Tagen haben 3 Insider für zusammen .* \\$ gekauft, niemand hat verkauft"), said("QNDL"));
        assertTrue(said("NBSC").matches("In 90 Tagen haben 3 Insider für zusammen .* \\$ verkauft, niemand hat gekauft"), said("NBSC"));
        assertEquals("In 90 Tagen hat kein Insider gekauft oder verkauft", said("LMOD"));
    }

    @Test void everyReportIsPublicRepeatableAndLeadsNowhere() {
        for (DemoUsCompanies.Share share : DemoUsCompanies.shares()) {
            String symbol = share.company().instrument().symbol();
            // A Sunday and the middle of a night do no harm either.
            for (Instant now : List.of(NOW, Instant.parse("2026-12-27T03:00:00Z"))) {
                List<InsiderTransaction> lines = reports(symbol, now);
                assertFalse(lines.isEmpty(), symbol);
                assertEquals(lines, reports(symbol, now), "repeatable");
                assertEquals(lines.size(), lines.stream().map(line -> line.filingId() + "#" + line.line()).distinct().count(), symbol);
                for (InsiderTransaction line : lines) {
                    assertFalse(line.publishedAt().isAfter(now), symbol + " " + line);
                    assertTrue(line.sourceUrl().startsWith("demo://"));
                    assertEquals("USD", line.currency());
                    assertTrue(line.shares().signum() > 0, line.toString());
                    assertTrue(line.sharesAfter() == null || line.sharesAfter().signum() >= 0, line.toString());
                }
            }
        }
    }

    @Test void whoeverTradesPaysThePriceOfThatDayAndTheSharesAddUp() {
        DemoUsCompanies.Share share = DemoUsCompanies.shares().getFirst();
        List<InsiderTransaction> bought = reports("ARVX", NOW).stream().filter(line -> line.type() == InsiderTransactionType.PURCHASE && line.personId().endsWith("FINANCE")).toList();
        assertEquals(3, bought.size(), "one order in three parts");
        assertEquals(1, bought.stream().map(InsiderTransaction::filingId).distinct().count());
        double close = DemoUsPrices.course(share).days(bought.getFirst().transactionDate(), bought.getFirst().transactionDate()).getFirst().close();
        for (InsiderTransaction part : bought) assertEquals(close, part.price().doubleValue(), close * 0.01);
        BigDecimal first = bought.getFirst().sharesAfter().subtract(bought.getFirst().shares());
        BigDecimal all = bought.stream().map(InsiderTransaction::shares).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(first.add(all), bought.getLast().sharesAfter());
    }
}
