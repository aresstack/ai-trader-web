package demo.ui.fx.research.events;

import com.aresstack.aitrader.adapter.demo.app.DemoCompanies;
import com.aresstack.aitrader.adapter.demo.app.DemoReports;
import com.aresstack.aitrader.adapter.demo.app.DemoWorld;
import com.aresstack.aitrader.adapter.demo.app.DemoWorldMarkets;
import com.aresstack.aitrader.application.briefing.ReportDays;
import com.aresstack.aitrader.application.events.PastFigures;
import com.aresstack.aitrader.application.impact.Companies;
import com.aresstack.aitrader.application.impact.Industries;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.world.WorldMarkets;
import com.aresstack.aitrader.domain.world.LeadIndex;
import demo.ui.fx.research.ResearchSetup;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.Set;

/** What the calendar reads in the demo mode: the invented companies and markets, and nothing from outside. */
final class DemoEvents {
    /** A currency moves less than an index. */
    private static final double CALM = 0.4;

    private DemoEvents() {
    }

    static EventDesk.Sources sources(ResearchSetup setup) {
        Clock clock = setup.environment().clock();
        ReportDays days = DemoReports.reportDays(clock);
        PastFigures figures = DemoReports.figures(clock);
        DemoWorldMarkets world = new DemoWorldMarkets(clock);
        Industries industries = Industries.bundled();
        Companies companies = new Companies(DemoWorld.companies(industries), industries);
        return new EventDesk.Sources(
                instrument -> DemoCompanies.byIsin(instrument.isin()).or(() -> DemoCompanies.byInstrumentId(instrument.id()))
                        .map(company -> Set.of(company.instrument().symbol())).orElse(Set.of()),
                ticker -> DemoCompanies.bySymbol(ticker).map(DemoCompanies.Company::isin).orElse(""),
                () -> days, () -> figures, () -> setup.services().findOr(DailyHistory.class, null),
                (isin, name, sessions) -> {
                    boolean currency = isin.equals(LeadingMarkets.EURO_ISIN);
                    String code = currency ? "XE" : isin.substring(0, 2);
                    return world.closes(new LeadIndex(code, name, isin, ""), sessions).map(WorldMarkets.Series::closes).orElse(List.of()).stream()
                            .map(day -> new DailyBar(day.session(), null, null, null, currency ? calm(day.close()) : day.close(), null)).toList();
                }, companies::find);
    }

    private static BigDecimal calm(BigDecimal close) {
        return BigDecimal.valueOf(Math.pow(close.doubleValue(), CALM));
    }
}
