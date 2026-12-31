package demo.ui.fx.trading;

import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.trading.plan.PlanAlarms;
import com.aresstack.aitrader.application.trading.plan.PlanEditor;
import com.aresstack.aitrader.application.trading.plan.PlanOrder;
import com.aresstack.aitrader.application.trading.plan.PlanPrice;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.practice.PracticeTicket;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * From the plan to the deed: its prices watched by alarms, its purchase filled into the order ticket of the practice
 * account or into that of the bank's depot. Nothing in here sends an order; the ticket stays with the user.
 */
final class PlanDeeds {
    private static final String ORIGIN = "Handelsplan";
    /** Room the three buttons need when they carry their words. */
    static final double WORDS = 232;

    /** A button that says why it is greyed out; a disabled one shows no tooltip itself. */
    private static final class Deed extends HBox {
        private final ButtonBase button;
        private final Tooltip tip = PlanPriceField.tip(" .");

        Deed(ButtonBase button, String id, String name, String icon) {
            super(button);
            this.button = button;
            button.setId(id);
            button.setText(name);
            button.setAccessibleText(name);
            button.setGraphic(Icons.of(icon, 14));
            button.setGraphicTextGap(5);
            button.setMinWidth(Region.USE_PREF_SIZE);
            button.getStyleClass().add("plan-deed");
            Tooltip.install(this, tip);
        }

        /** @param gap why it cannot be done; empty when it can */
        void show(String gap, String what) {
            button.setDisable(!gap.isEmpty());
            tip.setText(gap.isEmpty() ? what : gap);
        }
    }

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final PlanEditor editor;
    private final BooleanSupplier keep;
    private final BiConsumer<String, Boolean> say;
    private final Async looking;
    private final ToggleButton watch = new ToggleButton();
    private final Deed alarms = new Deed(watch, "plan-alarms", "Alarme", Icons.BELL);
    private final Deed practise = new Deed(new Button(), "plan-practise", "Üben", Icons.FLASK);
    private final Deed order = new Deed(new Button(), "plan-order", "Order", Icons.TICKET);

    /**
     * @param keep keeps what was entered; false, with a word to the user, when something is still missing
     * @param say  a word about what was done; true for a problem
     */
    PlanDeeds(DesktopContext context, FxWorkspace workspace, PlanEditor editor, BooleanSupplier keep, BiConsumer<String, Boolean> say) {
        this.context = context;
        this.workspace = workspace;
        this.editor = editor;
        this.keep = keep;
        this.say = say;
        looking = new Async(context.worker());
        watch.setOnAction(event -> watch(watch.isSelected()));
        practise.button.setOnAction(event -> buy(this::practise));
        order.button.setOnAction(event -> buy(this::order));
    }

    Node[] buttons() {
        return new Node[] {alarms, practise, order};
    }

    /** The one that goes to the practice account, for a place that offers this alone. */
    Node practise() {
        return practise;
    }

    /** What that button does, for a menu; says why when it cannot be done. */
    void startPractice() {
        show();
        if (practise.button.isDisabled()) say.accept(practise.tip.getText(), true);
        else practise.button.fire();
    }

    /** @param room whether there is room for more than the icons */
    void words(boolean room) {
        for (Deed deed : List.of(alarms, practise, order)) deed.button.setContentDisplay(room ? ContentDisplay.LEFT : ContentDisplay.GRAPHIC_ONLY);
    }

    private Optional<PlanAlarms> planAlarms() {
        return context.research().find(PlanAlarms.class).filter(PlanAlarms::possible);
    }

    private Optional<PracticeDesk> practice() {
        return context.research().find(PracticeDesk.class);
    }

    /** What can be done with the plan as it stands. */
    void show() {
        Set<PlanPrice> on = planAlarms().map(found -> found.on(plan())).orElse(Set.of());
        watch.setSelected(!on.isEmpty());
        String watched = on.stream().map(PlanPrice::label).collect(Collectors.joining(", ")).replaceFirst(", (?=[^,]*$)", " und ");
        String over = PlanOrder.over(editor).orElse("");
        alarms.show(planAlarms().isEmpty() ? "Kursalarme sind gerade nicht verfügbar." : !over.isEmpty() && on.isEmpty() ? over
                        : editor.prices().isEmpty() ? "Es fehlen noch Einstieg, Stopp und Ziel." : "",
                on.isEmpty() ? "Meldet sich, wenn der Kurs Einstieg, Stopp oder Ziel erreicht." : "Alarm an " + watched + ". Ein Klick schaltet ab.");
        String gap = PlanOrder.gap(editor).orElse("");
        practise.show(!gap.isEmpty() ? gap : practice().isEmpty() ? "Das Übungskonto ist gerade nicht verfügbar." : workspace == null ? "Das Orderfenster ist gerade nicht verfügbar." : "",
                "Füllt den Kauf im Übungskonto aus, mit Stopp und Ziel. Losgeschickt wird er erst dort.");
        AccountOverviewController accounts = context.accountOverview();
        order.show(!gap.isEmpty() ? gap : accounts == null || accounts.bankAccountProperty().get() == null ? "Dafür muss dein Depot bei der Bank verbunden sein."
                : workspace == null ? "Das Orderfenster ist gerade nicht verfügbar." : "", "Füllt den Kauf in der Order für dein Depot aus. Losgeschickt wird hier nichts.");
    }

    private PlanId plan() {
        return editor.basis() == null ? null : editor.plan().map(TradePlan::id).orElse(null);
    }

    // ---- alarms ----

    private void watch(boolean wanted) {
        PlanAlarms desk = planAlarms().orElse(null);
        // The alarms belong to a kept plan, so that they go along with it.
        if (desk != null && editor.basis() != null && (!wanted || keep.getAsBoolean())) {
            try {
                if (!wanted) desk.remove(plan());
                else {
                    Set<PlanPrice> on = desk.set(editor.plan().orElseThrow(), editor.basis().share(), editor.basis().listing(), editor.basis().price());
                    if (!on.contains(PlanPrice.ENTRY)) say.accept("Am Einstieg steht der Kurs schon, dort braucht es keinen Alarm.", false);
                }
            } catch (RuntimeException refused) {
                say.accept(refused.getMessage() == null ? "Die Alarme wurden nicht gesetzt." : refused.getMessage(), true);
            }
        }
        show();
    }

    // ---- buying ----

    /** The purchase with the security as the broker knows it. */
    private record Purchase(PlanOrder order, Instrument instrument, Listing listing, Money stake) {
    }

    /** What is ordered is kept in the plan first, as far as that is possible; a plan without a sentence can be bought as well. */
    private void buy(Consumer<Purchase> then) {
        if (editor.basis() == null || PlanOrder.gap(editor).isPresent()) return;
        if (editor.missing().isEmpty() && editor.changed()) keep.getAsBoolean();
        PlanOrder planned = PlanOrder.of(editor);
        Money stake = editor.outlook().orElseThrow().stake();
        Instrument share = editor.basis().share();
        if (planned.itself()) {
            then.accept(new Purchase(planned, share, editor.basis().listing(), stake));
            return;
        }
        DerivativeTerms terms = editor.product().map(product -> product.terms()).orElse(null);
        String name = editor.product().map(product -> product.name()).filter(text -> !text.isBlank()).orElse(planned.product().label());
        looking.run(() -> atTheBank(context, planned.product(), share, terms), found -> found.ifPresentOrElse(product -> then.accept(new Purchase(planned, product, null, stake)),
                () -> say.accept(name + " ist bei deiner Bank gerade nicht zu finden.", true)), failure -> say.accept("Deine Bank antwortet gerade nicht.", true));
    }

    /**
     * What a plan buys, as the broker knows it. Blocking.
     *
     * @param share what the plan is about; whoever comes across the product later finds the way back to it
     * @param terms {@code null} while nobody knows them
     */
    static Optional<Instrument> atTheBank(DesktopContext context, InstrumentRef product, Instrument share, DerivativeTerms terms) {
        Optional<Instrument> found = context.trading().data().instrument(product);
        if (!product.sameInstrument(InstrumentRef.of(share))) {
            found.ifPresent(paper -> context.research().find(ProductLinks.class).ifPresent(links -> links.learn(paper, share, terms)));
        }
        return found;
    }

    private void practise(Purchase purchase) {
        PracticeDesk desk = practice().orElse(null);
        if (desk == null) return;
        PlanOrder planned = purchase.order();
        BigDecimal pieces = affordable(planned.pieces(), purchase.stake().amount(), desk.broker().available(desk.account()));
        if (pieces == null) say.accept("Dein Übungsgeld reicht für kein Stück.", true);
        else if (pieces.compareTo(planned.pieces()) < 0) say.accept("Dein Übungsgeld reicht für " + TradingText.quantity(pieces) + " Stück.", false);
        desk.prepare(new PracticeTicket(purchase.instrument(), purchase.listing(), OrderDraft.Side.BUY, pieces, planned.limit(), planned.stop(), planned.target(), ORIGIN,
                planned.from(), planned.until()));
    }

    /** No more than the play money pays for; {@code null} when that is not even one piece. */
    static BigDecimal affordable(BigDecimal pieces, BigDecimal stake, BigDecimal money) {
        if (stake.signum() <= 0 || stake.compareTo(money) <= 0) return pieces;
        // A little less, because the fee has to be paid as well.
        BigDecimal fewer = pieces.multiply(money).multiply(new BigDecimal("0.98")).divide(stake, 0, RoundingMode.DOWN);
        return fewer.signum() > 0 ? fewer : null;
    }

    private void order(Purchase purchase) {
        // The bank's depot, also when the windows show the practice account at the moment.
        AccountOverviewController accounts = context.accountOverview();
        if (accounts != null && accounts.practising() && accounts.bankAccountProperty().get() != null) accounts.select(accounts.bankAccountProperty().get());
        PlanOrder planned = purchase.order();
        OrderDraft.Type type = planned.from() != null ? OrderDraft.Type.STOP : planned.limit() != null ? OrderDraft.Type.LIMIT : null;
        workspace.execute(new WorkspaceCommand.PrepareOrder(purchase.instrument(), purchase.listing(), null, OrderDraft.Side.BUY, type, planned.pieces(),
                planned.limit(), planned.from(), planned.until()));
    }

    void close() {
        looking.close();
    }
}
