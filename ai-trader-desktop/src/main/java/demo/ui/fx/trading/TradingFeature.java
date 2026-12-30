package demo.ui.fx.trading;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.notify.Notifications;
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
import com.aresstack.aitrader.application.trading.position.PositionNotices;
import com.aresstack.aitrader.application.trading.position.PositionSource;
import com.aresstack.aitrader.application.trading.position.PositionWatch;
import com.aresstack.aitrader.application.trading.position.PracticePositions;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.workspace.ActiveDesk;
import demo.ui.fx.workspace.DesktopContext;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * Entry point of what the trading system does outside its own windows: the prices of the plans in every chart of their
 * security, the alarms that go along with them, and the notices when a plan wants to be out.
 */
public final class TradingFeature {
    private TradingFeature() {
    }

    /** Pause between two looks at the positions while prices move; faster nobody reads. */
    private static final Duration PACE = Duration.ofSeconds(2);

    public static void install(ResearchSetup setup) {
        TradingDesk desk = setup.context().trading();
        ResearchServices services = setup.services();
        PositionWatch positions = positions(setup.context());
        services.provide(PositionWatch.class, positions);
        PlanAlarms alarms = new PlanAlarms(desk.plans(), () -> services.find(AlertDesk.class));
        services.provide(PlanAlarms.class, alarms);
        PositionNotices notices = notices(setup, positions, alarms);
        services.provide(PositionNotices.class, notices);
        services.provide(Minutes.class, new Minutes(notices::look));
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

    /** What the user hears about positions with a trade plan while the window is closed. */
    private static PositionNotices notices(ResearchSetup setup, PositionWatch positions, PlanAlarms alarms) {
        DesktopContext context = setup.context();
        WindowMemory memory = TradingWorkbench.of(context).windows();
        PositionDeeds deeds = PositionDeeds.inFront(context);
        PositionVoice voice = new PositionVoice(setup.services().findOr(Notifications.class, new Notifications()), key -> TradingActions.position(context, key),
                (held, note) -> Async.onFx(() -> deeds.run(held, note)), setup.environment().clock());
        return new PositionNotices(positions, alarms::tells, new ToldPositions(memory), voice, setup.environment().clock(), setup.environment().worker());
    }

    /** Does something every minute until the program ends. */
    private static final class Minutes implements AutoCloseable {
        private final Timeline time;

        Minutes(Runnable task) {
            time = new Timeline(new KeyFrame(javafx.util.Duration.minutes(1), tick -> task.run()));
            time.setCycleCount(Animation.INDEFINITE);
            time.play();
        }

        @Override public void close() {
            Async.onFx(time::stop);
        }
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
