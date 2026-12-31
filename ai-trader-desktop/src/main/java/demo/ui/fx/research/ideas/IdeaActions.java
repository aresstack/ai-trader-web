package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertRequest;
import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.finder.Opinion;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.trader.PositionSize;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.PickInstrument.Chart;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaProduct;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.ideas.WatchIdea;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.practice.PracticeTicket;
import demo.ui.fx.research.finder.FinderDesk;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.scene.Node;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;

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
        with(security, desk.instruments()::find, then);
    }

    private void with(IdeaSecurity security, Function<IdeaSecurity, IdeaInstruments.Found> how, Consumer<IdeaInstruments.Found> then) {
        Optional<IdeaInstruments.Found> known = desk.instruments().known(security);
        if (known.isPresent()) {
            then.accept(known.get());
            return;
        }
        IdeasDesk.aside(() -> {
            IdeaInstruments.Found found = how.apply(security);
            IdeasDesk.ui(() -> then.accept(found));
        });
    }

    /** What a line is about: the paper that is held, else the share. Goes on with it on the JavaFX thread; not at all for a line about none. */
    private void with(BoardLine line, Function<IdeaSecurity, IdeaInstruments.Found> how, Consumer<IdeaInstruments.Found> then) {
        Optional<IdeaInstruments.Found> held = held(line);
        if (held.isPresent()) then.accept(held.get());
        else if (line.security() != null) with(line.security(), how, then);
    }

    private Optional<IdeaInstruments.Found> held(BoardLine line) {
        return line instanceof BoardLine.Held held ? desk.paper(held.advice().position()).map(paper -> new IdeaInstruments.Found(paper.instrument(), paper.listing()))
                : Optional.empty();
    }

    /** What the user calls an idea source. */
    String source(String id) {
        return desk.ideas().sourceName(id);
    }

    /** Why an idea of the book that still runs is not proposed at the moment; empty for one that is. */
    String absence(IdeaEntry entry) {
        return desk.ideas().absence(entry);
    }

    // ---- other windows

    /** Hands what a line is about to all windows that go by the list. */
    void pick(BoardLine line, Chart chart) {
        if (workspace != null) with(line, desk.instruments()::find, found -> workspace.pick(found.instrument(), found.listing(), chart));
    }

    /** What a line is about, to be carried to another window or compared with what the windows show; empty for a line about none. */
    Optional<InstrumentTransfer> about(BoardLine line) {
        IdeaSecurity share = line.security();
        if (share == null) return Optional.empty();
        return Optional.of(held(line).or(() -> desk.instruments().known(share)).map(IdeaActions::transfer).orElseGet(() -> InstrumentTransfer.byId(share.key(), share.name())));
    }

    private static InstrumentTransfer transfer(IdeaInstruments.Found found) {
        boolean own = found.listing() != null && found.listing().instrumentId().equals(found.instrument().id());
        return InstrumentTransfer.of(found.instrument(), own ? found.listing() : null);
    }

    /** What the program can do with the security of a line, as in every other list. */
    void menu(BoardLine line, Node owner, double x, double y) {
        with(line, desk.instruments()::quick, found -> {
            // The window may have been closed while the share was looked up.
            if (owner.getScene() != null) InstrumentActions.show(context.research(), new InstrumentActions.Target(found.instrument(), found.listing(), null, PanelKind.IDEAS, owner), x, y);
        });
    }

    /** The search for the products of a kind that gain when the idea comes true, with its stop and its target. */
    void search(TradeIdea idea, TraderProfile.Product kind) {
        if (workspace == null) return;
        int days = (int) Math.max(1, ChronoUnit.DAYS.between(desk.today(), IdeaText.ends(idea)));
        Opinion opinion = new Opinion(idea.direction() == IdeaDirection.RISING ? View.RISES : View.FALLS, Opinion.Level.at(idea.levels().target()), days,
                Opinion.Level.at(idea.levels().stop()), null, null);
        ProductFamily[] families = Stream.of(ProductFamily.values()).filter(family -> family.product() == kind).toArray(ProductFamily[]::new);
        with(idea.security(), found -> context.research().find(FinderDesk.class).ifPresent(finder ->
                finder.open(FittingProducts.Request.of(found.instrument(), opinion).in(idea.security().currency()).of(families))));
    }

    // ---- the order ticket

    /** Why this line cannot be bought; empty when it can. */
    static String gap(TradeIdea idea, ProductTable.Way way) {
        if (way == null) return "Dazu ist noch nichts gewählt.";
        if (!way.real()) return "Genau diesen Schein gibt es nicht zu kaufen. „Suchen“ zeigt die, die es gibt.";
        return way.product() == null && idea.direction() == IdeaDirection.FALLING ? "Auf fallende Kurse setzt man mit einem Schein, nicht mit der Aktie." : "";
    }

    /** Why the purchase cannot be prepared at the bank; empty when it can. */
    static String orderGap(TradeIdea idea, ProductTable.Way way) {
        String gap = gap(idea, way);
        if (!gap.isEmpty()) return gap;
        BigDecimal quantity = way.quantity();
        return quantity == null || quantity.signum() <= 0 ? "Für ein Stück reicht das Risiko nicht, das du in „Mein Handel“ erlaubst." : "";
    }

    boolean canPractise() {
        return practice().isPresent();
    }

    private Optional<PracticeDesk> practice() {
        return context.research().find(PracticeDesk.class);
    }

    /**
     * Fills the order ticket of the practice account with the purchase of what was chosen, the share or the product on
     * it; its prices at the stop and at the target of the idea go with it. Nothing is sent before the user presses send there.
     */
    void practise(TradeIdea idea, ProductTable.Way way) {
        practice().filter(desk -> gap(idea, way).isEmpty()).ifPresent(practice -> bought(idea, way, paper -> practice.prepare(new PracticeTicket(paper.instrument(),
                paper.listing(), OrderDraft.Side.BUY, pieces(practice, way.size().orElse(null)), paper.limit(), paper.stop(), paper.target(),
                "Idee: " + desk.ideas().sourceName(idea.leadSource())))));
    }

    /** @param limit {@code null} when the price of the idea is one of days ago */
    private record Paper(Instrument instrument, Listing listing, BigDecimal limit, BigDecimal stop, BigDecimal target) {
    }

    /** What is really bought, in the currency of its venue. Goes on with it on the JavaFX thread. */
    private void bought(TradeIdea idea, ProductTable.Way way, Consumer<Paper> then) {
        if (way.product() == null) {
            with(idea.security(), found -> {
                Function<BigDecimal, BigDecimal> price = price(idea.security(), found.listing());
                then.accept(new Paper(found.instrument(), found.listing(), price.apply(idea.levels().entry()), price.apply(idea.levels().stop()), price.apply(idea.levels().target())));
            });
            return;
        }
        IdeaProduct product = way.product();
        // Issuers and exchanges quote products in euros; without a rate the figures of the idea are none.
        boolean euros = "EUR".equals(product.currency());
        product(idea, product, instrument -> then.accept(new Paper(instrument, null, euros ? way.limit() : null, euros ? rounded(product.atStop()) : null,
                euros ? rounded(product.atTarget()) : null)));
    }

    /** Finds a product at the broker in the background and goes on with it on the JavaFX thread; says so when there is none. */
    void product(TradeIdea idea, IdeaProduct product, Consumer<Instrument> then) {
        IdeasDesk.aside(() -> {
            Instrument found;
            try {
                found = desk.instruments().product(product.terms().product()).orElse(null);
            } catch (RuntimeException unreachable) {
                tell(IdeaText.shortly(product) + ": Der Broker antwortet gerade nicht.");
                return;
            }
            if (found == null) {
                tell(IdeaText.shortly(product) + " (" + product.terms().product().key() + ") ist beim Broker nicht zu finden. „Suchen“ zeigt andere.");
                return;
            }
            // Whoever trades the product later finds the way back to the share.
            context.research().find(ProductLinks.class).ifPresent(links -> links.learn(found, desk.instruments().find(idea.security()).instrument(), product.terms()));
            IdeasDesk.ui(() -> then.accept(found));
        });
    }

    private void tell(String problem) {
        IdeasDesk.ui(() -> {
            if (workspace != null) workspace.reportFailure(problem);
        });
    }

    /** A price of a product as an order takes it; {@code null} for one that would be worth nothing there. */
    private static BigDecimal rounded(double price) {
        BigDecimal rounded = BigDecimal.valueOf(price).setScale(price < 1 ? 3 : 2, RoundingMode.HALF_UP);
        return rounded.signum() > 0 ? rounded : null;
    }

    /** No more than the play money of the practice account pays for; {@code null} when that is not even one piece. */
    private static BigDecimal pieces(PracticeDesk practice, PositionSize size) {
        if (size == null || size.none() || size.stake().amount().signum() <= 0) return null;
        BigDecimal money = practice.broker().available(practice.account());
        if (size.stake().amount().compareTo(money) <= 0) return size.quantity();
        // A little less, because the fee has to be paid as well.
        BigDecimal affordable = size.quantity().multiply(money).multiply(new BigDecimal("0.98")).divide(size.stake().amount(), 0, RoundingMode.DOWN);
        return affordable.signum() > 0 ? affordable : null;
    }

    /** The prices of an idea in the currency of a venue; {@code null} when no exchange rate is known. */
    private Function<BigDecimal, BigDecimal> price(IdeaSecurity security, Listing listing) {
        if (listing == null || listing.currency() == null || listing.currency().isBlank() || listing.currency().equals(security.currency())) return value -> value;
        Double have = desk.euros(security.currency()), want = desk.euros(listing.currency());
        return value -> value == null || have == null || want == null || want == 0 ? null : PriceLevels.price(value.doubleValue() * have / want);
    }

    /** Fills the order ticket of the bank's depot with the purchase of what was chosen; the user checks it there and decides. */
    void order(TradeIdea idea, ProductTable.Way way) {
        if (!orderGap(idea, way).isEmpty()) return;
        bought(idea, way, paper -> ticket(paper.instrument(), paper.listing(), OrderDraft.Side.BUY, paper.limit() == null ? null : OrderDraft.Type.LIMIT, way.quantity(),
                paper.limit()));
    }

    /** How many pieces the advice is about: a part of them, or all. */
    static BigDecimal pieces(PositionAdvice advice) {
        BigDecimal held = advice.position().quantity();
        if (held == null || advice.action() != PositionAdvice.Action.TAKE_PARTIAL) return held;
        BigDecimal half = held.divide(BigDecimal.TWO, 0, RoundingMode.UP);
        return half.compareTo(held) > 0 ? held : half;
    }

    /** Fills the order ticket with the sale of what is held, in the account it is held in. */
    void sell(PositionAdvice advice) {
        HeldPositions.Paper paper = desk.paper(advice.position()).orElse(null);
        if (paper == null) return;
        BigDecimal quantity = pieces(advice);
        if (!advice.position().practice()) {
            ticket(paper.instrument(), paper.listing(), OrderDraft.Side.SELL, null, quantity, null);
            return;
        }
        practice().ifPresent(practice -> {
            // The ticket opens in the account that holds the position; there may be several.
            practice.positions().stream().filter(position -> !position.model() && position.instrument().id().equals(paper.instrument().id())
                    && position.accountName().equals(advice.position().depot())).findFirst().ifPresent(position -> practice.choose(position.account()));
            practice.prepare(new PracticeTicket(paper.instrument(), paper.listing(), OrderDraft.Side.SELL, quantity, null, null, null, ""));
        });
    }

    private void ticket(Instrument instrument, Listing listing, OrderDraft.Side side, OrderDraft.Type type, BigDecimal quantity, BigDecimal limit) {
        if (workspace == null) return;
        // The bank's depot, also when the windows show the practice account at the moment.
        AccountOverviewController accounts = context.accountOverview();
        if (accounts != null && accounts.practising() && accounts.bankAccountProperty().get() != null) accounts.select(accounts.bankAccountProperty().get());
        workspace.execute(WorkspaceCommand.PrepareOrder.of(instrument, listing).with(side, type, quantity, limit));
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
