package com.aresstack.aitrader.adapter.demo;

import com.aresstack.aitrader.application.port.*;
import com.aresstack.aitrader.domain.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

public final class DemoMarketData implements InstrumentSearchPort, HistoryPort, NewsPort {
    private static final Instant START = Instant.parse("2026-01-05T08:00:00Z");
    private static final List<Instrument> INSTRUMENTS = List.of(
            new Instrument("DEMO-A", "Demo Industrie AG", "Demo Xetra", "EUR"),
            new Instrument("DEMO-B", "Demo Technologie AG", "Demo Frankfurt", "EUR"));

    @Override
    public List<Instrument> search(String query) {
        String term = query.strip().toLowerCase(Locale.ROOT);
        return INSTRUMENTS.stream().filter(i ->
                (i.name() + " " + i.id() + " " + i.venue()).toLowerCase(Locale.ROOT).contains(term)).toList();
    }

    @Override
    public java.util.Optional<Instrument> resolve(String instrumentId) {
        return INSTRUMENTS.stream().filter(i -> i.id().equals(instrumentId)).findFirst();
    }

    @Override
    public List<Candle> loadCandles(Instrument instrument) {
        Random random = new Random(instrument.id().hashCode());
        List<Candle> result = new ArrayList<>();
        long open = 10000;
        for (int i = 0; i < 36; i++) {
            long close = open + random.nextInt(-80, 95);
            long high = Math.max(open, close) + random.nextInt(10, 70);
            long low = Math.min(open, close) - random.nextInt(10, 70);
            result.add(new Candle(START.plusSeconds(i * 300L), price(open), price(high),
                    price(low), price(close), random.nextInt(100, 1500)));
            open = close;
        }
        return List.copyOf(result);
    }

    private BigDecimal price(long cents) {
        return BigDecimal.valueOf(cents, 2);
    }

    @Override
    public List<NewsHeadline> loadNews() {
        return List.of(
                new NewsHeadline("DEMO-N1", START.plusSeconds(600), "Simulierte Meldung: Quartalszahlen veröffentlicht", "Demo"),
                new NewsHeadline("DEMO-N2", START, "Simulierte Meldung: Handelsstart", "Demo"));
    }
}
