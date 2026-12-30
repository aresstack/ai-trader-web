package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.ValueAccountPositions;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.product.ProductSituations;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.ideas.HeldPosition;
import com.aresstack.aitrader.domain.ideas.HeldProduct;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.ProductText;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * What the user holds, as the ideas look at it: a warrant is judged by the share behind it. Reads the depot shown in
 * the windows; blocking, because names and underlyings are asked for.
 */
final class HeldPositions implements Supplier<List<HeldPosition>> {
    private static final Duration PATIENCE = Duration.ofSeconds(10);

    private final DesktopContext context;
    private final MarketShares shares;
    private final Clock clock;
    private final ValueAccountPositions valuation = new ValueAccountPositions();
    /** The warrants and certificates among the positions, by what the ideas know of them. */
    private final Map<String, Instrument> products = new ConcurrentHashMap<>();

    HeldPositions(DesktopContext context, MarketShares shares, Clock clock) {
        this.context = context;
        this.shares = shares;
        this.clock = clock;
    }

    @Override public List<HeldPosition> get() {
        List<HeldPosition> all = new ArrayList<>();
        AccountPortfolio depot = depot();
        if (depot != null) for (AccountPosition position : depot.positions()) if (held(position)) all.add(position(position, depot.currency()));
        return all;
    }

    /** The warrant or certificate behind a position; empty for a share. */
    Optional<Instrument> product(HeldPosition position) {
        return Optional.ofNullable(products.get(key(position)));
    }

    private static String key(HeldPosition position) {
        return position.security().key() + "|" + position.product();
    }

    private static boolean held(AccountPosition position) {
        return position.instrumentId() != null && !position.instrumentId().isBlank() && position.quantity() != null && position.quantity().signum() != 0;
    }

    /** The depot as the windows show it; {@code null} while none is known. */
    private AccountPortfolio depot() {
        AccountOverviewController accounts = context.accountOverview();
        if (accounts == null) return null;
        CompletableFuture<AccountPortfolio> answer = new CompletableFuture<>();
        Platform.runLater(() -> answer.complete(accounts.portfolioProperty().get()));
        try {
            return answer.get(5, TimeUnit.SECONDS);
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
        return held(instrument, position.quantity(), gain == null ? null : gain.doubleValue());
    }

    private HeldPosition held(Instrument instrument, BigDecimal quantity, Double gain) {
        ProductLink link = context.research().findOr(ProductLinks.class, ProductLinks.none()).await(instrument, PATIENCE);
        // A product nobody could look up is shown without a judgement: its own price follows other rules than a share's.
        IdeaSecurity security = link.product() && !link.known() ? new IdeaSecurity("", instrument.id(), "", instrument.name(), instrument.currency(), "", "")
                : shares.of(link.subject());
        if (!link.product()) return new HeldPosition(security, "", quantity, gain, null, null, null, false, "");
        Optional<ProductSituation> situation = situation(instrument);
        // The quote of the issuer knows more than the depot, which may still show the value of yesterday.
        Double now = situation.flatMap(ProductSituation::profitShare).map(share -> share.doubleValue() * 100).orElse(gain);
        HeldPosition position = new HeldPosition(security, instrument.name(), quantity, now, null, null, null, false, "",
                situation.map(one -> needs(link, one)).orElse(null));
        products.put(key(position), instrument);
        return position;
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
