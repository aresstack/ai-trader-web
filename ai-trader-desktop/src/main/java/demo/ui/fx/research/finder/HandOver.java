package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.domain.InstrumentSearchResult;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.practice.PracticeTicket;
import demo.ui.fx.research.alerts.AlertActions;
import demo.ui.fx.research.news.MarketIntelUi;
import demo.ui.fx.watchlist.StarButton;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.scene.Node;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Takes a product from the list on to where something is done with it: the order window, the practice account, the
 * watchlist, an alarm, the chart. Nothing here sends an order; checking and sending stay with the user.
 *
 * <p>The list knows a product only by its number. Before anything else can be done with it the broker is asked for it.
 */
final class HandOver {
    static final String OFFLINE = Offline.NEEDED;

    /**
     * What is handed over.
     *
     * @param terms the terms as far as they are known, or null
     * @param share whether it is the underlying itself and no product
     */
    record Paper(InstrumentRef reference, DerivativeTerms terms, boolean share) {
        static Paper of(FittingProduct product) {
            return new Paper(product.product(), product.answer().terms(), product.family() == ProductFamily.SHARE);
        }

        /** A row of the provider's own list. */
        static Paper of(DerivativeHit hit, DerivativeTerms terms) {
            return new Paper(new InstrumentRef("", hit.wkn(), hit.isin(), hit.name()), terms, false);
        }
    }

    private final FinderDesk desk;
    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final Consumer<String> say;
    private final Map<String, Instrument> resolved = new HashMap<>();

    /** @param say shows a sentence when something did not work */
    HandOver(FinderDesk desk, FxWorkspace workspace, Consumer<String> say) {
        this.desk = desk;
        this.context = desk.context();
        this.workspace = workspace;
        this.say = say;
    }

    boolean online() {
        return context.connection() == null || context.connection().state() == ConnectionController.State.CONNECTED;
    }

    /** The product as the other windows know it; as long as the broker was not asked, with little more than its number. */
    Instrument instrument(FittingProduct product, Instrument underlying) {
        return instrument(Paper.of(product), underlying);
    }

    Instrument instrument(Paper paper, Instrument underlying) {
        return paper.share() ? underlying : resolved.getOrDefault(paper.reference().key(), ProductLinks.instrument(paper.reference()));
    }

    /** Finds out early what a later click needs, for the product somebody looks at. */
    void prepare(FittingProduct product, Instrument underlying) {
        prepare(Paper.of(product), underlying);
    }

    void prepare(Paper paper, Instrument underlying) {
        if (paper.share() || !online() || resolved.containsKey(paper.reference().key())) return;
        InstrumentRef reference = paper.reference();
        context.worker().execute(() -> {
            try {
                find(reference).ifPresent(found -> Platform.runLater(() -> resolved.put(reference.key(), found)));
            } catch (RuntimeException later) {
                // The click itself asks again and says what went wrong.
            }
        });
        learn(paper, underlying);
    }

    // ── Where it goes ───────────────────────────────────────────

    /** Fills in the order window for the depot that is chosen there. */
    void order(FittingProduct product, Instrument underlying) {
        order(Paper.of(product), underlying, product.answer().quantity(), product.answer().ask());
    }

    /**
     * @param quantity null when nobody has said how many
     * @param limit    the price it is offered at, or null
     */
    void order(Paper paper, Instrument underlying, BigDecimal quantity, BigDecimal limit) {
        with(paper, underlying, (instrument, listing) -> workspace.execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, instrument, listing)).thenAccept(selected -> {
            if (!selected.ok()) return;
            workspace.execute(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true));
            workspace.execute(new WorkspaceCommand.PrepareOrder(WorkspaceState.DEFAULT_GROUP, OrderDraft.Side.BUY, OrderDraft.Type.LIMIT, quantity, limit, null, null));
        }));
    }

    boolean practice() {
        return context.research().find(PracticeDesk.class).isPresent();
    }

    /** The same in the practice account, with stop and target as prices of the product. */
    void practise(FittingProduct product, Instrument underlying) {
        ProductAnswer answer = product.answer();
        with(Paper.of(product), underlying, (instrument, listing) -> context.research().find(PracticeDesk.class).ifPresent(practice -> practice.prepare(
                new PracticeTicket(instrument, listing, OrderDraft.Side.BUY, answer.quantity(), answer.ask(), level(answer.badCase().price(), answer.bid(), false), level(answer.atTarget().price(), answer.bid(), true),
                        "Suche: " + underlying.name()))));
    }

    /** A price of the product as the order window takes it; null where it would not be a stop or a target at all. */
    private static BigDecimal level(BigDecimal price, BigDecimal now, boolean above) {
        if (price == null || price.signum() <= 0 || now != null && (above ? price.compareTo(now) <= 0 : price.compareTo(now) >= 0)) return null;
        return price.setScale(price.compareTo(BigDecimal.ONE) < 0 ? 3 : 2, RoundingMode.HALF_UP);
    }

    /** The star of the product that is shown; it asks for the product whenever it is drawn or clicked. */
    StarButton star(Supplier<InstrumentTransfer> product) {
        return new StarButton(context, workspace, product);
    }

    boolean alarms() {
        return context.research().find(AlertActions.class).isPresent();
    }

    /** An alarm on the product; the strip offers the distance to the barrier for one that has it. */
    void alarm(FittingProduct product, Instrument underlying, Node owner) {
        with(Paper.of(product), underlying, (instrument, listing) -> {
            var at = owner.getScene() == null ? null : owner.localToScreen(0, owner.getLayoutBounds().getHeight() + 2);
            if (at != null) context.research().find(AlertActions.class).ifPresent(alarms -> alarms.open(owner, at.getX(), at.getY(), instrument, listing, null));
        });
    }

    void chart(FittingProduct product, Instrument underlying) {
        chart(Paper.of(product), underlying);
    }

    void chart(Paper paper, Instrument underlying) {
        with(paper, underlying, (instrument, listing) -> workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.CHART, instrument, listing)));
    }

    void page(FittingProduct product) {
        MarketIntelUi.browse(product.page());
    }

    // ── The broker's record of it ───────────────────────────────

    /** Goes on with the product and its venue on the FX thread, or says why it cannot. */
    private void with(Paper paper, Instrument underlying, BiConsumer<Instrument, Listing> next) {
        learn(paper, underlying);
        if (!online()) {
            say.accept(OFFLINE);
            return;
        }
        boolean share = paper.share();
        InstrumentRef reference = paper.reference();
        Instrument known = share ? underlying : resolved.get(reference.key());
        context.worker().execute(() -> {
            try {
                Optional<Instrument> found = known != null ? Optional.of(known) : find(reference);
                if (found.isEmpty()) {
                    Platform.runLater(() -> say.accept(reference.label() + " ist beim Broker nicht zu finden."));
                    return;
                }
                Instrument instrument = found.get();
                Listing listing = context.listingPreference().choose(instrument, context.overview().listings(instrument)).orElse(null);
                Platform.runLater(() -> {
                    if (!share) resolved.put(reference.key(), instrument);
                    next.accept(instrument, listing);
                });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> say.accept(failure.getMessage() == null ? "Der Broker hat nicht geantwortet." : failure.getMessage()));
            }
        });
    }

    private Optional<Instrument> find(InstrumentRef reference) {
        InstrumentSearchResult result = context.overview().findInstruments(reference.key());
        List<Instrument> found = result.instruments();
        return found.stream().filter(each -> !reference.wkn().isBlank() && reference.wkn().equalsIgnoreCase(each.wkn()) || !reference.isin().isBlank() && reference.isin().equalsIgnoreCase(each.isin()))
                .findFirst().or(() -> found.size() == 1 ? Optional.of(found.getFirst()) : Optional.empty());
    }

    /** Whoever looks at the product elsewhere then knows its share without looking it up. */
    private void learn(Paper paper, Instrument underlying) {
        if (!paper.share() && underlying != null) desk.links().learn(instrument(paper, underlying), underlying, paper.terms());
    }
}
