package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.CompanyDirectory;
import com.aresstack.aitrader.application.briefing.CompanyFacts;
import com.aresstack.aitrader.application.briefing.DividendYears;
import com.aresstack.aitrader.application.briefing.Expectations;
import com.aresstack.aitrader.application.briefing.FigureTable;
import com.aresstack.aitrader.application.briefing.PriceSpans;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.fundamentals.CompanyFigures;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.workspace.CompanyTab;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.currency.ExchangeRate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Works out in the background what the tabs show. The company's figures are gone through again only after they have changed. */
final class CompanyWork {
    /** What only depends on the stored figures. */
    private record Figures(List<SecurityFundamentals> of, FigureTable balance, FigureTable quarters, Expectations expectations) {
    }

    /** The tabs that show what the company itself reports. */
    private static final Set<CompanyTab> FROM_FIGURES = Set.of(CompanyTab.PROFILE, CompanyTab.BALANCE, CompanyTab.DIVIDENDS, CompanyTab.FORECAST);

    private final CurrencyRates rates;
    private final CompanyDirectory directory;
    private final SecurityInformation information;
    private volatile Figures figures;

    /** @param information null in a program without company data */
    CompanyWork(CurrencyRates rates, CompanyDirectory directory, SecurityInformation information) {
        this.rates = rates;
        this.directory = directory;
        this.information = information;
    }

    CompanyAnswers of(StockBriefing briefing) {
        BriefingFacts facts = briefing.facts();
        List<SecurityFundamentals> stored = facts.list(BriefingFacts.COMPANY);
        CompanyFigures company = briefing.figures();
        Figures known = figures;
        if (known == null || known.of() != stored) {
            known = new Figures(stored, FigureTable.reported(company), FigureTable.quarters(company), Expectations.of(company));
            figures = known;
        }
        briefing.dates();
        briefing.opinions();
        Instrument about = briefing.subject().company();
        String isin = about == null ? "" : about.isin().strip();
        List<DailyBar> index = facts.value(BriefingFacts.MARKET).map(market -> market.series().bars()).orElse(List.of());
        return new CompanyAnswers(briefing, CompanyFacts.of(company, directory.of(isin).orElse(null), briefing.price(), briefing.currency()), briefing.business(),
                known.balance().today(briefing.ratios()), known.quarters(), known.expectations(), dividends(company, briefing), PriceSpans.of(briefing.bars(), index, briefing.price(), briefing.today()),
                customers(isin, company), unread(isin));
    }

    /** What the dividend is worth at today's price: the price is told in the currency the company pays in. */
    private DividendYears dividends(CompanyFigures company, StockBriefing briefing) {
        BigDecimal price = briefing.price();
        LocalDate today = briefing.today();
        DividendYears paid = DividendYears.of(company, price, briefing.currency(), today);
        if (price == null || paid.currency().isEmpty() || CurrencyUnit.same(paid.currency(), briefing.currency())) return paid;
        Optional<ExchangeRate> rate = rates.rate(briefing.currency(), paid.currency());
        return rate.isEmpty() ? paid : DividendYears.of(company, rate.get().convert(price), paid.currency(), today);
    }

    private Set<CompanyTab> customers(String isin, CompanyFigures company) {
        Set<CompanyTab> tabs = EnumSet.noneOf(CompanyTab.class);
        if (information == null || isin.isEmpty()) return tabs;
        if (information.fundamentals(isin).map(SecurityFundamentals::availability).orElse(null) == DataAvailability.LOGIN_REQUIRED) tabs.addAll(FROM_FIGURES);
        if (company.latest().filter(latest -> latest.forecast() == DataAvailability.LOGIN_REQUIRED).isPresent()) tabs.add(CompanyTab.FORECAST);
        if (information.analysts(isin).map(AnalystOpinions::availability).orElse(null) == DataAvailability.LOGIN_REQUIRED) tabs.add(CompanyTab.ANALYSTS);
        return tabs;
    }

    private Set<CompanyTab> unread(String isin) {
        Set<CompanyTab> tabs = EnumSet.noneOf(CompanyTab.class);
        if (information == null || isin.isEmpty()) return tabs;
        if (information.fundamentals(isin).isEmpty()) tabs.addAll(FROM_FIGURES);
        if (information.analysts(isin).isEmpty()) tabs.add(CompanyTab.ANALYSTS);
        return tabs;
    }
}
