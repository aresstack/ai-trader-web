package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.research.etf.EtfMasterDataPort;
import com.aresstack.aitrader.application.research.sectors.SectorFunds;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.research.etf.EtfMasterFacts;
import com.aresstack.aitrader.domain.research.etf.EtfProduct;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Invented exchange-traded funds for the ETF screener: four share classes on a world index that
 * differ in distribution, currency hedge, replication and ongoing charges, one fund on
 * another index that the first profile must not show, and one for each sector of the demo's
 * American market. Providers and figures are made up; the funds are found through the demo
 * market's search like any other instrument.
 */
public final class DemoEtfs {
    /**
     * @param instrument the fund as the search knows it, with ISIN
     * @param open       opening price of the price walk
     */
    public record Fund(Instrument instrument, String open, String benchmark, EtfProduct.Distribution distribution,
                       EtfProduct.Replication replication, String ongoingCharges, String volumeMillions, String fundCurrency) {
    }

    private static final List<String> VENUES = List.of("XETRA", DemoMarket.DELAYED_VENUE);
    private static final List<Fund> BROAD = List.of(
            fund("DEMO-ETF1", "Demo MSCI World UCITS ETF thesaurierend", "DEMOE1X", "DEW1", "DEMOF01", "92.40", "MSCI World Index",
                    EtfProduct.Distribution.ACCUMULATING, EtfProduct.Replication.PHYSICAL, "0.20", "48200", "USD"),
            fund("DEMO-ETF2", "Demo MSCI World UCITS ETF ausschüttend", "DEMOE2X", "DEW2", "DEMOF02", "71.15", "MSCI World Index",
                    EtfProduct.Distribution.DISTRIBUTING, EtfProduct.Replication.PHYSICAL, "0.12", "6100", "USD"),
            fund("DEMO-ETF3", "Demo MSCI World EUR Hedged UCITS ETF thesaurierend", "DEMOE3X", "DEW3", "DEMOF03", "58.30",
                    "MSCI World 100% Hedged to EUR Index", EtfProduct.Distribution.ACCUMULATING, EtfProduct.Replication.SAMPLING, "0.39",
                    "920", "EUR"),
            fund("DEMO-ETF4", "Demo MSCI World Swap UCITS ETF thesaurierend", "DEMOE4X", "DEW4", "DEMOF04", "104.80", "MSCI World Index",
                    EtfProduct.Distribution.ACCUMULATING, EtfProduct.Replication.SYNTHETIC, "0.15", "3400", "USD"),
            fund("DEMO-ETF5", "Demo Euro Aktien 50 UCITS ETF ausschüttend", "DEMOE5X", "DEE5", "DEMOF05", "44.60", "Demo Euro Aktien 50 Index",
                    EtfProduct.Distribution.DISTRIBUTING, EtfProduct.Replication.PHYSICAL, "0.09", "7800", "EUR"));
    private static final Map<Sector, Fund> SECTORS = sectors();
    private static final List<Fund> ALL = Stream.concat(BROAD.stream(), SECTORS.values().stream()).toList();

    private DemoEtfs() {
    }

    private static Map<Sector, Fund> sectors() {
        Map<Sector, Fund> funds = new EnumMap<>(Sector.class);
        for (Sector sector : Sector.values()) {
            int number = sector.ordinal() + 11;
            funds.put(sector, fund("DEMO-ETF" + number, "Demo US " + sector.label() + " UCITS ETF thesaurierend", "DEMOE" + number, "DES" + number,
                    "DEMOF" + number, (18 + number * 2) + ".50", "Demo-US-Index " + sector.label(), EtfProduct.Distribution.ACCUMULATING,
                    EtfProduct.Replication.PHYSICAL, "0.15", String.valueOf(300 + number * 90), "USD"));
        }
        return funds;
    }

    /** The invented funds as the sectors and the market map offer them. */
    public static SectorFunds sectorFunds() {
        return new SectorFunds(SECTORS.entrySet().stream().map(entry -> new SectorFunds.Fund(SectorFunds.Region.USA, entry.getKey(),
                entry.getValue().instrument().isin(), entry.getValue().instrument().name())).toList());
    }

    public static List<Fund> all() {
        return ALL;
    }

    private static Fund fund(String id, String name, String wkn, String symbol, String isinBody, String open, String benchmark,
                             EtfProduct.Distribution distribution, EtfProduct.Replication replication, String charges, String volume,
                             String fundCurrency) {
        Instrument instrument = new Instrument(id, name, "Demo Xetra", "EUR", DemoCompanies.isin(isinBody), wkn, BigDecimal.ONE, VENUES,
                symbol, "Fonds", "Demo Fondsgesellschaft");
        return new Fund(instrument, open, benchmark, distribution, replication, charges, volume, fundCurrency);
    }

    /** The stated master data of the demo funds; any other ISIN is reported as not read. */
    public static EtfMasterDataPort masterData(Clock clock) {
        return new EtfMasterDataPort() {
            @Override public String name() {
                return "Demo-Stammdaten";
            }

            @Override public String note() {
                return "Frei erfundene Stammdaten der Demo-Fonds; es wird keine Seite gelesen.";
            }

            @Override public Batch read(List<String> isins) {
                Map<String, EtfMasterFacts> facts = new LinkedHashMap<>();
                Map<String, String> failures = new LinkedHashMap<>();
                for (String isin : isins) {
                    String wanted = isin == null ? "" : isin.strip().toUpperCase(Locale.ROOT);
                    Fund fund = ALL.stream().filter(candidate -> candidate.instrument().isin().equals(wanted)).findFirst().orElse(null);
                    if (fund == null) {
                        failures.put(isin, "Die Demo-Daten kennen diesen Fonds nicht.");
                        continue;
                    }
                    facts.put(isin, new EtfMasterFacts(wanted, fund.instrument().name(), "Demo Fondsgesellschaft", fund.benchmark(),
                            EtfProduct.Ucits.YES, fund.distribution(), fund.replication(), new BigDecimal(fund.ongoingCharges()),
                            Money.of(fund.volumeMillions() + "000000", fund.fundCurrency()), fund.fundCurrency(), "Demoland", name(),
                            "demo://fonds/" + fund.instrument().id(), clock.instant(), Map.of("Herkunft", "Demo-Daten, frei erfunden")));
                }
                return new Batch(facts, failures);
            }
        };
    }
}
