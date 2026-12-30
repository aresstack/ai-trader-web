package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.application.alerts.AlertMarket;
import com.aresstack.aitrader.application.alerts.AlertReason;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.news.HeadlineLanguage;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.news.story.NewsDesk;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.pullback.PullbackRadar;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.Spot;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.pullback.CauseFinding;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackCase;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

/**
 * What stands behind a price that has set off an alarm. What the program has at hand comes with the card: figures of
 * this morning, the weightiest report since the last close. What has to be read first comes a moment later: how the
 * share behind a product and the user's own positions stand, a foreign headline in German, and for a share that has
 * fallen without either the reason the pullback radar finds.
 */
final class AlertBackground implements AlertNotices.Background {
    private static final System.Logger LOG = System.getLogger(AlertBackground.class.getName());
    /** A headline that is not translated by then stays as it is. */
    private static final Duration TRANSLATED = Duration.ofSeconds(40);

    private final ResearchServices services;
    private final AlertSupplies supplies;
    private final AlertMarket market;
    private final Function<Listing, Optional<Spot>> prices;
    private final OwnPositions positions;
    private final Clock clock;

    /** @param prices what a venue says now; may block */
    AlertBackground(ResearchServices services, AlertSupplies supplies, AlertMarket market, Function<Listing, Optional<Spot>> prices, OwnPositions positions, Clock clock) {
        this.services = services;
        this.supplies = supplies;
        this.market = market;
        this.prices = prices;
        this.positions = positions;
        this.clock = clock;
    }

    // ── At once ────────────────────────────────────────────────

    @Override public AlertReason reason(Alert alert) {
        if (alert.instrument() == null) return AlertReason.NONE;
        Instrument about = supplies.subject(alert.instrument());
        Instant now = clock.instant();
        AlertReason dated = AlertReason.of(services.find(EventCalendar.class).orElse(null), about, now);
        // A card about a report or a date needs no other report beside it.
        Listing follows = alert.condition().follows(alert);
        if (follows == null) return dated;
        return dated.with(services.find(NewsDesk.class).map(news -> AlertReason.of(news.board().stories(), about, lastClose(follows, now), now, clock.getZone()))
                .orElse(AlertReason.NONE));
    }

    /** What was known then is in the price that everybody calls yesterday's. */
    private Instant lastClose(Listing listing, Instant now) {
        TradingCalendar calendar = market.calendar(listing);
        LocalDate day = calendar.dayOf(now).minusDays(1);
        while (!calendar.tradingDay(day)) day = day.minusDays(1);
        return calendar.sessionEnd(day);
    }

    @Override public String german(String headline) {
        return services.find(NewsInGerman.class).map(known -> known.shown(headline)).orElse(headline);
    }

    // ── A moment later ─────────────────────────────────────────

    @Override public void find(Alert alert, AlertReason known, AlertNotices.Card card) {
        Listing follows = alert.condition().follows(alert);
        if (alert.instrument() == null || follows == null) return;
        ProductLink link = supplies.links().find(alert.instrument());
        Spot moved = spot(link.product() ? link.listing().orElse(null) : follows);
        // Near a barrier the card shows the price of the share already.
        boolean own = follows.equals(alert.listing());
        if (own && link.product() && moved != null) card.beside(link.subject().name() + ": " + course(moved, link.listing().orElseThrow().currency()));
        safely(() -> {
            List<String> mine = positions.on(alert.instrument(), !own ? null : paid -> since(paid, alert, link.product() ? spot(follows) : moved));
            if (!mine.isEmpty()) card.owned(mine);
        });
        if (!known.headline().isEmpty()) safely(() -> translated(known, card));
        else if (known.text().isEmpty()) safely(() -> fallen(link.subject(), moved, market.calendar(follows).dayOf(clock.instant()), card));
    }

    private Spot spot(Listing listing) {
        try {
            return listing == null ? null : prices.apply(listing).orElse(null);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /** "98,40 €, −3,1 % heute". */
    private static String course(Spot spot, String currency) {
        return AlertText.price(spot.price(), currency) + spot.dayChange().map(change -> ", " + AlertText.signedPercent(change.doubleValue()) + " heute").orElse("");
    }

    /** How far this price of the security is from what one piece of it cost in euros, in percent. */
    private Optional<Double> since(BigDecimal paid, Alert alert, Spot now) {
        if (now == null) return Optional.empty();
        return supplies.in(new Money(paid, AlertSupplies.CURRENCY), alert.currency()).filter(cost -> cost.amount().signum() > 0)
                .map(cost -> now.price().doubleValue() / cost.amount().doubleValue() * 100 - 100);
    }

    /** Most news about American shares are in English; the card changes to German when somebody has translated it. */
    private void translated(AlertReason known, AlertNotices.Card card) {
        NewsInGerman german = services.find(NewsInGerman.class).orElse(null);
        String headline = known.headline();
        if (german == null || !german.on() || !german.obstacle().isEmpty() || german.headline(headline).isPresent() || !HeadlineLanguage.foreign(headline)) return;
        Semaphore more = new Semaphore(0);
        long patience = System.nanoTime() + TRANSLATED.toNanos();
        try (Subscription news = german.onChange(more::release)) {
            german.wish(List.of(headline));
            while (german.headline(headline).isEmpty()) {
                if (!german.obstacle().isEmpty() || !more.tryAcquire(patience - System.nanoTime(), TimeUnit.NANOSECONDS)) return;
            }
        } catch (InterruptedException ended) {
            Thread.currentThread().interrupt();
            return;
        }
        card.reported(known.line(german::shown));
    }

    /** Whoever watches a price wants to know why it has fallen; the usual up and down needs no reason. */
    private void fallen(Instrument share, Spot spot, LocalDate today, AlertNotices.Card card) {
        if (share == null || spot == null || spot.dayChange().filter(change -> PullbackSpan.TODAY.notable(change.doubleValue())).isEmpty()) return;
        // Before its home market opens the radar still speaks of the day before.
        services.find(PullbackRadar.class).flatMap(radar -> radar.explain(share, PullbackSpan.TODAY)).map(PullbackCase::pullback)
                .filter(fall -> fall.drop().until().equals(today)).map(Pullback::finding).filter(finding -> finding.state() == CauseFinding.State.FOUND)
                .ifPresent(finding -> card.reported("Grund: " + german(finding.brief())));
    }

    /** One thing that cannot be found out must not keep the rest from the card. */
    private static void safely(Runnable step) {
        try {
            step.run();
        } catch (RuntimeException failure) {
            LOG.log(System.Logger.Level.WARNING, "Zu einem Alarm ist etwas nicht herausgefunden worden", failure);
        }
    }
}
