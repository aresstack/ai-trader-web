package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketIndex;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** An invented small stock market: an American index with chip makers and banks, a German one, and their prices. */
final class Market implements DailyHistory {
    static final Instant AT = Instant.parse("2026-03-04T18:00:00Z");
    static final String SP500 = "US6488151084", DAX = "DE0008469008";
    static final String CHIP = "US0000000010", CHIP_B = "US0000000028", CHIP_C = "US0000000036", CHIP_D = "US0000000044", IRISH_CHIP = "IE0000000050",
            BANK = "US0000000069", GERMAN_CHIP = "DE0000000077", GERMAN_CAR = "DE0000000085";

    private static final List<IndexMember> AMERICANS = List.of(member(CHIP, "Demo Chip Corp"), member(CHIP_B, "Beta Silicon"), member(CHIP_C, "Gamma Wafer"),
            member(CHIP_D, "Delta Logic"), member(IRISH_CHIP, "Emerald Devices"), member(BANK, "First Demo Bank"));
    private static final List<IndexMember> GERMANS = List.of(member(GERMAN_CHIP, "Demo Halbleiter AG"), member(GERMAN_CAR, "Demo Auto AG"));

    static final CompanyDirectory DIRECTORY = CompanyDirectory.parse(List.of("# Kopf",
            CHIP + "\tHalbleiter\tEntwickelt Chips für Rechenzentren.", CHIP_B + "\tHalbleiter", CHIP_C + "\tHalbleiter\t", CHIP_D + "\tHalbleiter",
            IRISH_CHIP + "\tHalbleiter", GERMAN_CHIP + "\tHalbleiter", BANK + "\tBanken", GERMAN_CAR + "\tAutohersteller", "zu kurz"));
    static final MarketMap MAP = map();

    final Map<String, DailySeries> disk = new HashMap<>();
    final Map<String, DailySeries> source = new ConcurrentHashMap<>();
    final List<String> asked = java.util.Collections.synchronizedList(new ArrayList<>());

    static IndexMember member(String isin, String name) {
        return new IndexMember(isin, name, null, null, null);
    }

    static IndexComposition composition(String isin, String name, List<IndexMember> members) {
        return new IndexComposition(isin, name, AT, IndexComposition.Status.COMPLETE, members.size(), members, "Demo", null);
    }

    private static MarketMap map() {
        MarketIndex sp500 = new MarketIndex(SP500, "S&P 500", "", null, null, null, List.of());
        MarketIndex dax = new MarketIndex(DAX, "DAX Performance-Index", "", null, null, null, List.of());
        Map<String, IndexComposition> members = Map.of(SP500, composition(SP500, "S&P 500", AMERICANS), DAX, composition(DAX, "DAX", GERMANS));
        return MarketMap.of(new IndexCatalog(AT, "Demo", "", List.of(sp500, dax)), isin -> Optional.ofNullable(members.get(isin)));
    }

    static Instrument share(String isin, String name) {
        return new Instrument("I-" + isin, name, "", "USD", isin, "", BigDecimal.ONE, List.of(), "", "Aktie", "");
    }

    static Listing listing(String isin, String exchange, String currency) {
        return new Listing(new ListingId("L-" + isin + "-" + exchange), "I-" + isin, exchange, exchange, currency, BigDecimal.ONE);
    }

    static DailySeries series(String isin, String name, String currency, List<DailyBar> bars) {
        return new DailySeries(isin, "I-" + isin, "", name, "", listing(isin, currency.equals("USD") ? "NYSE" : "ETR", currency), true,
                LocalDate.of(2020, 1, 1), bars, AT);
    }

    /** Prices of the working days up to today; the last move in percent is the session's. */
    static List<DailyBar> quiet(int days, double close, double lastPercent) {
        double[] closes = new double[days];
        Arrays.fill(closes, close);
        for (int i = 0; i < days; i++) closes[i] = close * (i % 2 == 0 ? 1 : 1.01);
        closes[days - 2] = close;
        closes[days - 1] = close * (1 + lastPercent / 100);
        return Samples.bars(Samples.TODAY, closes);
    }

    @Override public Optional<DailySeries> series(String isin, String name, HomeMarket market, int sessions) {
        asked.add(market.id() + "|" + isin);
        return Optional.ofNullable(source.get(market.id() + "|" + isin));
    }

    @Override public Optional<DailySeries> stored(String isin, HomeMarket market) {
        return Optional.ofNullable(disk.get(market.id() + "|" + isin));
    }
}
