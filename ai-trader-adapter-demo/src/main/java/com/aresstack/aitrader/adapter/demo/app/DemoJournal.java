package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.journal.JournalExecution;
import com.aresstack.aitrader.domain.journal.JournalExecution.Kind;
import com.aresstack.aitrader.domain.journal.JournalNote;
import com.aresstack.aitrader.domain.journal.JournalProduct;
import com.aresstack.aitrader.domain.trading.InstrumentRef;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Finished trades of the demo depot, so its trading journal has something to tell: bought and sold at the prices the demo's
 * charts show for those days, by somebody who sells winners early and holds on to losers.
 */
public final class DemoJournal {
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final BigDecimal FEE = new BigDecimal("9.90");

    /**
     * @param bought trading days before today, give or take a few: the day is taken from the charts so that it ends as told
     * @param gain   sold soon with a gain, or held on to with a loss
     * @param stop   percent below the purchase; 0 for none
     */
    private record Deal(int bought, boolean gain, String instrument, int euros, double stop, LocalTime time, String why, String lesson) {
    }

    /** The two days of a deal, as positions in the candles. */
    private record Days(int in, int out) {
    }

    private static final LocalTime EARLY = LocalTime.of(9, 5), NOON = LocalTime.of(11, 20), LATE = LocalTime.of(15, 45);
    private static final List<Deal> DEALS = List.of(
            new Deal(39, true, "DEMO-B", 5000, 1, NOON, "Rücksetzer im Aufwärtstrend", "Mit Plan bin ich ruhig geblieben."),
            new Deal(38, false, "DEMO-E", 4000, 0, EARLY, "Tipp aus einem Börsenbrief", ""),
            new Deal(36, true, "DEMO-D", 4500, 1, NOON, "Quartalszahlen über den Erwartungen", ""),
            new Deal(34, false, "DEMO-H", 4000, 0, EARLY, "Bauchgefühl", "Ohne Stopp habe ich viel zu lange gehofft."),
            new Deal(32, true, "DEMO-K", 5000, 1.5, LATE, "Rücksetzer auf die 50-Tage-Linie", ""),
            new Deal(30, false, "DEMO-F", 5000, 0.5, NOON, "Ausbruch über das Hoch vom Januar", "Den Stopp nicht verschieben, er war richtig."),
            new Deal(28, false, "DEMO-J", 4000, 0, EARLY, "Wollte den Anstieg nicht verpassen", ""),
            new Deal(26, true, "DEMO-B", 5000, 1, NOON, "Rücksetzer, Trend noch heil", ""),
            new Deal(24, false, "DEMO-H", 4000, 0, EARLY, "Tipp von einem Kollegen", ""),
            new Deal(22, true, "DEMO-D", 4500, 1, LATE, "Ausbruch nach langer Pause", ""),
            new Deal(20, true, "DEMO-K", 5000, 1.5, NOON, "Rücksetzer nach guten Zahlen", "Zu früh verkauft, danach lief es weiter."),
            new Deal(17, false, "DEMO-E", 4000, 0, EARLY, "Bauchgefühl", ""),
            new Deal(14, true, "DEMO-F", 5000, 1, NOON, "Rücksetzer im Aufwärtstrend", ""),
            new Deal(12, true, "DEMO-J", 4500, 1, LATE, "Nachricht über einen Großauftrag", ""));

    private final Clock clock;
    private List<JournalExecution> executions;
    private final Map<String, JournalNote> notes = new LinkedHashMap<>();

    public DemoJournal(Clock clock) {
        this.clock = clock;
    }

    /** By the id the journal gives the trade. */
    public synchronized Map<String, JournalNote> notes() {
        executions();
        return Map.copyOf(notes);
    }

    public synchronized List<JournalExecution> executions() {
        if (executions != null) return executions;
        DemoAppMarket market = new DemoAppMarket(new DemoMarket(clock), clock);
        DemoPast past = new DemoPast(market, clock);
        List<JournalExecution> lines = new ArrayList<>();
        String book = TradingFixtures.ACCOUNT.value();
        for (Deal deal : DEALS) {
            Instrument instrument = market.resolve(deal.instrument()).orElseThrow();
            List<Candle> days = past.days(instrument);
            Days chosen = days(days, deal);
            if (chosen == null) continue;
            int in = chosen.in(), out = chosen.out();
            BigDecimal entry = days.get(in).close();
            BigDecimal pieces = BigDecimal.valueOf(deal.euros()).divide(entry, 0, RoundingMode.HALF_UP).max(BigDecimal.ONE), exit = days.get(out).close();
            BigDecimal stop = deal.stop() == 0 ? null : entry.multiply(BigDecimal.valueOf(100 - deal.stop())).movePointLeft(2).setScale(2, RoundingMode.HALF_UP);
            LocalDate bought = LocalDate.ofInstant(days.get(in).time(), ZONE), sold = LocalDate.ofInstant(days.get(out).time(), ZONE);
            InstrumentRef paper = InstrumentRef.of(instrument);
            String id = "demo-journal-" + deal.bought();
            lines.add(new JournalExecution(id + "-in", book, paper, JournalProduct.SHARE, Kind.BUY, bought.atTime(deal.time()).atZone(ZONE).toInstant(), true, pieces, entry, "EUR",
                    entry.multiply(pieces), FEE, "", stop, null));
            lines.add(new JournalExecution(id + "-out", book, paper, JournalProduct.SHARE, Kind.SALE, sold.atTime(16, 30).atZone(ZONE).toInstant(), true, pieces, exit, "EUR",
                    exit.multiply(pieces), FEE, "", null, null));
            notes.put(book + "/" + (paper.wkn().isEmpty() ? paper.isin().isEmpty() ? paper.instrumentId() : paper.isin() : paper.wkn()) + "/" + bought,
                    new JournalNote(deal.why(), deal.lesson(), null, null, null));
        }
        return executions = List.copyOf(lines);
    }

    /** Near the wanted day, the purchase and sale the charts reward or punish most. */
    private static Days days(List<Candle> days, Deal deal) {
        Days best = null;
        double most = 0;
        int around = days.size() - deal.bought();
        for (int in = Math.max(0, around - 2); in <= Math.min(days.size() - 2, around + 2); in++) {
            for (int out = in + (deal.gain() ? 1 : 5); out <= Math.min(days.size() - 1, in + (deal.gain() ? 3 : 9)); out++) {
                double change = days.get(out).close().doubleValue() / days.get(in).close().doubleValue() - 1, wanted = deal.gain() ? change : -change;
                if (best != null && wanted <= most) continue;
                best = new Days(in, out);
                most = wanted;
            }
        }
        return best;
    }
}
