package demo.ui.fx.research.school;

import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.application.school.LossReview;
import com.aresstack.aitrader.application.school.Schooling;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.practice.PracticeBooking;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.school.Lesson;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.practice.PracticeWords;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Offers a lesson at the moment it helps, as a notice that leaves by itself: when the search for products is opened for
 * the first time, and after the first loss in the practice account. Each offer comes once, and none when the user has
 * switched them off in the menu of the school's window.
 */
final class SchoolOffers implements AutoCloseable {
    /** Under these names the school remembers what it has offered. */
    static final String SEARCH = "produktsuche", LOSS = "verlust-im-uebungskonto";
    private static final String FIND_A_WARRANT = "derivate/optionsschein-auswaehlen";
    private static final List<String> MINUTES = List.of("einer Minute", "zwei Minuten", "drei Minuten", "vier Minuten", "fünf Minuten",
            "sechs Minuten", "sieben Minuten", "acht Minuten", "neun Minuten", "zehn Minuten");
    /** So long the program may look for what a product depends on. */
    private static final Duration PATIENCE = Duration.ofSeconds(20);

    private final School school;
    private final LessonPlayer player;
    private final DesktopContext context;
    /** The bookings that were there before, or that were looked at. */
    private final Set<String> seen = ConcurrentHashMap.newKeySet();
    private Subscription following = () -> { };

    SchoolOffers(School school, LessonPlayer player) {
        this.school = school;
        this.player = player;
        context = school.context();
        context.research().find(PracticeDesk.class).ifPresent(this::follow);
    }

    // ── The search for products ────────────────────────────────

    /** The user has opened the search for warrants. On the JavaFX thread. */
    void searchOpened() {
        school.whenRead(schooling -> schooling.library().lesson(FIND_A_WARRANT)
                .filter(lesson -> schooling.standing(lesson) == Schooling.Standing.OPEN)
                .ifPresent(lesson -> offer(schooling, SEARCH, lesson,
                        "In " + MINUTES.get(Math.clamp(lesson.minutes(), 1, MINUTES.size()) - 1) + ": den richtigen Optionsschein finden",
                        LearnPage.advisor(lesson.advisor()).name() + " zeigt es dir im Programm, danach probierst du es selbst.", null)));
    }

    private void offer(Schooling schooling, String occasion, Lesson lesson, String title, String text, Instrument about) {
        // Whoever is in the middle of a lesson has something to do already.
        if (player.running().isPresent() || !schooling.offer(occasion)) return;
        Runnable start = () -> Platform.runLater(() -> school.start(lesson.id()));
        context.research().find(Notifications.class).ifPresent(notifications -> notifications.tell(
                new Notice("school-" + occasion, Notice.Kind.INFO, title, text, about, schooling.clock().instant(), start).offering(Notice.Action.of("Zeigen", start))));
    }

    // ── The first loss ─────────────────────────────────────────

    private void follow(PracticeDesk desk) {
        PracticeBroker broker = desk.broker();
        for (AccountId account : broker.ownAccounts()) broker.bookings(account).forEach(booking -> seen.add(booking.id()));
        following = broker.onReport(account -> context.worker().execute(() -> {
            if (desk.own(account)) look(broker, account);
        }));
    }

    private void look(PracticeBroker broker, AccountId account) {
        List<PracticeBooking> bookings = broker.bookings(account);
        for (PracticeBooking booking : bookings) {
            if (!seen.add(booking.id()) || !booking.kind().removesPieces()) continue;
            BigDecimal result = broker.resultOf(account, booking.id()).orElse(BigDecimal.ZERO);
            if (result.signum() >= 0) continue;
            Schooling schooling = school.schooling();
            // Once it was offered there is nothing left to find out.
            if (!schooling.progress().offers() || schooling.progress().offered().contains(LOSS)) return;
            Instrument traded = broker.instrument(booking.instrumentId()).orElse(null);
            if (traded == null) continue;
            LossReview review = LossReview.of(trade(broker, account, traded, booking, result, bookings));
            schooling.library().lesson(review.reason().lesson()).ifPresent(lesson -> offer(schooling, LOSS, lesson, "Was ist hier passiert?",
                    traded.name() + ": " + PracticeWords.signed(result) + ". " + review.text(), traded));
        }
    }

    private LossReview.Trade trade(PracticeBroker broker, AccountId account, Instrument traded, PracticeBooking sale, BigDecimal result, List<PracticeBooking> bookings) {
        List<PracticeBooking> purchases = purchases(bookings, sale);
        Instant bought = purchases.isEmpty() ? sale.time() : purchases.getFirst().time();
        BigDecimal pieces = purchases.stream().map(PracticeBooking::quantity).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal paid = purchases.stream().map(PracticeBooking::fee).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal fees = pieces.signum() == 0 ? sale.fee() : sale.fee().add(paid.multiply(sale.quantity()).divide(pieces, 4, RoundingMode.HALF_UP));
        ZoneId zone = school.schooling().clock().getZone();
        long days = ChronoUnit.DAYS.between(bought.atZone(zone).toLocalDate(), sale.time().atZone(zone).toLocalDate());
        ProductType product = broker.instrument(account, traded.id()).map(known -> known.terms()).map(terms -> terms.type()).orElse(null);
        if (product == null) return LossReview.Trade.share(result, fees, days);
        ProductLink link = context.research().findOr(ProductLinks.class, ProductLinks.none()).await(traded, PATIENCE);
        return new LossReview.Trade(result, fees, days, product, link.underlying().map(ProductText::underlying).orElse(""),
                sale.kind() == PracticeBooking.Kind.KNOCK_OUT, move(link, bought, sale.time(), days, zone));
    }

    /** What was bought of it since nothing of it was held. */
    private static List<PracticeBooking> purchases(List<PracticeBooking> bookings, PracticeBooking sale) {
        List<PracticeBooking> purchases = new ArrayList<>();
        BigDecimal held = BigDecimal.ZERO;
        for (PracticeBooking booking : bookings) {
            if (booking.id().equals(sale.id())) return purchases;
            if (!booking.instrumentId().equals(sale.instrumentId())) continue;
            if (booking.kind() == PracticeBooking.Kind.BUY) {
                purchases.add(booking);
                held = held.add(booking.quantity());
            } else if (booking.kind().removesPieces()) {
                held = held.subtract(booking.quantity());
                if (held.signum() <= 0) purchases.clear();
            }
        }
        return purchases;
    }

    /** How far the underlying went between two moments, as a fraction; null when its course cannot be read. */
    private Double move(ProductLink link, Instant from, Instant until, long days, ZoneId zone) {
        if (link.listing().isEmpty()) return null;
        AggregationPeriod period = days < 1 ? AggregationPeriod.ONE_MINUTE : days < 7 ? AggregationPeriod.FIFTEEN_MINUTES
                : days < 14 ? AggregationPeriod.ONE_HOUR : AggregationPeriod.ONE_DAY;
        try {
            // The day before belongs to it: right after the opening there may be no candle yet.
            List<Candle> candles = context.overview().history(link.listing().get(),
                    new HistoryRequest(from.atZone(zone).toLocalDate().minusDays(4), period)).candles();
            Double then = at(candles, from), now = at(candles, until);
            return then == null || now == null || then <= 0 ? null : now / then - 1;
        } catch (RuntimeException unknown) {
            return null;
        }
    }

    /** The price at a moment: where the last candle that had begun by then closed. */
    private static Double at(List<Candle> candles, Instant moment) {
        Candle last = null;
        for (Candle candle : candles) if (!candle.time().isAfter(moment) && (last == null || candle.time().isAfter(last.time()))) last = candle;
        return last == null || last.close() == null ? null : last.close().doubleValue();
    }

    @Override public void close() {
        following.close();
    }
}
