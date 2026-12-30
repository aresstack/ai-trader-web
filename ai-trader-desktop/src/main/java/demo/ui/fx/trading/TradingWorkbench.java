package demo.ui.fx.trading;

import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.plan.PlanIdea;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.strategy.SellRules;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import demo.ui.fx.workspace.DesktopContext;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the trading panels of one application share on the JavaFX thread: the plan being worked
 * on and the products a finder handed over for comparison. The panels stay independent windows;
 * this is only how one tells the others what the user just chose.
 */
public final class TradingWorkbench {
    /**
     * Finder rows frozen at the moment the user asked to compare them.
     *
     * @param underlying the finder's underlying; {@code null} when the search had none
     */
    public record Offer(FinderKind kind, Instrument underlying, List<DerivativeHit> hits, Instant frozenAt) {
        public Offer {
            hits = List.copyOf(hits);
        }
    }

    /**
     * A wish from another window to plan for a security. The trade plan takes it over and clears it.
     *
     * @param instrument the share or index, or a product on it
     * @param idea       what the plan starts with; {@code null} for none
     * @param product    what is to be bought; {@code null} when the plan looks for it
     * @param terms      terms of the product as the other window has read them; may be {@code null}
     * @param exit       strategy that says when to sell; {@code null} for none
     */
    public record PlanRequest(Instrument instrument, Listing listing, PlanIdea idea, InstrumentRef product, DerivativeTerms terms, StrategySpec exit) {
        static PlanRequest about(Instrument instrument, Listing listing) {
            return new PlanRequest(instrument, listing, null, null, null, null);
        }

        PlanRequest with(PlanIdea start) {
            return new PlanRequest(instrument, listing, start, product, terms, exit);
        }

        PlanRequest buying(InstrumentRef wanted, DerivativeTerms read) {
            return new PlanRequest(instrument, listing, idea, wanted, read, exit);
        }

        PlanRequest leaving(StrategySpec strategy) {
            return new PlanRequest(instrument, listing, idea, product, terms, strategy);
        }
    }

    private final ObjectProperty<PlanRequest> planRequest = new SimpleObjectProperty<>();

    public ObjectProperty<PlanRequest> planRequestProperty() {
        return planRequest;
    }

    /**
     * A wish from another window to look back at a strategy. The evaluation takes it over and clears it.
     *
     * @param strategy id of a buying strategy; {@code null} for the one looked at last
     * @param rules    when it is to sell; {@code null} for what is set there
     * @param warrant  whether warrants are bought; {@code null} for what is set there
     * @param years    how far back it goes; {@code null} for what is set there
     */
    public record TryOutRequest(String strategy, SellRules rules, Boolean warrant, Integer years) {
    }

    private final ObjectProperty<TryOutRequest> tryOutRequest = new SimpleObjectProperty<>();

    ObjectProperty<TryOutRequest> tryOutRequestProperty() {
        return tryOutRequest;
    }

    private final ObjectProperty<String> positionRequest = new SimpleObjectProperty<>();

    /** The key of a position another part of the program wants to show. The window of the positions takes it over and clears it. */
    ObjectProperty<String> positionRequestProperty() {
        return positionRequest;
    }

    private static final Map<TradingDesk, TradingWorkbench> INSTANCES = new IdentityHashMap<>();

    private final ObjectProperty<PlanId> activePlan = new SimpleObjectProperty<>();
    private final ObjectProperty<Offer> offer = new SimpleObjectProperty<>();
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

    public static synchronized TradingWorkbench of(DesktopContext context) {
        return INSTANCES.computeIfAbsent(context.trading(), desk -> {
            WindowMemory windows = new WindowMemory(storeFile(desk, "windows"), context.worker());
            return new TradingWorkbench(new ExitPlanStore(storeFile(desk, "exit-previews")), new PlanObservationStore(storeFile(desk, "plan-observations")),
                    windows, new WindowMemory(storeFile(desk, "plan-drafts"), context.worker()), new StrategySettings(windows, desk.strategies()::defaults));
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

    /** The plan the user is working on; every trading panel follows it. */
    public ObjectProperty<PlanId> activePlanProperty() {
        return activePlan;
    }

    /** The numbers the user has changed in the rules of the strategies, the same in every window. */
    StrategySettings strategySettings() {
        return strategySettings;
    }

    /** The newest hand-over from a finder; the product comparison shows it. */
    public ObjectProperty<Offer> offerProperty() {
        return offer;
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
