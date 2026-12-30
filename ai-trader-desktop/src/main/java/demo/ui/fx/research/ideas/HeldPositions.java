package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.ValueAccountPositions;
import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.practice.PracticePosition;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.product.ProductSituations;
import com.aresstack.aitrader.application.trading.position.OwnPosition;
import com.aresstack.aitrader.application.trading.position.PositionMarks;
import com.aresstack.aitrader.application.trading.position.PositionRange;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import com.aresstack.aitrader.domain.ideas.HeldPosition;
import com.aresstack.aitrader.domain.ideas.HeldProduct;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.practice.PracticeDesk;
import com.aresstack.aitrader.application.research.ResearchServices;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * What the user holds, in the depot of the bank and in the practice accounts, as the ideas look at it: a warrant is
 * judged by the share behind it, and its stop and target are those of the plan, the alarm or the order that has them.
 * Blocking, because names and underlyings are asked for.
 */
final class HeldPositions implements Supplier<List<HeldPosition>> {
    private static final Duration PATIENCE = Duration.ofSeconds(10);
    private static final Set<OrderLifecycleStatus> WAITING = EnumSet.of(OrderLifecycleStatus.ACTIVE, OrderLifecycleStatus.ACCEPTED, OrderLifecycleStatus.UNTRIGGERED);

    /**
     * What stands behind a position, for whoever wants to trade it.
     *
     * @param listing the venue it was bought at; {@code null} when unknown
     */
    record Paper(Instrument instrument, Listing listing) {
    }

    private final DesktopContext context;
    private final MarketShares shares;
    private final Function<String, Double> euros;
    private final Clock clock;
    private final ValueAccountPositions valuation = new ValueAccountPositions();
    private final Map<String, Paper> papers = new ConcurrentHashMap<>();
    /** The bank's depot as it was shown last: while the user practises, the windows show the practice account instead. */
    private AccountPortfolio bank;

    /** @param euros what one unit of a currency is worth in euros; {@code null} when unknown */
    HeldPositions(DesktopContext context, MarketShares shares, Function<String, Double> euros, Clock clock) {
        this.context = context;
        this.shares = shares;
        this.euros = euros;
        this.clock = clock;
    }

    @Override public List<HeldPosition> get() {
        List<HeldPosition> all = new ArrayList<>();
        AccountPortfolio depot = depot();
        if (depot != null) for (AccountPosition position : depot.positions()) if (held(position)) all.add(position(position, depot.currency()));
        // The model depots belong to the advisors; what is held there is nothing the user could sell.
        context.research().find(PracticeDesk.class).map(PracticeDesk::positions).orElse(List.of()).stream()
                .filter(position -> !position.model()).forEach(position -> all.add(position(position)));
        return all;
    }

    /** What is actually held, the share itself or the warrant on it. */
    Optional<Paper> paper(HeldPosition position) {
        return Optional.ofNullable(papers.get(key(position)));
    }

    /**
     * What the warrant held is worth with the share at the suggested stop, as a sentence; empty when nobody knows. The marks
     * are prices of the share, but whoever holds a warrant on it sets the stop at the price of the warrant.
     */
    String atStop(PositionAdvice advice) {
        if (advice.stop() == null || !advice.position().derivative()) return "";
        try {
            return paper(advice.position()).flatMap(paper -> situation(paper.instrument()))
                    .flatMap(now -> now.priceAt(advice.stop(), now.today()).map(price -> IdeaText.price(price, now.currency())))
                    .map(price -> "Steht die Aktie bei " + IdeaText.price(advice.stop(), advice.position().security().currency()) + ", ist das Papier etwa " + price + " wert.")
                    .orElse("");
        } catch (RuntimeException unknown) {
            // Without the terms of the product nothing is said about its price.
            return "";
        }
    }

    private static String key(HeldPosition position) {
        return position.security().key() + "|" + position.product() + "|" + position.depot();
    }

    private static boolean held(AccountPosition position) {
        return position.instrumentId() != null && !position.instrumentId().isBlank() && position.quantity() != null && position.quantity().signum() != 0;
    }

    /** The bank's depot; {@code null} while none is known. */
    private synchronized AccountPortfolio depot() {
        AccountOverviewController accounts = context.accountOverview();
        if (accounts == null) return null;
        record Shown(AccountPortfolio portfolio, boolean practising, boolean known) {
        }
        CompletableFuture<Shown> answer = new CompletableFuture<>();
        Platform.runLater(() -> answer.complete(new Shown(accounts.portfolioProperty().get(), accounts.practising(), accounts.bankAccountProperty().get() != null)));
        try {
            Shown shown = answer.get(5, TimeUnit.SECONDS);
            if (!shown.practising()) bank = shown.portfolio();
            else if (!shown.known()) bank = null;
            return bank;
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return null;
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException unanswered) {
            throw new IllegalStateException("Das Depot war gerade nicht lesbar.", unanswered);
        }
    }

    private HeldPosition position(AccountPosition position, String currency) {
        Instrument instrument = instrument(position.instrumentId());
        var value = valuation.value(position, currency, instrument, null, null, clock.instant());
        BigDecimal gain = value.unrealisedProfitPercent();
        // A sale that waits at the bank says where the user wants to get out.
        BrokerOrder stop = sale(position.instrumentId(), order -> order.stop() != null);
        BrokerOrder target = sale(position.instrumentId(), order -> order.stop() == null && order.limit() != null);
        Listing venue = venue(instrument, stop != null ? stop : target);
        boolean known = venue != null;
        return held(new Paper(instrument, venue), null, position.quantity(), gain == null ? null : gain.doubleValue(), known && stop != null ? stop.stop() : null,
                known && target != null ? target.limit() : null, piece(position), currency, null, "");
    }

    /** What the bank values one share at, in the currency of the depot; {@code null} when it does not say. */
    private static BigDecimal piece(AccountPosition position) {
        return position.netValue() == null || position.netValue().signum() <= 0 || position.quantity().signum() <= 0 ? null
                : position.netValue().divide(position.quantity(), MathContext.DECIMAL64);
    }

    /** The newest sale of a kind that waits in the bank's depot; {@code null} for none. */
    private BrokerOrder sale(String instrumentId, Predicate<BrokerOrder> kind) {
        if (context.orders() == null) return null;
        return context.orders().feed().state().orders().stream().filter(order -> instrumentId.equals(order.instrumentId()) && order.side() == OrderDraft.Side.SELL
                        && WAITING.contains(order.status()) && kind.test(order))
                .max(Comparator.comparing(order -> order.created() == null ? Instant.EPOCH : order.created())).orElse(null);
    }

    private Listing venue(Instrument instrument, BrokerOrder order) {
        if (order == null || order.exchangeId() == null) return null;
        try {
            return context.overview().listings(instrument).stream().filter(listing -> order.exchangeId().equals(listing.exchangeId())).findFirst().orElse(null);
        } catch (RuntimeException unreachable) {
            return null;
        }
    }

    private HeldPosition position(PracticePosition position) {
        BigDecimal gain = position.resultPercent();
        LocalDate since = position.since() == null ? null : LocalDate.ofInstant(position.since(), IdeasView.ZONE);
        return held(new Paper(position.instrument(), position.listing()), position.account(), position.quantity(), gain == null ? null : gain.doubleValue(), position.stop(),
                position.target(), position.bid(), position.listing().currency(), since, position.accountName());
    }

    /**
     * @param account the practice account it lies in; {@code null} for the depot of the bank
     * @param stop    the stop of a waiting order in the currency of what is held; {@code null} for none
     * @param target  the target of a waiting order in the currency of what is held; {@code null} for none
     * @param price   what one piece is worth now, in {@code paid}; {@code null} when unknown
     */
    private HeldPosition held(Paper paper, AccountId account, BigDecimal quantity, Double gain, BigDecimal stop, BigDecimal target, BigDecimal price, String paid,
                              LocalDate since, String depot) {
        boolean practice = account != null;
        Instrument instrument = paper.instrument();
        ProductLink link = context.research().findOr(ProductLinks.class, ProductLinks.none()).await(instrument, PATIENCE);
        // A product nobody could look up is shown without a judgement: its own price follows other rules than a share's.
        IdeaSecurity security = link.product() && !link.known() ? new IdeaSecurity("", instrument.id(), "", instrument.name(), instrument.currency(), "", "")
                : shares.of(link.subject());
        HeldPosition position;
        Optional<ProductSituation> situation = link.product() ? situation(instrument) : Optional.empty();
        String currency = paper.listing() != null ? paper.listing().currency() : link.product() || instrument.currency().isBlank() ? paid : instrument.currency();
        // Without knowing what moves it nobody can say where a plan or an alarm on the share ends it.
        PositionRange range = link.product() && situation.isEmpty() || quantity.signum() < 0 ? PositionRange.unknown()
                : range(new OwnPosition(account, "", instrument, paper.listing(), quantity, null, null, currency, null, converted(price, paid, currency), null, null, null,
                stop, target, null), link, situation.orElse(null));
        BigDecimal end = at(range.stop(), range, security), goal = at(range.target(), range, security);
        if (!link.product()) {
            position = new HeldPosition(security, "", quantity, gain, end, goal, since, practice, depot, null, converted(price, paid, security.currency()));
        } else {
            // The quote of the issuer knows more than the depot, which may still show the value of yesterday.
            Double now = practice && gain != null ? gain : situation.flatMap(ProductSituation::profitShare).map(share -> share.doubleValue() * 100).orElse(gain);
            position = new HeldPosition(security, instrument.name(), quantity, now, end, goal, since, practice, depot,
                    situation.map(one -> needs(link, one)).orElse(null),
                    situation.flatMap(one -> one.underlying().map(share -> converted(share, one.underlyingCurrency(), security.currency()))).orElse(null));
        }
        papers.put(key(position), paper);
        return position;
    }

    /** A price of the venue in the currency the share is looked at in; {@code null} without a rate. */
    private BigDecimal converted(BigDecimal price, String from, String to) {
        if (price == null || from == null || from.isBlank() || to == null || to.isBlank() || from.equals(to)) return price;
        Double have = euros.apply(from), want = euros.apply(to);
        return have == null || want == null || want == 0 ? null : PriceLevels.price(price.doubleValue() * have / want);
    }

    /** Where the user has decided to get out: by the plan the position came from, by an alarm or by a waiting order. */
    private PositionRange range(OwnPosition position, ProductLink link, ProductSituation situation) {
        ResearchServices services = context.research();
        TradePlan plan = context.trading() == null ? null : PositionMarks.plan(context.trading().plans().plans(), InstrumentRef.of(position.instrument()),
                InstrumentRef.of(link.subject())).orElse(null);
        return new PositionMarks(services.findOr(CurrencyRates.class, CurrencyRates.none())).range(position, situation, plan,
                services.find(AlertDesk.class).map(AlertDesk::all).orElse(List.of()), clock.instant());
    }

    /** A mark in the currency the share is looked at in; {@code null} for none. */
    private BigDecimal at(PositionRange.Mark mark, PositionRange range, IdeaSecurity security) {
        return mark == null ? null : converted(mark.price(), range.currency(), security.currency());
    }

    private Optional<ProductSituation> situation(Instrument product) {
        try {
            return context.research().find(ProductSituations.class).map(situations -> situations.now(product));
        } catch (RuntimeException unknown) {
            return Optional.empty();
        }
    }

    private static HeldProduct needs(ProductLink link, ProductSituation situation) {
        OptionalLong left = situation.daysLeft();
        return new HeldProduct(link.type().gainsWhenUnderlyingRises(), ProductText.product(link), situation.lastDay().orElse(null),
                left.isPresent() ? left.getAsLong() : null, percent(situation.lossPerDayShare()), move(situation.breakEven()), move(situation.strike()),
                link.type().hasBarrier() ? move(situation.barrier()) : null, situation.knockedOut() || link.ended(situation.today()), ProductText.sentence(situation));
    }

    private static Double percent(Optional<BigDecimal> fraction) {
        return fraction.map(value -> value.doubleValue() * 100).orElse(null);
    }

    private static Double move(Optional<ProductSituation.Level> level) {
        return percent(level.map(ProductSituation.Level::move));
    }

    private Instrument instrument(String id) {
        MarketOverview overview = context.overview();
        try {
            return overview.instrument(id).orElseGet(() -> new Instrument(id, id, "", ""));
        } catch (RuntimeException unknown) {
            return new Instrument(id, id, "", "");
        }
    }
}
