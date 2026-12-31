package demo.ui.fx.trading;

import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.plan.PlanIdea;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.strategy.SellRules;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;

import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * What the trading panels of one application share on the JavaFX thread: the plan being worked
 * on and what other windows ask it for. The panels stay independent windows; this is only how one
 * tells the others what the user just chose.
 */
public final class TradingWorkbench {
    /**
     * A wish from another window to plan for a security, or to open a plan there is already.
     *
     * @param plan       exactly this one; {@code null} for the plan that is about the instrument
     * @param instrument the share or index, or a product on it; {@code null} with a plan
     * @param idea       what the plan starts with; {@code null} for none
     * @param product    what is to be bought; {@code null} when the plan looks for it
     * @param terms      terms of the product as the other window has read them; may be {@code null}
     * @param exit       strategy that says when to sell; {@code null} for none
     */
    public record PlanRequest(PlanId plan, Instrument instrument, Listing listing, PlanIdea idea, InstrumentRef product, DerivativeTerms terms, StrategySpec exit) {
        static PlanRequest exactly(PlanId plan) {
            return new PlanRequest(plan, null, null, null, null, null, null);
        }

        static PlanRequest about(Instrument instrument, Listing listing) {
            return new PlanRequest(null, instrument, listing, null, null, null, null);
        }

        PlanRequest with(PlanIdea start) {
            return new PlanRequest(plan, instrument, listing, start, product, terms, exit);
        }

        PlanRequest buying(InstrumentRef wanted, DerivativeTerms read) {
            return new PlanRequest(plan, instrument, listing, idea, wanted, read, exit);
        }

        PlanRequest leaving(StrategySpec strategy) {
            return new PlanRequest(plan, instrument, listing, idea, product, terms, strategy);
        }
    }

    /**
     * A wish and where it was made: every perspective has windows of its own, and those of the others are still there.
     *
     * @param desk the perspective whose window is meant
     */
    record Asked<R>(FxWorkspace desk, R request) {
    }

    private final ObjectProperty<Asked<PlanRequest>> planAsked = new SimpleObjectProperty<>();

    /** What was asked of the trade plan last. The one of that perspective takes it over and clears it. */
    ObjectProperty<Asked<PlanRequest>> planAskedProperty() {
        return planAsked;
    }

    /**
     * A wish from another window to look back at a strategy.
     *
     * @param strategy id of a buying strategy; {@code null} for the one looked at last
     * @param rules    when it is to sell; {@code null} for what is set there
     * @param warrant  whether warrants are bought; {@code null} for what is set there
     * @param years    how far back it goes; {@code null} for what is set there
     */
    public record TryOutRequest(String strategy, SellRules rules, Boolean warrant, Integer years) {
    }

    private final ObjectProperty<Asked<TryOutRequest>> tryOutAsked = new SimpleObjectProperty<>();

    /** What was asked of the evaluation last. The one of that perspective takes it over and clears it. */
    ObjectProperty<Asked<TryOutRequest>> tryOutAskedProperty() {
        return tryOutAsked;
    }

    private final ObjectProperty<Asked<String>> positionAsked = new SimpleObjectProperty<>();

    /** The key of a position another part of the program wants to show. The window of the positions there takes it over and clears it. */
    ObjectProperty<Asked<String>> positionAskedProperty() {
        return positionAsked;
    }

    private final ObjectProperty<PlanId> activePlan = new SimpleObjectProperty<>();
    private final ExitPlanStore exitPlans;
    private final PlanObservationStore observations;
    private final WindowMemory windows;
    private final WindowMemory drafts;
    private final StrategySettings strategySettings;

    private TradingWorkbench(ExitPlanStore exitPlans, PlanObservationStore observations, WindowMemory windows, WindowMemory drafts, StrategySettings strategySettings) {
        this.exitPlans = exitPlans;
        this.observations = observations;
        this.windows = windows;
        this.drafts = drafts;
        this.strategySettings = strategySettings;
    }

    /** One for all windows of the program these services belong to. */
    public static synchronized TradingWorkbench of(DesktopContext context) {
        return context.research().find(TradingWorkbench.class).orElseGet(() -> {
            TradingDesk desk = context.trading();
            WindowMemory windows = new WindowMemory(storeFile(desk, "windows"), context.worker());
            TradingWorkbench made = new TradingWorkbench(new ExitPlanStore(storeFile(desk, "exit-previews")), new PlanObservationStore(storeFile(desk, "plan-observations")),
                    windows, new WindowMemory(storeFile(desk, "plan-drafts"), context.worker()), new StrategySettings(windows, desk.strategies()::defaults));
            context.research().provide(TradingWorkbench.class, made);
            return made;
        });
    }

    /** Demo inputs stay apart from the user's own; a test without a home directory keeps them in memory. */
    private static Path storeFile(TradingDesk desk, String stem) {
        String home = System.getProperty("aitrader.home");
        Path base = home != null && !home.isBlank() ? Paths.get(home) : Paths.get(System.getProperty("user.home"), ".ai-trader");
        String name = switch (desk.mode()) {
            case DEMO -> stem + "-demo.json";
            case SIMULATION -> stem + "-simulation.json";
            case LIVE -> stem + ".json";
        };
        return base.resolve("trading").resolve("desktop").resolve(name);
    }

    /** The plan the user is working on, as the window of the trade plan shows it; the other trading panels go by it. */
    public ObjectProperty<PlanId> activePlanProperty() {
        return activePlan;
    }

    /** The numbers the user has changed in the rules of the strategies, the same in every window. */
    StrategySettings strategySettings() {
        return strategySettings;
    }

    public ExitPlanStore exitPlans() {
        return exitPlans;
    }

    /** What the trading windows were set to the last time. */
    WindowMemory windows() {
        return windows;
    }

    /** What was entered into a plan and not saved yet, one entry for each plan. */
    WindowMemory drafts() {
        return drafts;
    }

    /** What each plan rests on, as it was known when it was recorded. */
    public PlanObservationStore observations() {
        return observations;
    }
}
