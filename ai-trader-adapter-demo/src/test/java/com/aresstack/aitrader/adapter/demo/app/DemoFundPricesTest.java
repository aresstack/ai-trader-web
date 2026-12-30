package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket.Course.Day;
import com.aresstack.aitrader.application.research.etf.EtfCatalog;
import com.aresstack.aitrader.application.research.etf.EtfPositions;
import com.aresstack.aitrader.domain.research.etf.EtfArea;
import com.aresstack.aitrader.domain.research.etf.EtfFund;
import com.aresstack.aitrader.domain.research.etf.EtfProduct.Distribution;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DemoFundPricesTest {
    private static final LocalDate TODAY = DemoFundPrices.REFERENCE, YEAR_AGO = TODAY.minusYears(1);

    private static DemoEtfs.Fund fund(String id) {
        return DemoEtfs.all().stream().filter(fund -> fund.instrument().id().equals(id)).findFirst().orElseThrow();
    }

    private static List<Day> days(String id, LocalDate from) {
        return new DemoFundPrices(fund(id)).days(from, TODAY);
    }

    private static double change(String id) {
        List<Day> days = days(id, YEAR_AGO);
        return 100 * (days.getLast().close() / days.getFirst().close() - 1);
    }

    @Test void everyFundStandsAtItsPriceAndHasADayForEachDayOfTheExchange() {
        for (DemoEtfs.Fund fund : DemoEtfs.all()) {
            List<Day> days = new DemoFundPrices(fund).days(YEAR_AGO, TODAY);
            double open = Double.parseDouble(fund.open());
            assertEquals(open, days.getLast().close(), open * 0.002, fund.instrument().name());
            assertTrue(days.size() > 245 && days.size() < 262, fund.instrument().name() + " " + days.size());
            for (Day day : days) {
                assertTrue(day.low() <= Math.min(day.open(), day.close()) && day.high() >= Math.max(day.open(), day.close()) && day.volume() > 0, fund.instrument().name() + " " + day);
            }
        }
    }

    @Test void fundsOnOneIndexDriftApartByWhatTheyChargeAndPayOut() {
        // 0.20 % and 0.06 % of extra earnings against 0.15 % and 0.12 %
        assertEquals(0.11, change("DEMO-ETF4") - change("DEMO-ETF1"), 0.12);
        double paid = change("DEMO-ETF1") - change("DEMO-ETF2");
        assertTrue(paid > 1.2 && paid < 2.2, "the fund that pays out 1.6 % a year falls behind by about that: " + paid);
        assertTrue(Math.abs(change("DEMO-ETF31") - change("DEMO-ETF37")) > 0.5, "another index has another course");
    }

    @Test void theSameDayIsTheSameWhateverIsAskedFor() {
        List<Day> all = days("DEMO-ETF6", TODAY.minusYears(3)), few = days("DEMO-ETF6", TODAY.minusDays(20));
        assertFalse(few.isEmpty());
        assertEquals(all.subList(all.size() - few.size(), all.size()), few);
    }

    @Test void aYoungFundHasNoPricesFromBeforeItsStart() {
        LocalDate start = fund("DEMO-ETF8").since();
        assertEquals(start, days("DEMO-ETF8", LocalDate.of(2015, 1, 2)).getFirst().day());
        assertEquals(LocalDate.of(2015, 1, 2), days("DEMO-ETF1", LocalDate.of(2010, 1, 1)).getFirst().day());
    }

    @Test void theScreenerFindsFundsToCompareInEveryAreaOfTheDemo() {
        EtfCatalog catalog = DemoEtfs.catalog();
        EtfPositions positions = DemoEtfs.positions();
        assertEquals(DemoEtfs.all().size(), catalog.all().size());
        assertTrue(catalog.areas().containsAll(List.of(EtfArea.WORLD, EtfArea.USA, EtfArea.EUROZONE, EtfArea.EMERGING, EtfArea.DIVIDENDS, EtfArea.GOLD, EtfArea.MONEY_MARKET)));
        assertEquals(18, catalog.areas().size());
        Set<String> withPositions = new HashSet<>();
        for (EtfArea area : catalog.areas()) {
            List<EtfFund> funds = catalog.in(area);
            assertTrue(funds.size() >= 2, area.label());
            for (int i = 1; i < funds.size(); i++) {
                assertTrue(funds.get(i - 1).size().amount().compareTo(funds.get(i).size().amount()) >= 0, area.label() + " lists the largest first");
            }
            for (EtfFund fund : funds) {
                assertTrue(fund.company().isPresent() && !fund.shortName().contains("UCITS"), fund.shortName());
                positions.of(fund).ifPresent(inside -> {
                    withPositions.add(area.name());
                    assertTrue(inside.largest().size() >= 3 && inside.largest().size() <= Math.min(10, inside.members()), fund.index() + " " + inside.largest().size());
                    for (int i = 1; i < inside.largest().size(); i++) assertTrue(inside.largest().get(i - 1).weight() >= inside.largest().get(i).weight());
                    assertTrue(inside.share() > 5 && inside.share() < 100.1, fund.index() + " " + inside.share());
                });
            }
        }
        assertEquals(15, withPositions.size(), "every area but emerging markets, gold and the money market: " + withPositions);
        long comparable = catalog.in(EtfArea.WORLD).stream().filter(fund -> fund.index().equals("Demo MSCI World") && fund.distribution() == Distribution.ACCUMULATING).count();
        assertEquals(3, comparable, "enough funds on one index to tell how far each of them is from it");
        assertTrue(catalog.indexCourse(catalog.in(EtfArea.EUROZONE).getFirst()).isPresent());
    }
}
