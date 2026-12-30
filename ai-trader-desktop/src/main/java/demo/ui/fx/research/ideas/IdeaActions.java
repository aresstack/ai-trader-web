package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertRequest;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.ideas.WatchIdea;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * What the user can do with an idea: look at its chart, look for its warrant, be told when a mark is reached, fill
 * in the order ticket. Nothing in here sends an order; the ticket stays with the user.
 */
final class IdeaActions {
    private static final String BY = "Handelsideen";
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final IdeasDesk desk;

    IdeaActions(DesktopContext context, FxWorkspace workspace, IdeasDesk desk) {
        this.context = context;
        this.workspace = workspace;
        this.desk = desk;
    }

    /** Finds the broker's instrument in the background and goes on with it on the JavaFX thread. */
    private void with(IdeaSecurity security, Consumer<IdeaInstruments.Found> then) {
        Optional<IdeaInstruments.Found> known = desk.instruments().known(security);
        if (known.isPresent()) {
            then.accept(known.get());
            return;
        }
        IdeasDesk.aside(() -> {
            IdeaInstruments.Found found = desk.instruments().find(security);
            IdeasDesk.ui(() -> then.accept(found));
        });
    }

    // ---- other windows

    void chart(IdeaSecurity security) {
        open(security, PanelKind.CHART);
    }

    /** The search for the products of a kind, on this share. */
    void search(IdeaSecurity security, TraderProfile.Product kind) {
        open(security, kind == TraderProfile.Product.WARRANT ? PanelKind.WARRANTS : PanelKind.CERTIFICATES);
    }

    private void open(IdeaSecurity security, PanelKind kind) {
        if (workspace == null) return;
        with(security, found -> workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(kind, found.instrument(), found.listing())));
    }

    // ---- the order ticket

    /** Why the share cannot be ordered for this idea; empty when it can. */
    static String orderGap(TradeIdea idea, BigDecimal quantity) {
        if (idea.direction() == IdeaDirection.FALLING) return "Auf fallende Kurse setzt man mit einem Schein, nicht mit der Aktie.";
        if (quantity == null || quantity.signum() <= 0) return "Für ein Stück reicht das Risiko nicht, das du in „Mein Handel“ erlaubst.";
        return "";
    }

    /** Fills the order ticket with the purchase of the share; the user checks it there and decides. */
    void order(TradeIdea idea, BigDecimal quantity) {
        if (workspace == null || !orderGap(idea, quantity).isEmpty()) return;
        with(idea.security(), found -> workspace
                .execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, found.instrument(), found.listing()))
                .thenAccept(selected -> {
                    if (!selected.ok()) return;
                    workspace.execute(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true));
                    workspace.execute(new WorkspaceCommand.PrepareOrder(WorkspaceState.DEFAULT_GROUP, OrderDraft.Side.BUY, OrderDraft.Type.LIMIT,
                            quantity, idea.levels().entry(), null, null));
                }));
    }

    // ---- alarms

    private Optional<AlertDesk> alarms() {
        return context.research().find(AlertDesk.class);
    }

    boolean canAlarm() {
        return alarms().isPresent();
    }

    private static String key(WatchIdea watch) {
        return "idee:beobachten:" + watch.security().key() + ":" + (watch.above() ? "ueber" : "unter");
    }

    private static String key(TradeIdea idea, String mark) {
        return "idee:" + idea.id() + ":" + mark;
    }

    private static String key(PositionAdvice advice) {
        return "idee:position:" + advice.position().security().key();
    }

    private boolean set(String key) {
        return alarms().flatMap(desk -> desk.find(key)).isPresent();
    }

    boolean alarmed(WatchIdea watch) {
        return set(key(watch));
    }

    boolean alarmed(TradeIdea idea) {
        return set(key(idea, "stopp")) || set(key(idea, "ziel"));
    }

    boolean alarmed(PositionAdvice advice) {
        return set(key(advice));
    }

    /** Tells the user when the condition is met. */
    void alarm(WatchIdea watch) {
        alarms().ifPresent(alarms -> with(watch.security(), found -> {
            AlertRequest request = mark(found, watch.above(), watch.mark());
            if (watch.atClose()) request = request.atClose();
            add(alarms, List.of(request.note(watch.summary()).by(BY).key(key(watch))));
        }));
    }

    /** Tells the user when the target or the stop is reached, as long as the idea has time. */
    void alarm(TradeIdea idea) {
        alarms().ifPresent(alarms -> with(idea.security(), found -> {
            boolean rising = idea.direction() == IdeaDirection.RISING;
            LocalDate end = IdeaText.ends(idea);
            List<AlertRequest> both = new ArrayList<>();
            both.add(mark(found, rising, idea.levels().target()).note("Das Ziel deiner Idee ist erreicht.").key(key(idea, "ziel")));
            both.add(mark(found, !rising, idea.levels().stop()).note("Der Stopp deiner Idee ist erreicht, damit ist sie hinfällig.").key(key(idea, "stopp")));
            add(alarms, both.stream().map(request -> request.by(BY).until(end.plusDays(1).atStartOfDay(ZONE).toInstant())).toList());
        }));
    }

    /** Tells the user when the price falls to the stop the rules suggest. */
    void alarm(PositionAdvice advice) {
        if (advice.stop() == null) return;
        alarms().ifPresent(alarms -> with(advice.position().security(), found -> add(alarms,
                List.of(mark(found, false, advice.stop()).note("Der vorgeschlagene Stopp für " + advice.position().label() + " ist erreicht.").by(BY).key(key(advice))))));
    }

    private static AlertRequest mark(IdeaInstruments.Found found, boolean above, BigDecimal price) {
        return above ? AlertRequest.above(found.instrument(), found.listing(), price) : AlertRequest.below(found.instrument(), found.listing(), price);
    }

    private void add(AlertDesk alarms, List<AlertRequest> requests) {
        try {
            alarms.addAll(requests);
        } catch (RuntimeException refused) {
            if (workspace != null) workspace.reportFailure("Der Alarm wurde nicht gesetzt: " + refused.getMessage());
        }
    }
}
