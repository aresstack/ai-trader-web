package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.adapter.demo.app.DemoFundPrices.Level;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.research.etf.EtfCatalog;
import com.aresstack.aitrader.application.research.etf.EtfMasterDataPort;
import com.aresstack.aitrader.application.research.etf.EtfPositions;
import com.aresstack.aitrader.application.research.sectors.SectorFunds;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.research.etf.EtfArea;
import com.aresstack.aitrader.domain.research.etf.EtfFund;
import com.aresstack.aitrader.domain.research.etf.EtfMasterFacts;
import com.aresstack.aitrader.domain.research.etf.EtfProduct;
import com.aresstack.aitrader.domain.research.etf.EtfProduct.Distribution;
import com.aresstack.aitrader.domain.research.etf.EtfProduct.Replication;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Invented exchange-traded funds for the ETF screener: several on one world index that differ in the use of their earnings,
 * in the currency hedge, in how they hold the index and in what they charge, some on other indexes, two for each sector of the
 * demo's American market, gold and the money market. Companies, figures and prices are made up; each fund follows its index as a
 * real one does ({@link DemoFundPrices}). The funds are found through the demo market's search like any other instrument.
 */
public final class DemoEtfs {
    /**
     * @param instrument the fund as the search knows it, with ISIN
     * @param open       its price on the reference day
     * @param payout     what it pays out a year in percent of its price; 0 for a fund that keeps its earnings
     * @param edge       what it earns besides its index in percent a year, e.g. by lending its shares
     * @param since      its first trading day; null when it is as old as the demo market
     */
    public record Fund(Instrument instrument, String open, EtfArea area, String index, Distribution distribution, Replication replication,
                       String ongoingCharges, String volumeMillions, String fundCurrency, double payout, double edge, LocalDate since, Level level) {
        public String benchmark() {
            return index + " Index";
        }

        EtfFund listed() {
            return new EtfFund(instrument.isin(), instrument.name(), area, index, distribution, replication, new BigDecimal(ongoingCharges),
                    Money.of(volumeMillions + "000000", fundCurrency), LocalDate.of(2026, 11, 30));
        }

        /** The same fund with something else about it. */
        private Fund with(double newPayout, double newEdge, LocalDate newSince) {
            return new Fund(instrument, open, area, index, distribution, replication, ongoingCharges, volumeMillions, fundCurrency, newPayout, newEdge, newSince, level);
        }

        private Fund pays(double percent) {
            return with(percent, edge, since);
        }

        private Fund earns(double percent) {
            return with(payout, percent, since);
        }

        private Fund since(LocalDate day) {
            return with(payout, edge, day);
        }
    }

    private static final Distribution KEEPS = Distribution.ACCUMULATING, PAYS = Distribution.DISTRIBUTING;
    private static final Replication FULL = Replication.PHYSICAL, SAMPLE = Replication.SAMPLING, SWAP = Replication.SYNTHETIC;
    private static final String WORLD = "Demo MSCI World", ALL_WORLD = "Demo All-World", USA = DemoIndexes.US_NAME, EMERGING = "Demo-Schwellenländer",
            DIVIDENDS = "Demo-Dividenden", GOLD = "Demo-Goldpreis", CASH = "Demo-Tagesgeld";
    /** The index of the start page, whose own course can be laid beside its funds. */
    private static final String EUROPE = DemoTodayMarkets.instrument("stoxx50").name();
    private static final int LARGEST = 10;

    private static final List<String> VENUES = List.of("XETRA", DemoMarket.DELAYED_VENUE);
    private static final List<Fund> ALL = funds();

    private DemoEtfs() {
    }

    private static List<Fund> funds() {
        List<DemoUsCompanies.Share> shares = DemoUsCompanies.shares();
        Level usa = DemoFundPrices.companies(shares);
        Level europe = DemoFundPrices.market("stoxx50");
        Level world = usa.with(0.7, europe);
        Level emerging = usa.with(0.3, DemoFundPrices.own(5, 0.05, 0.007));
        Level allWorld = world.with(0.9, emerging);
        Level dividends = DemoFundPrices.companies(payers());
        List<Fund> funds = new ArrayList<>(List.of(
                fund(1, "Demo MSCI World UCITS ETF thesaurierend", "92.40", EtfArea.WORLD, WORLD, KEEPS, FULL, "0.20", "48200", "USD", world).earns(0.06),
                fund(6, "Muster All-World UCITS ETF thesaurierend", "131.75", EtfArea.WORLD, ALL_WORLD, KEEPS, SAMPLE, "0.19", "22400", "USD", allWorld).earns(0.04),
                fund(2, "Demo MSCI World UCITS ETF ausschüttend", "71.15", EtfArea.WORLD, WORLD, PAYS, FULL, "0.12", "6100", "USD", world).pays(1.6),
                fund(7, "Muster All-World UCITS ETF ausschüttend", "118.20", EtfArea.WORLD, ALL_WORLD, PAYS, SAMPLE, "0.19", "4900", "USD", allWorld).pays(1.7),
                fund(4, "Demo MSCI World Swap UCITS ETF thesaurierend", "104.80", EtfArea.WORLD, WORLD, KEEPS, SWAP, "0.15", "3400", "USD", world).earns(0.12),
                fund(8, "Muster MSCI World UCITS ETF thesaurierend", "36.90", EtfArea.WORLD, WORLD, KEEPS, FULL, "0.06", "1250", "USD", world).earns(0.02).since(LocalDate.of(2024, 3, 4)),
                fund(3, "Demo MSCI World EUR Hedged UCITS ETF thesaurierend", "58.30", EtfArea.WORLD, WORLD + " EUR Hedged", KEEPS, SAMPLE, "0.39", "920", "EUR", world),
                fund(31, "Demo US-Index UCITS ETF thesaurierend", "412.60", EtfArea.USA, USA, KEEPS, FULL, "0.07", "61000", "USD", usa).earns(0.05),
                fund(32, "Muster US-Index UCITS ETF ausschüttend", "88.15", EtfArea.USA, USA, PAYS, FULL, "0.07", "15300", "USD", usa).pays(1.3),
                fund(33, "Muster US-Index Swap UCITS ETF thesaurierend", "57.40", EtfArea.USA, USA, KEEPS, SWAP, "0.05", "9800", "USD", usa).earns(0.10),
                fund(34, "Demo US-Index Core UCITS ETF thesaurierend", "24.85", EtfArea.USA, USA, KEEPS, FULL, "0.15", "2100", "USD", usa).earns(0.02),
                fund(5, "Demo Euro Aktien 50 UCITS ETF ausschüttend", "44.60", EtfArea.EUROZONE, EUROPE, PAYS, FULL, "0.09", "7800", "EUR", europe).pays(3),
                fund(35, "Demo Euro Aktien 50 UCITS ETF thesaurierend", "71.90", EtfArea.EUROZONE, EUROPE, KEEPS, FULL, "0.10", "5400", "EUR", europe).earns(0.03),
                fund(36, "Muster Euro Aktien 50 Swap UCITS ETF thesaurierend", "129.30", EtfArea.EUROZONE, EUROPE, KEEPS, SWAP, "0.05", "1100", "EUR", europe).earns(0.08),
                fund(37, "Demo Schwellenländer UCITS ETF thesaurierend", "39.70", EtfArea.EMERGING, EMERGING, KEEPS, SAMPLE, "0.18", "24000", "USD", emerging),
                fund(38, "Muster Schwellenländer UCITS ETF ausschüttend", "48.05", EtfArea.EMERGING, EMERGING, PAYS, SAMPLE, "0.22", "4100", "USD", emerging).pays(2.4)));
        for (Sector sector : Sector.values()) {
            int number = sector.ordinal();
            Level companies = DemoFundPrices.companies(shares.stream().filter(share -> share.company().sector().equals(sector.label())).toList());
            funds.add(fund(11 + number, "Demo US " + sector.label() + " UCITS ETF thesaurierend", 40 + number * 2 + ".50", EtfArea.of(sector), USA + " " + sector.label(),
                    KEEPS, FULL, "0.15", String.valueOf(1290 + number * 90), "USD", companies));
            funds.add(fund(41 + number, "Muster Welt " + sector.label() + " UCITS ETF thesaurierend", 25 + number * 3 + ".20", EtfArea.of(sector), "Demo-Welt " + sector.label(),
                    KEEPS, FULL, "0.25", String.valueOf(1100 - number * 80), "USD", companies.with(0.7, DemoFundPrices.own(20 + number, 0.06, 0.005))));
        }
        funds.addAll(List.of(
                fund(61, "Demo Dividenden UCITS ETF ausschüttend", "33.25", EtfArea.DIVIDENDS, DIVIDENDS, PAYS, FULL, "0.29", "5900", "USD", dividends).pays(4.2),
                fund(62, "Muster Dividenden UCITS ETF thesaurierend", "52.10", EtfArea.DIVIDENDS, DIVIDENDS, KEEPS, FULL, "0.35", "1700", "USD", dividends),
                fund(63, "Demo Physical Gold ETC", "61.80", EtfArea.GOLD, GOLD, KEEPS, FULL, "0.12", "14800", "USD", DemoFundPrices.market("gold")),
                fund(64, "Muster Physical Gold ETC", "97.35", EtfArea.GOLD, GOLD, KEEPS, FULL, "0.25", "3900", "USD", DemoFundPrices.market("gold")),
                fund(65, "Demo Euro Tagesgeld Swap UCITS ETF thesaurierend", "146.20", EtfArea.MONEY_MARKET, CASH, KEEPS, SWAP, "0.10", "11200", "EUR", DemoFundPrices.interest(2.2)),
                fund(66, "Muster Euro Tagesgeld UCITS ETF ausschüttend", "101.40", EtfArea.MONEY_MARKET, CASH, PAYS, FULL, "0.07", "2300", "EUR", DemoFundPrices.interest(2.2)).pays(2)));
        return List.copyOf(funds);
    }

    /** The companies with a high dividend. */
    private static List<DemoUsCompanies.Share> payers() {
        return DemoUsCompanies.shares().stream().filter(share -> share.yield() >= 2.4).toList();
    }

    private static Fund fund(int number, String name, String open, EtfArea area, String index, Distribution distribution, Replication replication, String charges,
                             String volume, String fundCurrency, Level level) {
        String two = String.format(Locale.ROOT, "%02d", number);
        Instrument instrument = new Instrument("DEMO-ETF" + number, name, "Demo Xetra", "EUR", DemoCompanies.isin("DEMOF" + two), "DEMF" + two, BigDecimal.ONE, VENUES,
                "DE" + two, "Fonds", name.startsWith("Muster") ? "Muster Invest" : "Demo Fondsgesellschaft");
        return new Fund(instrument, open, area, index, distribution, replication, charges, volume, fundCurrency, 0, 0, null, level);
    }

    /** The invented funds as the sectors and the market map offer them. */
    public static SectorFunds sectorFunds() {
        return new SectorFunds(ALL.stream().filter(fund -> fund.area().sector().isPresent() && fund.index().startsWith(USA))
                .map(fund -> new SectorFunds.Fund(SectorFunds.Region.USA, fund.area().sector().orElseThrow(), fund.instrument().isin(), fund.instrument().name())).toList());
    }

    public static List<Fund> all() {
        return ALL;
    }

    /** The funds the ETF screener offers in the demo mode, instead of the real ones. */
    public static EtfCatalog catalog() {
        return new EtfCatalog(ALL.stream().map(Fund::listed).toList(), Map.of(EUROPE, DemoTodayMarkets.instrument("stoxx50").isin()));
    }

    /** What is inside the funds, as far as the demo has companies for them; emerging markets have none. */
    public static EtfPositions positions() {
        Map<DemoCompanies.Company, Double> usa = weights(DemoUsCompanies.all()), europe = weights(DemoCompanies.all());
        List<EtfPositions.Holdings> all = new ArrayList<>(List.of(
                holdings(USA, 60, usa), holdings(EUROPE, 50, europe), holdings(WORLD, 1249, mixed(usa, 0.7, europe)), holdings(ALL_WORLD, 2414, mixed(usa, 0.63, europe)),
                holdings(WORLD + " EUR Hedged", 1249, mixed(usa, 0.7, europe)),
                holdings(DIVIDENDS, payers().size(), weights(payers().stream().map(DemoUsCompanies.Share::company).toList()))));
        for (Sector sector : Sector.values()) {
            Map<DemoCompanies.Company, Double> companies = weights(DemoUsCompanies.all().stream().filter(company -> company.sector().equals(sector.label())).toList());
            all.add(holdings(USA + " " + sector.label(), companies.size(), companies));
            all.add(holdings("Demo-Welt " + sector.label(), companies.size() * 4, mixed(companies, 0.7, Map.of())));
        }
        return new EtfPositions(all);
    }

    /** The share of each company in the value of all of them, in percent. */
    private static Map<DemoCompanies.Company, Double> weights(List<DemoCompanies.Company> companies) {
        Map<DemoCompanies.Company, Double> worth = new LinkedHashMap<>();
        for (DemoCompanies.Company company : companies) worth.put(company, Double.parseDouble(company.open() == null ? "100" : company.open()) * company.shares());
        double sum = worth.values().stream().mapToDouble(Double::doubleValue).sum();
        worth.replaceAll((company, value) -> 100 * value / sum);
        return worth;
    }

    private static Map<DemoCompanies.Company, Double> mixed(Map<DemoCompanies.Company, Double> first, double part, Map<DemoCompanies.Company, Double> second) {
        Map<DemoCompanies.Company, Double> both = new HashMap<>();
        first.forEach((company, weight) -> both.put(company, part * weight));
        // The invented European companies stand for a few hundred: each has a tenth of what it would have alone.
        second.forEach((company, weight) -> both.put(company, (1 - part) * weight * 0.3));
        return both;
    }

    private static EtfPositions.Holdings holdings(String index, int members, Map<DemoCompanies.Company, Double> weights) {
        return new EtfPositions.Holdings(index, LocalDate.of(2026, 11, 30), members, weights.entrySet().stream()
                .sorted(Map.Entry.<DemoCompanies.Company, Double>comparingByValue().reversed().thenComparing(entry -> entry.getKey().isin(), Comparator.naturalOrder()))
                .limit(LARGEST).map(entry -> new EtfPositions.Position(entry.getKey().isin(), entry.getKey().instrument().name(), Math.round(entry.getValue() * 100) / 100.0))
                .toList());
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
                    facts.put(isin, new EtfMasterFacts(wanted, fund.instrument().name(), fund.instrument().issuer(), fund.benchmark(),
                            EtfProduct.Ucits.YES, fund.distribution(), fund.replication(), new BigDecimal(fund.ongoingCharges()),
                            Money.of(fund.volumeMillions() + "000000", fund.fundCurrency()), fund.fundCurrency(), "Demoland", name(),
                            "demo://fonds/" + fund.instrument().id(), clock.instant(), Map.of("Herkunft", "Demo-Daten, frei erfunden")));
                }
                return new Batch(facts, failures);
            }
        };
    }
}
