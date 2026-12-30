package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.domain.Instrument;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * The invented companies of the application-wide demo: the two underlyings of the trading
 * fixtures plus ten more shares, so that search, watchlists, index lists and the information
 * windows have something to show. The American market beside them is {@link DemoUsCompanies};
 * looking up a company finds those of both. Names, identifiers and numbers are made up; the ISINs use
 * the unassigned country code {@code XX} with a correct check digit, so they pass the same
 * checks as real ones without ever meaning a real security.
 */
public final class DemoCompanies {
    /**
     * @param instrument the share, with ISIN
     * @param open       opening price of the price walk; null for instruments the demo market already knows
     * @param shares     shares outstanding in millions, for the invented key figures
     */
    public record Company(Instrument instrument, String sector, String branch, String open, String halfSpread, int shares) {
        public String isin() {
            return instrument.isin();
        }
    }

    private static final List<String> VENUES = List.of("XETRA", DemoMarket.DELAYED_VENUE, DemoMarket.EVENING_VENUE, DemoMarket.DIRECT_VENUE);
    private static final List<Company> ALL = build();

    private DemoCompanies() {
    }

    /** The twelve companies at home at Demo Xetra. */
    public static List<Company> all() {
        return ALL;
    }

    /** The companies of every demo market. */
    public static List<Company> everywhere() {
        List<Company> companies = new ArrayList<>(ALL);
        companies.addAll(DemoUsCompanies.all());
        return companies;
    }

    public static Optional<Company> byIsin(String isin) {
        if (isin == null) return Optional.empty();
        String wanted = isin.strip().toUpperCase(Locale.ROOT);
        return find(company -> company.isin().equals(wanted));
    }

    public static Optional<Company> byInstrumentId(String instrumentId) {
        return find(company -> company.instrument().id().equals(instrumentId));
    }

    public static Optional<Company> bySymbol(String symbol) {
        if (symbol == null || symbol.isBlank()) return Optional.empty();
        String wanted = symbol.strip().toUpperCase(Locale.ROOT);
        return find(company -> company.instrument().symbol().equals(wanted));
    }

    private static Optional<Company> find(Predicate<Company> wanted) {
        return ALL.stream().filter(wanted).findFirst()
                .or(() -> DemoUsCompanies.shares().stream().map(DemoUsCompanies.Share::company).filter(wanted).findFirst());
    }

    /** The instrument with the demo ISIN when it is one of the companies; unchanged otherwise. */
    public static Instrument withIsin(Instrument instrument) {
        if (instrument == null || !instrument.isin().isBlank()) return instrument;
        return byInstrumentId(instrument.id()).map(Company::instrument).orElse(instrument);
    }

    /** A synthetic ISIN: country code XX, the body padded to nine characters, and the check digit. */
    public static String isin(String body) {
        String padded = "000000000".substring(Math.min(9, body.length())) + body.toUpperCase(Locale.ROOT);
        String payload = "XX" + padded.substring(padded.length() - 9);
        StringBuilder digits = new StringBuilder();
        for (char c : payload.toCharArray()) digits.append(Character.isDigit(c) ? String.valueOf(c - '0') : String.valueOf(c - 'A' + 10));
        int sum = 0;
        boolean twice = true;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int digit = digits.charAt(i) - '0';
            if (twice) {
                digit *= 2;
                if (digit > 9) digit -= 9;
            }
            sum += digit;
            twice = !twice;
        }
        return payload + (10 - sum % 10) % 10;
    }

    private static List<Company> build() {
        List<Company> companies = new ArrayList<>();
        companies.add(known(DemoMarket.UNDERLYING, "DEMOS01", "Industrie", "Maschinenbau", 120));
        companies.add(known(DemoMarket.US_UNDERLYING, "DEMOS02", "Technologie", "Halbleiter", 300));
        companies.add(share("DEMO-B", "Demo Technologie AG", "DEMOB1", "DMB", "DEMOS03", "Technologie", "Software", "64.00", 90));
        companies.add(share("DEMO-C", "Demo Chemie AG", "DEMOC1", "DMC", "DEMOS04", "Grundstoffe", "Spezialchemie", "48.50", 150));
        companies.add(share("DEMO-D", "Demo Energie AG", "DEMOD1", "DMD", "DEMOS05", "Versorger", "Stromerzeugung", "27.80", 400));
        companies.add(share("DEMO-E", "Demo Bank AG", "DEMOE1", "DME", "DEMOS06", "Finanzen", "Banken", "15.40", 900));
        companies.add(share("DEMO-F", "Demo Pharma AG", "DEMOF1", "DMF", "DEMOS07", "Gesundheit", "Arzneimittel", "88.20", 110));
        companies.add(share("DEMO-G", "Demo Automobil AG", "DEMOG1", "DMG", "DEMOS08", "Konsum", "Fahrzeugbau", "72.60", 250));
        companies.add(share("DEMO-H", "Demo Handel AG", "DEMOH1", "DMH", "DEMOS09", "Konsum", "Einzelhandel", "33.10", 180));
        companies.add(share("DEMO-I", "Demo Versicherung AG", "DEMOI1", "DMI", "DEMOS10", "Finanzen", "Versicherungen", "210.00", 40));
        companies.add(share("DEMO-J", "Demo Software SE", "DEMOJ1", "DMJ", "DEMOS11", "Technologie", "Software", "132.00", 60));
        companies.add(share("DEMO-K", "Demo Logistik AG", "DEMOK1", "DMK", "DEMOS12", "Industrie", "Transport", "41.90", 200));
        return List.copyOf(companies);
    }

    private static Company known(Instrument instrument, String isinBody, String sector, String branch, int shares) {
        Instrument withIsin = new Instrument(instrument.id(), instrument.name(), instrument.venue(), instrument.currency(), isin(isinBody),
                instrument.wkn(), instrument.priceFactor(), instrument.exchangeIds(), instrument.symbol(), instrument.type(), instrument.issuer());
        return new Company(withIsin, sector, branch, null, null, shares);
    }

    private static Company share(String id, String name, String wkn, String symbol, String isinBody, String sector, String branch,
                                 String open, int shares) {
        Instrument instrument = new Instrument(id, name, "Demo Xetra", "EUR", isin(isinBody), wkn, BigDecimal.ONE, VENUES, symbol, "Aktie");
        return new Company(instrument, sector, branch, open, "0.02", shares);
    }
}
