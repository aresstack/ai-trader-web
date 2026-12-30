package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.domain.Instrument;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The invented American market of the demo: sixty companies from eleven sectors, traded in dollars at a demo New York
 * during New York's hours, with daily prices since 2015 (see {@link DemoUsPrices}). They are the members of the
 * „Demo-US-Index“, so screener, sectors and market map have a market of a sensible size without any real one.
 *
 * <p>Names, tickers and numbers are made up; identifiers follow {@link DemoCompanies}: ISINs with the unassigned
 * country code {@code XX}, instrument ids that begin with {@code DEMO}.
 */
public final class DemoUsCompanies {
    public static final String NYSE = "NYSE", NASDAQ = "NASDAQ";

    /**
     * @param company       the share itself; {@code open} is its price on the reference day of the model
     * @param beta          how strongly it follows the market
     * @param volatility    usual daily move of its own, as a fraction
     * @param yield         dividend of a year in percent of the reference price; 0 pays none
     * @param priceEarnings price in years of earnings on the reference day; 0 makes a loss
     */
    public record Share(DemoCompanies.Company company, double beta, double volatility, double yield, double priceEarnings) {
        /** Earnings per share of a year; negative for a company that makes a loss. */
        public BigDecimal earnings(int year) {
            double price = Double.parseDouble(company.open());
            double reference = priceEarnings > 0 ? price / priceEarnings : price * -0.03;
            return money(reference * Math.pow(1 + growth(), year - DemoUsPrices.REFERENCE.getYear()));
        }

        /** Dividend per share of a year; it grows more slowly than the earnings. */
        public BigDecimal dividend(int year) {
            return money(Double.parseDouble(company.open()) * yield / 100 * Math.pow(1.03, year - DemoUsPrices.REFERENCE.getYear()));
        }

        /** Sales of a year in millions, from the earnings and a margin of 6 to 26 percent. */
        public BigDecimal revenueMillions(int year) {
            double value = Double.parseDouble(company.open()) * company.shares();
            double margin = 0.06 + chance(1) * 0.2;
            double sales = priceEarnings > 0 ? value / priceEarnings / margin : value * 0.18;
            return BigDecimal.valueOf(sales * Math.pow(1 + growth() * 0.7, year - DemoUsPrices.REFERENCE.getYear())).setScale(0, RoundingMode.HALF_EVEN);
        }

        /** Yearly growth of the earnings: the dearer the share, the faster. */
        private double growth() {
            return priceEarnings <= 0 ? -0.1 : Math.min(0.22, -0.02 + priceEarnings / 400 + chance(2) * 0.08);
        }

        private double chance(int salt) {
            return Math.floorMod(company.instrument().symbol().hashCode() * 31 + salt * 7919, 1000) / 1000d;
        }

        private static BigDecimal money(double value) {
            return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_EVEN);
        }
    }

    private static final String TECHNOLOGY = "Technologie", COMMUNICATION = "Kommunikation", CYCLICAL = "Zyklischer Konsum",
            STAPLES = "Basiskonsum", HEALTH = "Gesundheit", FINANCE = "Finanzen", INDUSTRY = "Industrie", ENERGY = "Energie",
            MATERIALS = "Grundstoffe", UTILITIES = "Versorger", PROPERTY = "Immobilien";

    private static final List<Share> ALL = List.of(
            // name, ticker, sector, industry, exchange, price, market value in billions, beta, own unrest, dividend yield, P/E
            share("Arvenix Systems", "ARVX", TECHNOLOGY, "Software", NASDAQ, "412.60", 1920, 1.10, 0.010, 0.7, 34),
            share("Quandelis Software", "QNDL", TECHNOLOGY, "Software", NASDAQ, "188.35", 142, 1.25, 0.015, 0, 58),
            share("Nimbiscale", "NBSC", TECHNOLOGY, "IT-Dienste", NYSE, "96.40", 38, 1.30, 0.018, 0, 71),
            share("Lumoptic Devices", "LMOD", TECHNOLOGY, "Halbleiter", NASDAQ, "148.20", 890, 1.55, 0.017, 0.1, 42),
            share("Pixelmoor Semiconductor", "PXMR", TECHNOLOGY, "Halbleiter", NASDAQ, "233.75", 210, 1.45, 0.016, 1.1, 27),
            share("Voltaryn Chips", "VTRY", TECHNOLOGY, "Halbleiter", NASDAQ, "61.90", 44, 1.65, 0.020, 0, 0),
            share("Datamere Storage", "DTMR", TECHNOLOGY, "Hardware", NASDAQ, "79.15", 31, 1.35, 0.016, 1.6, 18),
            share("Kestrelon Networks", "KSTN", TECHNOLOGY, "Netzwerktechnik", NYSE, "58.70", 96, 1.00, 0.011, 2.6, 21),
            share("Cygnora Security", "CYGR", TECHNOLOGY, "IT-Sicherheit", NASDAQ, "274.10", 88, 1.20, 0.017, 0, 96),
            share("Halverix Media", "HLVX", COMMUNICATION, "Medien", NYSE, "84.55", 152, 1.05, 0.013, 1.0, 24),
            share("Streamlark", "STLK", COMMUNICATION, "Streaming", NASDAQ, "517.80", 224, 1.25, 0.017, 0, 45),
            share("Telbrook Wireless", "TLBK", COMMUNICATION, "Telekommunikation", NYSE, "39.85", 167, 0.35, 0.008, 6.3, 10),
            share("Socianta", "SCTA", COMMUNICATION, "Soziale Medien", NASDAQ, "346.20", 870, 1.30, 0.014, 0.4, 26),
            share("Everthorn Retail", "EVTH", CYCLICAL, "Onlinehandel", NASDAQ, "203.45", 1410, 1.20, 0.012, 0, 41),
            share("Marlowick Motors", "MLWK", CYCLICAL, "Autos", NYSE, "47.30", 58, 1.45, 0.016, 2.2, 7),
            share("Casabrio Homes", "CSBR", CYCLICAL, "Hausbau", NYSE, "128.90", 34, 1.30, 0.014, 1.3, 11),
            share("Trailhaven Outfitters", "TRHV", CYCLICAL, "Bekleidung", NYSE, "71.65", 22, 1.15, 0.016, 2.1, 19),
            share("Gustoria Restaurants", "GSTR", CYCLICAL, "Restaurants", NYSE, "264.80", 118, 0.75, 0.009, 2.4, 25),
            share("Voyalune Travel", "VYLN", CYCLICAL, "Reisen", NASDAQ, "162.25", 47, 1.35, 0.016, 0.9, 22),
            share("Ferncastle Hotels", "FRNC", CYCLICAL, "Hotels", NYSE, "219.40", 53, 1.20, 0.012, 0.8, 33),
            share("Bramblewood Foods", "BRWD", STAPLES, "Nahrungsmittel", NYSE, "52.10", 41, 0.40, 0.008, 4.4, 14),
            share("Cleardale Beverages", "CLDB", STAPLES, "Getränke", NYSE, "68.95", 288, 0.50, 0.006, 2.9, 24),
            share("Homestrand Products", "HSTD", STAPLES, "Haushaltswaren", NYSE, "157.60", 372, 0.45, 0.006, 2.5, 25),
            share("Pantrivo Markets", "PNTV", STAPLES, "Supermärkte", NYSE, "93.20", 640, 0.60, 0.008, 1.1, 31),
            share("Silkenry Care", "SLKN", STAPLES, "Körperpflege", NYSE, "76.45", 33, 0.80, 0.012, 1.8, 28),
            share("Meridovax", "MRDV", HEALTH, "Biotechnologie", NASDAQ, "118.30", 45, 1.10, 0.022, 0, 0),
            share("Genoralis Therapeutics", "GNRL", HEALTH, "Biotechnologie", NASDAQ, "302.70", 156, 0.70, 0.012, 3.1, 17),
            share("Corvanta Pharma", "CRVT", HEALTH, "Arzneimittel", NYSE, "141.85", 345, 0.50, 0.009, 3.4, 16),
            share("Salubrix Devices", "SLBX", HEALTH, "Medizintechnik", NYSE, "89.60", 124, 0.80, 0.010, 1.4, 29),
            share("Orthelia Medical", "ORTL", HEALTH, "Medizintechnik", NYSE, "367.25", 139, 0.90, 0.011, 0.9, 36),
            share("Vitalorn Insurance", "VTLN", HEALTH, "Krankenversicherer", NYSE, "489.10", 448, 0.65, 0.011, 1.6, 20),
            share("Labrenza Diagnostics", "LBRZ", HEALTH, "Diagnostik", NYSE, "214.55", 18, 0.85, 0.012, 1.2, 18),
            share("Harvenport Bank", "HVPT", FINANCE, "Banken", NYSE, "228.40", 640, 1.10, 0.010, 2.3, 13),
            share("Granvelt Bank", "GRVB", FINANCE, "Banken", NYSE, "43.75", 335, 1.20, 0.011, 2.5, 12),
            share("Ledgerwell Financial", "LDGW", FINANCE, "Zahlungsdienste", NYSE, "296.90", 540, 0.95, 0.009, 0.8, 32),
            share("Paylantic", "PYLT", FINANCE, "Zahlungsdienste", NASDAQ, "72.35", 74, 1.40, 0.017, 0, 16),
            share("Cintrose Capital", "CNTR", FINANCE, "Vermögensverwalter", NYSE, "104.20", 27, 1.35, 0.014, 4.7, 11),
            share("Oakmantle Insurance", "OKMT", FINANCE, "Versicherungen", NYSE, "181.65", 49, 0.70, 0.009, 1.9, 12),
            share("Brokerane Markets", "BRKN", FINANCE, "Börsen", NASDAQ, "246.80", 89, 0.75, 0.009, 1.8, 26),
            share("Aerolyth Dynamics", "ARLY", INDUSTRY, "Luftfahrt", NYSE, "176.15", 132, 1.25, 0.016, 0, 0),
            share("Ironquill Machinery", "IRQL", INDUSTRY, "Maschinenbau", NYSE, "338.50", 168, 1.10, 0.012, 1.6, 17),
            share("Freightmere Logistics", "FRMR", INDUSTRY, "Transport", NYSE, "112.75", 82, 1.05, 0.012, 4.2, 15),
            share("Railbourne", "RLBN", INDUSTRY, "Eisenbahn", NYSE, "231.20", 141, 0.90, 0.009, 2.2, 21),
            share("Buildora Equipment", "BLDO", INDUSTRY, "Baumaschinen", NYSE, "407.35", 108, 1.20, 0.013, 1.5, 19),
            share("Securanta Defense", "SCRN", INDUSTRY, "Rüstung", NYSE, "462.90", 109, 0.25, 0.010, 2.7, 17),
            share("Wastelyn Services", "WSTL", INDUSTRY, "Entsorgung", NYSE, "208.85", 84, 0.60, 0.007, 1.4, 30),
            share("Petrovane Energy", "PTVN", ENERGY, "Öl und Gas", NYSE, "107.95", 452, 0.80, 0.012, 3.6, 13),
            share("Calderis Oil", "CDRS", ENERGY, "Öl und Gas", NYSE, "154.30", 276, 0.85, 0.013, 4.3, 14),
            share("Drillmark Services", "DRLM", ENERGY, "Öldienste", NYSE, "41.20", 58, 1.15, 0.016, 2.6, 12),
            share("Pipestrand Midstream", "PPST", ENERGY, "Pipelines", NYSE, "29.65", 66, 0.75, 0.009, 6.1, 18),
            share("Chemivolt Industries", "CMVT", MATERIALS, "Chemie", NYSE, "83.40", 29, 1.10, 0.013, 3.0, 15),
            share("Auroveta Gold", "AUVT", MATERIALS, "Goldförderer", NYSE, "57.85", 62, -0.15, 0.015, 2.0, 16),
            share("Steelmarch", "STMC", MATERIALS, "Stahl", NYSE, "134.70", 32, 1.40, 0.016, 1.6, 9),
            share("Papyrene Packaging", "PPYR", MATERIALS, "Verpackungen", NYSE, "48.95", 17, 0.85, 0.011, 4.1, 14),
            share("Gridwell Electric", "GRWL", UTILITIES, "Stromversorger", NYSE, "77.25", 154, 0.25, 0.008, 2.8, 23),
            share("Aquaterna Water", "AQTR", UTILITIES, "Wasserversorger", NYSE, "131.90", 26, 0.30, 0.008, 2.3, 26),
            share("Solanter Renewables", "SLNT", UTILITIES, "Erneuerbare Energien", NYSE, "33.45", 14, 1.05, 0.017, 4.9, 20),
            share("Officenta Properties", "OFCT", PROPERTY, "Büroimmobilien", NYSE, "64.30", 11, 1.10, 0.013, 6.2, 24),
            share("Warevale Logistics REIT", "WRVL", PROPERTY, "Logistikimmobilien", NYSE, "116.55", 108, 1.05, 0.011, 3.3, 34),
            share("Towerlyn REIT", "TWLY", PROPERTY, "Funkmasten", NYSE, "209.75", 98, 0.70, 0.009, 3.2, 38));

    private DemoUsCompanies() {
    }

    /** The members of the index, by sector. */
    public static List<Share> shares() {
        return ALL;
    }

    public static List<DemoCompanies.Company> all() {
        return ALL.stream().map(Share::company).toList();
    }

    /** The sectors in the order of the list. */
    public static List<String> sectors() {
        LinkedHashSet<String> sectors = new LinkedHashSet<>();
        for (Share share : ALL) sectors.add(share.company().sector());
        return new ArrayList<>(sectors);
    }

    public static Optional<Share> byIsin(String isin) {
        if (isin == null) return Optional.empty();
        String wanted = isin.strip().toUpperCase(Locale.ROOT);
        return ALL.stream().filter(share -> share.company().isin().equals(wanted)).findFirst();
    }

    private static Share share(String name, String ticker, String sector, String industry, String exchange, String price, int billions,
                               double beta, double volatility, double yield, double priceEarnings) {
        Instrument instrument = new Instrument("DEMO-" + ticker, name, exchange.equals(NASDAQ) ? "Demo Nasdaq" : "Demo NYSE", "USD",
                DemoCompanies.isin("DEMO" + ticker), "DM" + ticker, BigDecimal.ONE,
                List.of(exchange, DemoMarket.EVENING_VENUE, DemoMarket.DIRECT_VENUE), ticker, "Aktie");
        int millions = (int) Math.round(billions * 1000d / Double.parseDouble(price));
        String halfSpread = Double.parseDouble(price) > 200 ? "0.03" : "0.01";
        return new Share(new DemoCompanies.Company(instrument, sector, industry, price, halfSpread, millions), beta, volatility, yield, priceEarnings);
    }
}
