package demo.ui.fx.trading;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.product.ProductSituations;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.plan.PlanAlarms;
import com.aresstack.aitrader.application.trading.plan.PlanMoves;
import com.aresstack.aitrader.application.trading.plan.PlanPriceLines;
import com.aresstack.aitrader.application.trading.plan.PlanSizes;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.workspace.ActiveDesk;

import java.util.Optional;

/**
 * Entry point of what the trading system does outside its own windows: the prices of the plans in every chart of their
 * security, and the alarms that go along with them.
 */
public final class TradingFeature {
    private TradingFeature() {
    }

    public static void install(ResearchSetup setup) {
        TradingDesk desk = setup.context().trading();
        ResearchServices services = setup.services();
        PlanAlarms alarms = new PlanAlarms(desk.plans(), () -> services.find(AlertDesk.class));
        services.provide(PlanAlarms.class, alarms);
        PlanSizes sizes = new PlanSizes(desk, () -> services.findOr(CurrencyRates.class, CurrencyRates.none()),
                () -> services.find(TraderProfiles.class).map(TraderProfiles::current).orElseGet(TraderProfile::standard), () -> services.find(ProductSituations.class));
        PlanPriceLines lines = new PlanPriceLines(desk.plans(), alarms, new PlanMoves(desk.plans(), sizes::of, setup.environment().clock()),
                plan -> sizes.of(plan, plan.current().levels().orElseThrow()), services.findOr(PriceLines.class, new PriceLines()),
                services.findOr(CurrencyRates.class, CurrencyRates.none()), setup.environment().clock(), setup.environment().worker(),
                refused -> Async.onFx(() -> services.find(ActiveDesk.class).map(ActiveDesk::get).ifPresent(workspace -> workspace.reportFailure(refused))));
        services.provide(PlanPriceLines.class, lines);
        TradingWorkbench workbench = TradingWorkbench.of(setup.context());
        workbench.activePlanProperty().addListener((observable, before, plan) -> lines.working(plan));
        Optional.ofNullable(workbench.activePlanProperty().get()).ifPresent(lines::working);
    }
}
