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
 * price/earnings ratio and yield move with the price. The windows show plausible, repeatable numbers;
 * a security the demo does not know is reported as unavailable, never filled with guesses.
 */
public final class DemoSecurityInfo implements SecurityInfoPort {
    static final String SOURCE = "Demo-Daten";
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final String[] HOUSES = {"Demo Research Nord", "Demo Research Süd", "Bankhaus Beispiel", "Musterbank", "Analyse-Kontor Demo"};

    private final Clock clock;
    private final Function<String, BigDecimal> price;

    /** @param price the current price of an instrument id; null when the market does not answer */
    public DemoSecurityInfo(Clock clock, Function<String, BigDecimal> price) {
        this.clock = clock;
        this.price = price;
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
        DemoUsCompanies.Share american = DemoUsCompanies.byIsin(company.isin()).orElse(null);
        int index = DemoCompanies.everywhere().indexOf(company) % 20;
        BigDecimal price = price(company);
        String currency = company.instrument().currency();
        int year = clock.instant().atZone(ZONE).getYear();
        Map<String, String> attributes = new LinkedHashMap<>();
        attributes.put("Sitz", american == null ? "Demostadt" : "Demo City");
        attributes.put("Gründung", String.valueOf(1950 + index * 4));
        attributes.put("Mitarbeiter", String.valueOf(4_000 + index * 2_750));
        attributes.put("Aktien im Umlauf", company.shares() + " Mio.");
        CompanyProfile profile = new CompanyProfile(company.instrument().name(),
                company.instrument().name() + " ist ein frei erfundenes Unternehmen der Demo-Daten (" + company.branch()
                        + "). Alle Angaben auf dieser Seite sind ausgedacht und dienen nur dazu, die Ansicht zu zeigen.",
                company.sector(), company.branch(), american == null ? "Demoland" : "Demo-USA", attributes);
        List<FundamentalFigure> figures = new ArrayList<>();
        List<DividendRecord> dividends = new ArrayList<>();
        // Earnings per share grow a little every year; the price/earnings ratio follows the current demo price.
        for (int offset = -3; offset <= 1; offset++) {
            boolean estimate = offset >= 0;
            String period = (year + offset) + (estimate ? "e" : "");
            FundamentalFigure.Kind kind = estimate ? FundamentalFigure.Kind.ESTIMATE : FundamentalFigure.Kind.HISTORICAL;
            BigDecimal growth = BigDecimal.valueOf(1 + 0.05 * (offset + 3));
            BigDecimal earnings = price.divide(BigDecimal.valueOf(12 + index), 4, RoundingMode.HALF_EVEN).multiply(growth).setScale(2, RoundingMode.HALF_EVEN);
            BigDecimal revenue = BigDecimal.valueOf(company.shares()).multiply(price).multiply(BigDecimal.valueOf(0.9)).multiply(growth)
                    .setScale(0, RoundingMode.HALF_EVEN);
            BigDecimal dividend = earnings.multiply(BigDecimal.valueOf(0.4)).setScale(2, RoundingMode.HALF_EVEN);
            if (american != null) {
                earnings = american.earnings(year + offset);
                dividend = american.dividend(year + offset);
                revenue = american.revenueMillions(year + offset);
            }
            figures.add(new FundamentalFigure("Umsatz", period, revenue, "Mio. " + currency, kind, null));
            figures.add(new FundamentalFigure("Ergebnis je Aktie", period, earnings, currency, kind, null));
            figures.add(new FundamentalFigure("Dividende je Aktie", period, dividend, currency, kind, null));
            if (earnings.signum() > 0) {
                figures.add(new FundamentalFigure("KGV", period, price.divide(earnings, 1, RoundingMode.HALF_EVEN), "", kind, null));
            }
            if (american != null && dividend.signum() == 0) continue;
            BigDecimal yield = dividend.multiply(BigDecimal.valueOf(100)).divide(price, 2, RoundingMode.HALF_EVEN);
            figures.add(new FundamentalFigure("Dividendenrendite", period, yield, "%", kind, null));
            if (!estimate) {
                dividends.add(new DividendRecord(String.valueOf(year + offset), LocalDate.of(year + offset + 1, 5, 10 + index), dividend,
                        currency, yield, ""));
            }
        }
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
        List<AnalystRating> ratings = new ArrayList<>();
        for (int house = 0; house < HOUSES.length; house++) {
            int opinion = Math.floorMod(index + house * 2, 5) < 2 ? 0 : Math.floorMod(index + house, 5) == 4 ? 2 : 1;
            BigDecimal factor = BigDecimal.valueOf(opinion == 0 ? 1.15 + house * 0.02 : opinion == 1 ? 1.02 : 0.88);
            ratings.add(new AnalystRating(HOUSES[house], today.minusDays(3L + house * 9L + index), null, words[opinion], null,
                    price.multiply(factor).setScale(0, RoundingMode.HALF_EVEN), currency, "frei erfunden"));
        }
        AnalystConsensus derived = AnalystConsensus.derive(ratings);
        AnalystConsensus consensus = new AnalystConsensus(derived.buy(), derived.hold(), derived.sell(), derived.analystCount(),
                derived.averageTarget(), derived.highTarget(), derived.lowTarget(), currency, derived.asOf(), false);
        return new AnalystOpinions(company.isin(), company.instrument().name(), clock.instant(), SOURCE,
                "demo://analysten/" + company.instrument().id(), DataAvailability.AVAILABLE, true, consensus, ratings, null);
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
