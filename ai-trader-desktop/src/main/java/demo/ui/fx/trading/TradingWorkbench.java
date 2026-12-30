package demo.ui.fx.trading;

import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.trading.PlanId;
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
     * A wish from another window to work on a thesis for an instrument, optionally with the
     * message that triggered it. The trade plan takes it over and clears it.
     */
    public record PlanRequest(Instrument instrument, com.aresstack.aitrader.domain.Listing listing, String event, String source,
                              Instant published) {
    }

    private final ObjectProperty<PlanRequest> planRequest = new SimpleObjectProperty<>();

    public ObjectProperty<PlanRequest> planRequestProperty() {
        return planRequest;
    }

    private static final Map<TradingDesk, TradingWorkbench> INSTANCES = new IdentityHashMap<>();

    private final ObjectProperty<PlanId> activePlan = new SimpleObjectProperty<>();
    private final ObjectProperty<Offer> offer = new SimpleObjectProperty<>();
    private final ExitPlanStore exitPlans;
    private final PlanObservationStore observations;
    private final WindowMemory windows;

    private TradingWorkbench(ExitPlanStore exitPlans, PlanObservationStore observations, WindowMemory windows) {
        this.exitPlans = exitPlans;
        this.observations = observations;
        this.windows = windows;
    }

    public static synchronized TradingWorkbench of(DesktopContext context) {
        return INSTANCES.computeIfAbsent(context.trading(), desk -> new TradingWorkbench(
                new ExitPlanStore(storeFile(desk, "exit-previews")), new PlanObservationStore(storeFile(desk, "plan-observations")),
                new WindowMemory(storeFile(desk, "windows"), context.worker())));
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

    /** What each plan rests on, as it was known when it was recorded. */
    public PlanObservationStore observations() {
        return observations;
    }
}
