package demo.ui.fx.trading;

import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.application.alerts.sources.PositionAlarms;
import com.aresstack.aitrader.application.trading.position.OwnPosition;
import com.aresstack.aitrader.application.trading.position.PositionNote;
import com.aresstack.aitrader.application.trading.position.PositionNote.Step;
import com.aresstack.aitrader.application.trading.position.WatchedPosition;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.practice.PracticeTicket;
import demo.ui.fx.research.events.EventViews;
import demo.ui.fx.research.product.ProductView;
import demo.ui.fx.workspace.ActiveDesk;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * What the buttons beside a position do. A sale is only filled into the order ticket of the account the position lies in;
 * sending it stays with the user.
 */
final class PositionDeeds implements AutoCloseable {
    private static final String NO_ORDERS = "Das Orderfenster ist gerade nicht verfügbar.";
    private static final String MOVE = "Im Chart lässt er sich verschieben.";
    /** What a click on "Ziel setzen" does. */
    static final String TARGET = "Setzt einen Alarm am letzten Hoch über dem Kurs, sonst doppelt so weit entfernt wie der Stopp. " + MOVE;

    private final DesktopContext context;
    private final Supplier<FxWorkspace> workspace;
    private final Consumer<String> problem;
    private final Async working;

    /**
     * @param workspace where windows open; may give {@code null}
     * @param problem   tells the user why something did not work
     */
    PositionDeeds(DesktopContext context, Supplier<FxWorkspace> workspace, Consumer<String> problem) {
        this.context = context;
        this.workspace = workspace;
        this.problem = problem;
        working = new Async(context.worker());
    }

    /** For whoever has no window of their own, e.g. a notice: everything happens on the desk in front. */
    static PositionDeeds inFront(DesktopContext context) {
        Supplier<FxWorkspace> desk = () -> context.research().find(ActiveDesk.class).map(ActiveDesk::get).orElse(null);
        return new PositionDeeds(context, desk, text -> Optional.ofNullable(desk.get()).ifPresent(workspace -> workspace.reportFailure(text)));
    }

    /** The same for the buttons beside one position, which is asked for with every click. */
    PositionNoteRow.Help of(Supplier<WatchedPosition> held) {
        return new PositionNoteRow.Help() {
            @Override public void run(PositionNote note) {
                WatchedPosition position = held.get();
                if (position != null) PositionDeeds.this.run(position, note);
            }

            @Override public String gap(PositionNote note) {
                WatchedPosition position = held.get();
                return position == null ? "" : PositionDeeds.this.gap(position, note.step());
            }

            @Override public String meaning(PositionNote note) {
                WatchedPosition position = held.get();
                return position == null ? "" : PositionDeeds.this.meaning(position, note.step(), note.pieces(), note.price());
            }
        };
    }

    void run(WatchedPosition held, PositionNote note) {
        switch (note.step()) {
            case SELL -> sell(held, null);
            case SELL_PART -> sell(held, note.pieces());
            case ORDERS -> orders(held);
            case STOP -> stop(held, note.price());
            case PLAN -> plan(held);
            case CHART -> chart(held);
            case SUCCESSOR -> successors(held);
            case EVENT -> event(held);
            case NONE -> { }
        }
    }

    /** Why a step cannot be done at the moment; empty when it can. */
    String gap(WatchedPosition held, Step step) {
        OwnPosition position = held.position();
        return switch (step) {
            case SELL, SELL_PART -> workspace.get() == null ? NO_ORDERS
                    : position.sellable().signum() <= 0 ? "Alle Stücke sind schon in Verkaufsorders gebunden."
                    : position.practising() && practice().isEmpty() ? "Das Übungskonto ist gerade nicht verfügbar." : "";
            case STOP -> alarms().isEmpty() ? "Kursalarme sind gerade nicht verfügbar." : held.range().now() == null ? "Dafür fehlt gerade der Kurs." : "";
            case PLAN, CHART, ORDERS -> workspace.get() == null ? "Fenster lassen sich gerade nicht öffnen." : "";
            case EVENT -> held.report() == null || events().isEmpty() ? "Der Terminkalender ist gerade nicht verfügbar." : "";
            case SUCCESSOR, NONE -> "";
        };
    }

    /** What a click does, for whoever hesitates. */
    String meaning(WatchedPosition held, Step step, BigDecimal pieces, BigDecimal price) {
        String share = ProductText.underlying(held.link().product() ? held.link().subject() : held.position().instrument());
        return switch (step) {
            case SELL, SELL_PART -> "Füllt den Verkauf von " + PositionWords.pieces(pieces == null ? held.position().sellable() : pieces)
                    + (held.position().practising() ? " im Übungskonto" : "") + " aus. Losgeschickt wird hier nichts.";
            case ORDERS -> "Alle Stücke stecken schon in einer wartenden Verkaufsorder. Hier kannst du sie ändern oder streichen.";
            case STOP -> price != null ? "Setzt einen Alarm bei " + AlertText.price(price, held.range().currency()) + ". " + MOVE
                    : "Setzt einen Alarm dort, wo der Kurs zuletzt gedreht hat. " + MOVE;
            case PLAN -> held.plan() == null ? "Legt einen Handelsplan mit Stopp, Ziel und Frist an." : "Öffnet den Handelsplan zu dieser Position.";
            case CHART -> "Öffnet den Chart " + ProductText.possessive(share) + ".";
            case SUCCESSOR -> "Zeigt, was an seine Stelle treten kann und was der Wechsel kostet.";
            case EVENT -> "Zeigt den Termin im Kalender.";
            case NONE -> "";
        };
    }

    // ── Selling ─────────────────────────────────────────────────

    /** @param pieces how many; {@code null} for all that are free */
    void sell(WatchedPosition held, BigDecimal pieces) {
        if (!gap(held, Step.SELL).isEmpty()) return;
        OwnPosition position = held.position();
        BigDecimal quantity = pieces == null ? position.sellable() : pieces.min(position.sellable());
        if (position.practising()) {
            // The ticket opens in the account that holds the position; there may be several.
            account(position);
            practice().ifPresent(desk -> desk.prepare(new PracticeTicket(position.instrument(), position.listing(), OrderDraft.Side.SELL, quantity, null, null, null, "")));
            return;
        }
        account(position);
        FxWorkspace desk = workspace.get();
        desk.execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, position.instrument(), position.listing())).thenAccept(selected -> {
            if (!selected.ok()) return;
            desk.execute(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true));
            desk.execute(new WorkspaceCommand.PrepareOrder(WorkspaceState.DEFAULT_GROUP, OrderDraft.Side.SELL, null, quantity, null, null, null));
        });
    }

    /** The orders that hold its pieces, in the account it lies in. */
    void orders(WatchedPosition held) {
        FxWorkspace desk = workspace.get();
        if (desk == null) return;
        account(held.position());
        desk.execute(WorkspaceCommand.OpenPanel.of(PanelKind.ORDERS));
    }

    /** The windows show the account the position lies in, also when that was another one. */
    private void account(OwnPosition position) {
        if (position.practising()) {
            practice().ifPresent(desk -> desk.choose(position.practice()));
            return;
        }
        AccountOverviewController accounts = context.accountOverview();
        if (accounts != null && accounts.practising() && accounts.bankAccountProperty().get() != null) accounts.select(accounts.bankAccountProperty().get());
    }

    private Optional<PracticeDesk> practice() {
        return context.research().find(PracticeDesk.class);
    }

    // ── The stop ────────────────────────────────────────────────

    private Optional<PositionAlarms> alarms() {
        return context.research().find(PositionAlarms.class);
    }

    private Optional<EventViews> events() {
        return context.research().find(EventViews.class);
    }

    /** @param price where it is to lie, as a price of the range; {@code null} for where the course suggests it */
    void stop(WatchedPosition held, BigDecimal price) {
        OwnPosition position = held.position();
        alarm(held, "Stopp", alarms -> price != null ? at(alarms, held, price) : set(alarms, alarms.stopFor(position.practice(), position.instrument(), position.listing())));
    }

    /** Where the course suggests it. */
    void target(WatchedPosition held) {
        OwnPosition position = held.position();
        alarm(held, "Ziel", alarms -> set(alarms, alarms.targetFor(position.practice(), position.instrument(), position.listing())));
    }

    private void alarm(WatchedPosition held, String name, Predicate<PositionAlarms> setting) {
        PositionAlarms alarms = alarms().orElse(null);
        if (alarms == null) return;
        working.run(() -> setting.test(alarms), done -> {
            if (!done) problem.accept((name.equals("Ziel") ? "Für ein Ziel" : "Für einen Stopp") + " bei " + PositionWords.name(held) + " fehlt gerade der Kurs.");
        }, failure -> problem.accept((name.equals("Ziel") ? "Das Ziel" : "Der Stopp") + " ließ sich nicht setzen."));
    }

    private static boolean set(PositionAlarms alarms, Optional<PositionAlarms.Offer> offer) {
        offer.ifPresent(alarms::set);
        return offer.isPresent();
    }

    private boolean at(PositionAlarms alarms, WatchedPosition held, BigDecimal price) {
        OwnPosition position = held.position();
        boolean behind = held.range().underlying();
        Instrument about = behind ? held.link().subject() : position.instrument();
        Listing venue = venue(about, behind ? held.link().listing().orElse(null) : position.listing(), held.range().currency());
        if (venue == null) return false;
        Instant until = held.link().lastDay().map(day -> day.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant()).orElse(null);
        alarms.stopAt(position.practice(), position.instrument(), about, venue, price, held.range().rising(), until);
        return true;
    }

    /** A venue whose prices are the money the price is in; {@code null} without one. */
    private Listing venue(Instrument about, Listing usual, String currency) {
        if (usual != null && (currency.isBlank() || usual.currency().equalsIgnoreCase(currency))) return usual;
        List<Listing> fitting = context.trading().data().listings(InstrumentRef.of(about)).stream().filter(listing -> listing.currency().equalsIgnoreCase(currency)).toList();
        return context.listingPreference().choose(about, fitting).orElse(null);
    }

    // ── Other windows ───────────────────────────────────────────

    /** Opens the plan it came from, or begins one. */
    void plan(WatchedPosition held) {
        FxWorkspace desk = workspace.get();
        if (desk == null) return;
        if (held.plan() != null) {
            TradingWorkbench.of(context).activePlanProperty().set(held.plan().id());
            TradingActions.openPlan(desk);
            return;
        }
        boolean product = held.link().product() && held.link().known();
        TradingWorkbench.PlanRequest request = product ? TradingWorkbench.PlanRequest.about(held.link().subject(), held.link().listing().orElse(null))
                .buying(InstrumentRef.of(held.position().instrument()), held.link().terms().orElse(null))
                : TradingWorkbench.PlanRequest.about(held.position().instrument(), held.position().listing());
        TradingActions.plan(context, desk, request);
    }

    /** The course of what moves the position. */
    void chart(WatchedPosition held) {
        FxWorkspace desk = workspace.get();
        if (desk == null) return;
        boolean behind = held.link().product() && held.link().known();
        desk.execute(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.CHART, behind ? held.link().subject() : held.position().instrument(),
                behind ? held.link().listing().orElse(null) : held.position().listing()));
    }

    void successors(WatchedPosition held) {
        ProductView.successors(context.research(), held.position().instrument());
    }

    void event(WatchedPosition held) {
        if (held.report() != null) events().ifPresent(calendar -> calendar.open(workspace.get(), held.report()));
    }

    @Override public void close() {
        working.close();
    }
}
