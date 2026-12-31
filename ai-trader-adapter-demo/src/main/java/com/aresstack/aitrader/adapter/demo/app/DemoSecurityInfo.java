package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.application.fundamentals.FundamentalHistory;
import com.aresstack.aitrader.application.port.SecurityInfoPort;
import com.aresstack.aitrader.application.sources.NotCovered;
import com.aresstack.aitrader.domain.AnalystConsensus;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.AnalystReport;
import com.aresstack.aitrader.domain.CompanyProfile;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.DividendRecord;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.HouseComparison;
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
 * business ({@link DemoFigures}); who owns and runs a company stands in {@link DemoPeople}, what analysts say about
 * it in {@link DemoAnalysts}. The windows show plausible, repeatable numbers; a security the demo
 * does not know is reported as unavailable, never filled with guesses.
 */
public final class DemoSecurityInfo implements SecurityInfoPort {
    static final String SOURCE = "Demo-Daten";
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");

    private final Clock clock;
    private final Function<String, BigDecimal> price;
    private final Function<String, Map<Integer, BigDecimal>> closes;
    private final DemoAnalysts analysts = new DemoAnalysts(this::price);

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
        // Those over there report every three months, and with them the one at home at Demo Xetra whose figures are in dollars.
        List<DemoReports.Report> reports = currency.equals("USD") ? DemoReports.past(company.instrument().symbol(), clock.instant(), 8) : List.of();
        // A whole year is out together with its fourth quarter; at the others it counts as reported once it is over.
        int current = reports.isEmpty() ? today().getYear() : quarter(reports.getFirst()) / 4;
        Map<String, String> attributes = new LinkedHashMap<>();
        attributes.put("Sitz", american ? "Demo City" : "Demostadt");
        attributes.put("Gründung", String.valueOf(1950 + index * 4));
        attributes.put("Mitarbeiter", String.valueOf(4_000 + index * 2_750));
        attributes.put("Aktien im Umlauf", company.shares() + " Mio.");
        DemoPeople people = new DemoPeople(company);
        people.attributes(attributes, american);
        CompanyProfile profile = new CompanyProfile(company.instrument().name(),
                DemoPortraits.sentence(company) + " " + company.instrument().name() + " ist frei erfunden, alle Angaben auf dieser Seite sind ausgedacht.",
                company.sector(), company.branch(), american ? "Demo-USA" : "Demoland", attributes);
        DemoFigures business = reports.isEmpty() ? new DemoFigures(company, price.doubleValue(), current) : DemoFigures.told(company);
        Map<Integer, BigDecimal> closes = closes(company);
        Rows rows = new Rows("Mio. " + currency, currency);
        List<DividendRecord> dividends = new ArrayList<>();
        for (int year = current - 5; year <= current + 1; year++) {
            DemoFigures.Year figures = business.year(year);
            boolean estimate = year >= current;
            BigDecimal worth = estimate ? price : closes.getOrDefault(year, earlier(price, index, current - year));
            rows.period(year + (estimate ? "e" : ""), estimate ? FundamentalFigure.Kind.ESTIMATE : FundamentalFigure.Kind.HISTORICAL);
            rows.result(figures);
            if (worth != null && figures.earnings() > 0) rows.number("KGV", worth.doubleValue() / figures.earnings(), 1, "");
            Double yield = worth == null || figures.dividend() <= 0 ? null : figures.dividend() * 100 / worth.doubleValue();
            if (yield != null) rows.number("Dividendenrendite", yield, 2, "%");
            if (estimate) continue;
            if (worth != null) {
                rows.number("KUV", worth.doubleValue() * figures.shares() / figures.revenue(), 2, "");
                rows.number("KBV", worth.doubleValue() * figures.shares() / figures.equity(), 2, "");
            }
            rows.margins(figures, business.money());
            rows.number("Eigenkapitalrendite", figures.net() * 100 / figures.equity(), 1, "%");
            rows.balance(figures);
            rows.cash(figures);
            if (figures.dividend() > 0) {
                dividends.add(new DividendRecord(String.valueOf(year), LocalDate.of(year + 1, 5, 10 + index), money(figures.dividend()), currency,
                        yield == null ? null : BigDecimal.valueOf(yield).setScale(2, RoundingMode.HALF_EVEN), ""));
            }
        }
        if (!reports.isEmpty()) quarters(rows, reports, business);
        List<FundamentalFigure> figures = rows.figures();
        List<InfoSection> sections = new ArrayList<>(people.sections(business.year(current), price.doubleValue()));
        sections.add(new InfoSection("Hinweis", List.of("Angabe", "Wert"),
                List.of(List.of("Herkunft", "Demo-Daten, frei erfunden"), List.of("Kurs der Berechnung", price.toPlainString() + " " + currency))));
        return new SecurityFundamentals(company.isin(), company.instrument().wkn(), company.instrument().name(), clock.instant(), SOURCE,
                "demo://unternehmen/" + company.instrument().id(), DataAvailability.AVAILABLE, true, profile, figures, dividends,
                DataAvailability.AVAILABLE, sections, null);
    }

    /** The quarter of the calendar a reported one ended in, counted as {@link FundamentalHistory#order} does. */
    private static int quarter(DemoReports.Report report) {
        return 4 * report.periodEnd().getYear() + (report.periodEnd().getMonthValue() + 2) / 3;
    }

    /** What a company reported every three months, the newest first, and the last four quarters together. */
    private static void quarters(Rows rows, List<DemoReports.Report> reports, DemoFigures business) {
        List<DemoFigures.Year> told = new ArrayList<>();
        // Counted back from the newest: a report moved by a holiday must not leave a gap or name a quarter twice.
        int order = quarter(reports.getFirst());
        for (DemoReports.Report report : reports) {
            DemoFigures.Year quarter = business.quarter(order, report.figures().revenueActual().movePointLeft(6).doubleValue(), report.figures().epsActual().doubleValue());
            rows.period(FundamentalHistory.quarter(order--), FundamentalFigure.Kind.HISTORICAL);
            rows.result(quarter);
            rows.margins(quarter, business.money());
            rows.balance(quarter);
            rows.cash(quarter);
            told.add(quarter);
        }
        if (told.size() < 4) return;
        DemoFigures.Year year = DemoFigures.together(told.subList(0, 4));
        rows.period("letzte 12 Monate", FundamentalFigure.Kind.CURRENT);
        rows.result(year);
        rows.margins(year, business.money());
        rows.cash(year);
    }

    @Override public AnalystOpinions collectAnalysts(String isin) {
        DemoCompanies.Company company = DemoCompanies.byIsin(isin).orElse(null);
        if (company == null) {
            return new AnalystOpinions(isin == null ? "" : isin, "", clock.instant(), SOURCE, "", DataAvailability.UNAVAILABLE, true, null,
                    List.of(), "Die Demo-Daten kennen dieses Wertpapier nicht.");
        }
        String currency = company.instrument().currency();
        List<AnalystRating> ratings = analysts.ratings(company, today());
        AnalystConsensus derived = AnalystConsensus.derive(ratings);
        AnalystConsensus consensus = new AnalystConsensus(derived.buy(), derived.hold(), derived.sell(), derived.analystCount(),
                derived.averageTarget(), derived.highTarget(), derived.lowTarget(), currency, derived.asOf(), false);
        return new AnalystOpinions(company.isin(), company.instrument().name(), clock.instant(), SOURCE,
                "demo://analysten/" + company.instrument().id(), DataAvailability.AVAILABLE, true, consensus, ratings, null);
    }

    @Override public AnalystReport collectReport(String isin, AnalystRating rating) {
        DemoCompanies.Company company = DemoCompanies.byIsin(isin).orElseThrow(() -> new NotCovered("Zu dieser Bewertung gibt es keinen Bericht."));
        return analysts.report(company, rating, today(), clock.instant());
    }

    @Override public HouseComparison compareHouses(String isin, AnalystRating rating) {
        return analysts.houses(clock.instant());
    }

    private LocalDate today() {
        return clock.instant().atZone(ZONE).toLocalDate();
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

        private void period(String next, FundamentalFigure.Kind of) {
            period = next;
            kind = of;
        }

        private void result(DemoFigures.Year figures) {
            millions("Umsatz", figures.revenue());
            millions("Jahresüberschuss", figures.net());
            perShare("Ergebnis je Aktie", figures.earnings());
            perShare("Dividende je Aktie", figures.dividend());
        }

        /** @param bank for whom an operating profit says nothing */
        private void margins(DemoFigures.Year figures, boolean bank) {
            millions("Bruttogewinn", figures.gross());
            if (bank) return;
            millions("Operatives Ergebnis", figures.operating());
            number("Operative Marge", figures.operating() * 100 / figures.revenue(), 1, "%");
        }

        private void balance(DemoFigures.Year figures) {
            number("Eigenkapitalquote", figures.equity() * 100 / figures.assets(), 1, "%");
            millions("Eigenkapital", figures.equity());
            millions("Bilanzsumme", figures.assets());
            millions("Finanzschulden", figures.debt());
            millions("Liquide Mittel", figures.cash());
            number("Aktien im Umlauf", figures.shares(), 0, "Mio.");
        }

        private void cash(DemoFigures.Year figures) {
            millions("Operativer Cashflow", figures.cashFlow());
            millions("Investitionen", figures.investments());
            millions("Freier Cashflow", figures.cashFlow() - figures.investments());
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
