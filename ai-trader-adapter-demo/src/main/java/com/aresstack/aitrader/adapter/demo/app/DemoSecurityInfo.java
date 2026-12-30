package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.application.port.SecurityInfoPort;
import com.aresstack.aitrader.domain.AnalystConsensus;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.CompanyProfile;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.DividendRecord;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.InfoSection;
import com.aresstack.aitrader.domain.SecurityFundamentals;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Invented company figures and analyst opinions for the {@link DemoCompanies} of every demo market.
 * Those of the twelve companies at Demo Xetra are derived from their position in the list and their
 * current demo price; the American ones have stated earnings and dividends, so that their
 * price/earnings ratio and yield move with the price. Sales, balance sheet and cash fit the line of
 * business ({@link DemoFigures}). The windows show plausible, repeatable numbers; a security the demo
 * does not know is reported as unavailable, never filled with guesses.
 */
public final class DemoSecurityInfo implements SecurityInfoPort {
    static final String SOURCE = "Demo-Daten";
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final String[] HOUSES = {"Demo Research Nord", "Demo Research Süd", "Bankhaus Beispiel", "Musterbank", "Analyse-Kontor Demo"};

    private final Clock clock;
    private final Function<String, BigDecimal> price;
    private final Function<String, Map<Integer, BigDecimal>> closes;

    /** @param price the current price of an instrument id; null when the market does not answer */
    public DemoSecurityInfo(Clock clock, Function<String, BigDecimal> price) {
        this(clock, price, id -> Map.of());
    }

    /** @param closes the last close of every past year of an instrument id, for the ratios of those years */
    public DemoSecurityInfo(Clock clock, Function<String, BigDecimal> price, Function<String, Map<Integer, BigDecimal>> closes) {
        this.clock = clock;
        this.price = price;
        this.closes = closes;
    }

    @Override public boolean authenticated() {
        return true;
    }

    @Override public SecurityFundamentals collectFundamentals(String isin) {
        DemoCompanies.Company company = DemoCompanies.byIsin(isin).orElse(null);
        if (company == null) {
            return new SecurityFundamentals(isin == null ? "" : isin, "", "", clock.instant(), SOURCE, "", DataAvailability.UNAVAILABLE, true,
                    CompanyProfile.empty(), List.of(), List.of(), "Die Demo-Daten kennen dieses Wertpapier nicht.");
        }
        boolean american = DemoUsCompanies.byIsin(company.isin()).isPresent();
        int index = DemoCompanies.everywhere().indexOf(company) % 20;
        BigDecimal price = price(company);
        String currency = company.instrument().currency();
        int current = clock.instant().atZone(ZONE).getYear();
        Map<String, String> attributes = new LinkedHashMap<>();
        attributes.put("Sitz", american ? "Demo City" : "Demostadt");
        attributes.put("Gründung", String.valueOf(1950 + index * 4));
        attributes.put("Mitarbeiter", String.valueOf(4_000 + index * 2_750));
        attributes.put("Aktien im Umlauf", company.shares() + " Mio.");
        CompanyProfile profile = new CompanyProfile(company.instrument().name(),
                DemoPortraits.sentence(company) + " " + company.instrument().name() + " ist frei erfunden, alle Angaben auf dieser Seite sind ausgedacht.",
                company.sector(), company.branch(), american ? "Demo-USA" : "Demoland", attributes);
        DemoFigures business = new DemoFigures(company, price.doubleValue(), current);
        Map<Integer, BigDecimal> closes = closes(company);
        Rows rows = new Rows("Mio. " + currency, currency);
        List<DividendRecord> dividends = new ArrayList<>();
        for (int year = current - 5; year <= current + 1; year++) {
            DemoFigures.Year figures = business.year(year);
            boolean estimate = year >= current;
            BigDecimal worth = estimate ? price : closes.getOrDefault(year, earlier(price, index, current - year));
            rows.year(year + (estimate ? "e" : ""), estimate ? FundamentalFigure.Kind.ESTIMATE : FundamentalFigure.Kind.HISTORICAL);
            rows.millions("Umsatz", figures.revenue());
            rows.millions("Jahresüberschuss", figures.net());
            rows.perShare("Ergebnis je Aktie", figures.earnings());
            rows.perShare("Dividende je Aktie", figures.dividend());
            if (worth != null && figures.earnings() > 0) rows.number("KGV", worth.doubleValue() / figures.earnings(), 1, "");
            Double yield = worth == null || figures.dividend() <= 0 ? null : figures.dividend() * 100 / worth.doubleValue();
            if (yield != null) rows.number("Dividendenrendite", yield, 2, "%");
            if (estimate) continue;
            if (worth != null) {
                rows.number("KUV", worth.doubleValue() * figures.shares() / figures.revenue(), 2, "");
                rows.number("KBV", worth.doubleValue() * figures.shares() / figures.equity(), 2, "");
            }
            rows.millions("Bruttogewinn", figures.gross());
            if (!business.money()) rows.millions("Operatives Ergebnis", figures.operating());
            rows.number("Eigenkapitalquote", figures.equity() * 100 / figures.assets(), 1, "%");
            rows.millions("Eigenkapital", figures.equity());
            rows.millions("Bilanzsumme", figures.assets());
            rows.millions("Finanzschulden", figures.debt());
            rows.millions("Liquide Mittel", figures.cash());
            rows.millions("Operativer Cashflow", figures.cashFlow());
            rows.millions("Investitionen", figures.investments());
            rows.millions("Freier Cashflow", figures.cashFlow() - figures.investments());
            rows.number("Aktien im Umlauf", figures.shares(), 0, "Mio.");
            if (figures.dividend() > 0) {
                dividends.add(new DividendRecord(String.valueOf(year), LocalDate.of(year + 1, 5, 10 + index), money(figures.dividend()), currency,
                        yield == null ? null : BigDecimal.valueOf(yield).setScale(2, RoundingMode.HALF_EVEN), ""));
            }
        }
        List<FundamentalFigure> figures = rows.figures();
        List<InfoSection> sections = List.of(new InfoSection("Hinweis", List.of("Angabe", "Wert"),
                List.of(List.of("Herkunft", "Demo-Daten, frei erfunden"), List.of("Kurs der Berechnung", price.toPlainString() + " " + currency))));
        return new SecurityFundamentals(company.isin(), company.instrument().wkn(), company.instrument().name(), clock.instant(), SOURCE,
                "demo://unternehmen/" + company.instrument().id(), DataAvailability.AVAILABLE, true, profile, figures, dividends,
                DataAvailability.AVAILABLE, sections, null);
    }

    @Override public AnalystOpinions collectAnalysts(String isin) {
        DemoCompanies.Company company = DemoCompanies.byIsin(isin).orElse(null);
        if (company == null) {
            return new AnalystOpinions(isin == null ? "" : isin, "", clock.instant(), SOURCE, "", DataAvailability.UNAVAILABLE, true, null,
                    List.of(), "Die Demo-Daten kennen dieses Wertpapier nicht.");
        }
        int index = DemoCompanies.everywhere().indexOf(company) % 20;
        BigDecimal price = price(company);
        String currency = company.instrument().currency();
        LocalDate today = clock.instant().atZone(ZONE).toLocalDate();
        String[] words = {"Kaufen", "Halten", "Verkaufen"};
        AnalystRating.Recommendation[] advice = {AnalystRating.Recommendation.BUY, AnalystRating.Recommendation.HOLD, AnalystRating.Recommendation.SELL};
        List<AnalystRating> ratings = new ArrayList<>();
        for (int house = 0; house < HOUSES.length; house++) {
            int opinion = Math.floorMod(index + house * 2, 5) < 2 ? 0 : Math.floorMod(index + house, 5) == 4 ? 2 : 1;
            BigDecimal factor = BigDecimal.valueOf(opinion == 0 ? 1.15 + house * 0.02 : opinion == 1 ? 1.02 : 0.88);
            // Now and then a house changes its mind by one step.
            int change = Math.floorMod(index * 3 + house * 5, 7);
            AnalystRating.Recommendation before = change == 0 && opinion > 0 ? advice[opinion - 1] : change == 1 && opinion < 2 ? advice[opinion + 1]
                    : change < 5 ? advice[opinion] : null;
            ratings.add(new AnalystRating(HOUSES[house], today.minusDays(3L + house * 9L + index), null, words[opinion], before,
                    price.multiply(factor).setScale(0, RoundingMode.HALF_EVEN), currency, "frei erfunden"));
        }
        AnalystConsensus derived = AnalystConsensus.derive(ratings);
        AnalystConsensus consensus = new AnalystConsensus(derived.buy(), derived.hold(), derived.sell(), derived.analystCount(),
                derived.averageTarget(), derived.highTarget(), derived.lowTarget(), currency, derived.asOf(), false);
        return new AnalystOpinions(company.isin(), company.instrument().name(), clock.instant(), SOURCE,
                "demo://analysten/" + company.instrument().id(), DataAvailability.AVAILABLE, true, consensus, ratings, null);
    }

    /** Collects the rows of the figures; what a company does not have is left out. */
    private static final class Rows {
        private final List<FundamentalFigure> figures = new ArrayList<>();
        private final String millions, currency;
        private String period = "";
        private FundamentalFigure.Kind kind = FundamentalFigure.Kind.HISTORICAL;

        private Rows(String millions, String currency) {
            this.millions = millions;
            this.currency = currency;
        }

        private void year(String next, FundamentalFigure.Kind of) {
            period = next;
            kind = of;
        }

        private void millions(String label, double value) {
            number(label, value, 0, millions);
        }

        private void perShare(String label, double value) {
            number(label, value, 2, currency);
        }

        private void number(String label, double value, int decimals, String unit) {
            if (!Double.isFinite(value)) return;
            figures.add(new FundamentalFigure(label, period, BigDecimal.valueOf(value).setScale(decimals, RoundingMode.HALF_EVEN), unit, kind, null));
        }

        private List<FundamentalFigure> figures() {
            return figures;
        }
    }

    /** An invented price at the end of a year of which the demo keeps no prices, so that the ratios of all years exist. */
    private static BigDecimal earlier(BigDecimal price, int index, int yearsAgo) {
        double sway = 1 + 0.14 * Math.sin(index * 1.7 + yearsAgo * 2.1);
        return money(price.doubleValue() * Math.pow(0.94, yearsAgo) * sway);
    }

    private static BigDecimal money(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_EVEN);
    }

    private Map<Integer, BigDecimal> closes(DemoCompanies.Company company) {
        try {
            return closes.apply(company.instrument().id());
        } catch (RuntimeException down) {
            return Map.of();
        }
    }

    private BigDecimal price(DemoCompanies.Company company) {
        BigDecimal current = null;
        try {
            current = price.apply(company.instrument().id());
        } catch (RuntimeException down) {
            // Fall back to the opening price of the walk below.
        }
        if (current != null && current.signum() > 0) return current;
        return new BigDecimal(company.open() == null ? "100.00" : company.open());
    }
}
