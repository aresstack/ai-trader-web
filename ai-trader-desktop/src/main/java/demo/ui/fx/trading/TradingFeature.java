package demo.ui.fx.trading;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.application.product.ProductSituations;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.plan.PlanAlarms;
import com.aresstack.aitrader.application.trading.plan.PlanMoves;
import com.aresstack.aitrader.application.trading.plan.PlanPriceLines;
import com.aresstack.aitrader.application.trading.plan.PlanSizes;
import com.aresstack.aitrader.application.trading.position.BankPositions;
import com.aresstack.aitrader.application.trading.position.PositionSource;
import com.aresstack.aitrader.application.trading.position.PositionWatch;
import com.aresstack.aitrader.application.trading.position.PracticePositions;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.workspace.ActiveDesk;
import demo.ui.fx.workspace.DesktopContext;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * Entry point of what the trading system does outside its own windows: the prices of the plans in every chart of their
 * security, and the alarms that go along with them.
 */
public final class TradingFeature {
    private TradingFeature() {
    }

    /** Pause between two looks at the positions while prices move; faster nobody reads. */
    private static final Duration PACE = Duration.ofSeconds(2);

    public static void install(ResearchSetup setup) {
        TradingDesk desk = setup.context().trading();
        ResearchServices services = setup.services();
        services.provide(PositionWatch.class, positions(setup.context()));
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

    /** The watch over everything the user holds. It rests until somebody follows it. */
    static PositionWatch positions(DesktopContext context) {
        TradingDesk desk = context.trading();
        ResearchServices services = context.research();
        BankPositions bank = new BankPositions(desk.data(), desk.costs(), () -> context.orders() == null ? List.of() : context.orders().feed().state().orders(),
                context.listingPreference(), () -> services.findOr(CurrencyRates.class, CurrencyRates.none()), desk.environment().clock());
        Optional<PracticeBroker> practice = context.accountOverview() == null ? Optional.empty() : context.accountOverview().practice();
        return new PositionWatch(desk, bank, practice.<PositionSource>map(PracticePositions::new).map(List::of).orElse(List.of()), new PositionSurroundings(services), PACE);
    }
}
