package com.aresstack.aitrader.application.alerts.sources;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertMarket;
import com.aresstack.aitrader.application.alerts.AlertRequest;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.trading.plan.PlanMarks;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Stop and target of a position as alarms. After a purchase that has none it works out where they could lie, by the
 * rules of the trade plan ({@link PlanMarks}), and offers them once. A product is watched at what moves it: a warrant
 * at its share. When the position is sold, its alarms go too.
 *
 * <p>Thread-safe. {@link #after} reads prices, so it is not for a thread that must not wait.
 */
public final class PositionAlarms {
    /** In front of the key of such an alarm; the place, the security that is held and one of the two sides follow. */
    private static final String KEY = "position:";
    private static final String STOP = ":stop", TARGET = ":target";
    /** The place of what lies in the depot of the bank, whose number is written nowhere. */
    private static final String DEPOT = "depot";
    /** So long a past tells where a price has turned before. */
    private static final Duration PAST = Duration.ofDays(380);
    /** What moves a product is found out within this time or not at all. */
    private static final Duration PATIENCE = Duration.ofSeconds(8);

    /**
     * A purchase that has just been executed.
     *
     * @param practice the practice account it lies in; null for the depot of the bank
     * @param listing  the venue it was bought at; null for the usual one
     * @param stop     something limits the loss already, e.g. a sell order that went along
     * @param target   something takes the gain already
     */
    public record Purchase(AccountId practice, Instrument security, Listing listing, boolean stop, boolean target) {
        public Purchase {
            Objects.requireNonNull(security, "security");
            if (practice != null && !PracticeAccounts.isPractice(practice)) throw new IllegalArgumentException("Not a practice account.");
        }
    }

    /**
     * What the user is asked after a purchase.
     *
     * @param about  the security to watch: the one bought, or what moves it
     * @param text   which prices: "Demo Industrie AG unter 96,80 € (−5,0 %) und über 114,60 € (+12,5 %)"
     * @param alarms what is set once the user agrees
     */
    public record Offer(Instrument about, String title, String text, List<AlertRequest> alarms) {
    }

    /** @param practice the practice account it lies in; null for the depot of the bank */
    public record Position(AccountId practice, String instrumentId) {
        private String key() {
            return KEY + (practice == null ? DEPOT : practice.value()) + ":" + instrumentId;
        }
    }

    /**
     * Where somebody who buys means to get out again, e.g. because he follows an idea of the program.
     *
     * @param stop   a price of what is watched; null for none
     * @param target the same
     * @param origin goes on in the middle of a sentence: "wie in der Handelsidee"
     */
    public record Intent(BigDecimal stop, BigDecimal target, String origin) {
    }

    /** Knows what somebody meant with a purchase. */
    @FunctionalInterface
    public interface Intents {
        /**
         * @param held     what was bought
         * @param about    what is watched: the same, or what moves it
         * @param rising   whether the purchase gains while that price rises
         * @param currency the prices are wanted in
         */
        Optional<Intent> of(Instrument held, Instrument about, boolean rising, String currency);
    }

    /** A price of a position, and where it comes from; the reason may be empty. */
    private record Level(BigDecimal price, String reason) {
    }

    private final AlertDesk desk;
    private final AlertMarket market;
    private final Supplier<ProductLinks> links;
    private final Function<Listing, Optional<BigDecimal>> prices;
    private final IntSupplier holdingDays;
    private final Clock clock;
    /** The user was asked about them; what was sold and bought again is another position. */
    private final Set<Position> asked = ConcurrentHashMap.newKeySet();
    private final List<Intents> intents = new CopyOnWriteArrayList<>();

    /**
     * @param prices      what a security costs at a venue now; may block
     * @param holdingDays how many trading days the user usually holds a position
     */
    public PositionAlarms(AlertDesk desk, AlertMarket market, Supplier<ProductLinks> links, Function<Listing, Optional<BigDecimal>> prices,
                          IntSupplier holdingDays, Clock clock) {
        this.desk = Objects.requireNonNull(desk, "desk");
        this.market = Objects.requireNonNull(market, "market");
        this.links = Objects.requireNonNull(links, "links");
        this.prices = Objects.requireNonNull(prices, "prices");
        this.holdingDays = Objects.requireNonNull(holdingDays, "holdingDays");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** What this source knows comes before the usual distances; of several the one that was added first is heard first. */
    public void follow(Intents source) {
        intents.add(source);
    }

    /** What to ask the user after a purchase; empty when there is nothing to ask, or when they were asked already. */
    public Optional<Offer> after(Purchase purchase) {
        Position position = new Position(purchase.practice(), purchase.security().id());
        if (purchase.stop() && purchase.target() || !asked.add(position)) return Optional.empty();
        Optional<Offer> offer = offer(purchase, position, false);
        // Without a price nobody was asked, so the next purchase may.
        if (offer.isEmpty()) asked.remove(position);
        return offer;
    }

    /**
     * Where the stop of a position could lie, for a user who asks for it; empty without a price.
     *
     * @param practice the practice account it lies in; null for the depot of the bank
     * @param listing  the venue it was bought at; null for the usual one
     */
    public Optional<Offer> stopFor(AccountId practice, Instrument security, Listing listing) {
        return offer(new Purchase(practice, security, listing, false, true), new Position(practice, security.id()), true);
    }

    /** Where its target could lie; see {@link #stopFor}. */
    public Optional<Offer> targetFor(AccountId practice, Instrument security, Listing listing) {
        return offer(new Purchase(practice, security, listing, true, false), new Position(practice, security.id()), true);
    }

    /** What was offered is watched from now on. */
    public void set(Offer offer) {
        desk.addAll(offer.alarms());
    }

    /**
     * The stop of a position lies at this price from now on, wherever it was before.
     *
     * @param security what is held
     * @param about    what is watched: the same, or what moves it
     * @param listing  the venue the price is one of
     * @param rising   whether the position gains while that price rises
     * @param until    end of the watch; null for none
     */
    public Alert stopAt(AccountId practice, Instrument security, Instrument about, Listing listing, BigDecimal price, boolean rising, Instant until) {
        Purchase held = new Purchase(practice, security, listing, false, true);
        return desk.add(request(about, listing, new Level(price, ""), rising, "Stopp", held, new Position(practice, security.id()).key() + STOP, until));
    }

    /** The position is gone: whatever still waits for its stop and its target goes too. */
    public void sold(Position position) {
        asked.remove(position);
        for (String side : List.of(STOP, TARGET)) {
            desk.find(position.key() + side).filter(alert -> alert.on() && !alert.unseen()).ifPresent(alert -> desk.remove(alert.id()));
        }
    }

    /** Every position the user was asked about or has such an alarm for. */
    public Set<Position> known() {
        return Stream.concat(asked.stream(), desk.all().stream().map(PositionAlarms::of).flatMap(Optional::stream)).collect(Collectors.toUnmodifiableSet());
    }

    /** The position an alarm is the stop or the target of; empty for every other alarm. */
    public static Optional<Position> of(Alert alert) {
        String key = alert.key();
        if (!key.startsWith(KEY) || !key.endsWith(STOP) && !key.endsWith(TARGET)) return Optional.empty();
        String position = key.substring(KEY.length(), key.lastIndexOf(':'));
        int end = position.indexOf(':');
        if (end < 0) return Optional.empty();
        String place = position.substring(0, end);
        return Optional.of(new Position(PracticeAccounts.isPractice(place) ? new AccountId(place) : null, position.substring(end + 1)));
    }

    /** Whether such an alarm is the stop of its position and not the target. */
    public static boolean stop(Alert alert) {
        return of(alert).isPresent() && alert.key().endsWith(STOP);
    }

    // ── Where they could lie ───────────────────────────────────

    /** @param wanted the user asks for it, so an alarm of another kind close by is no reason to leave it out */
    private Optional<Offer> offer(Purchase purchase, Position position, boolean wanted) {
        ProductLink link = links.get().await(purchase.security(), PATIENCE);
        // Nobody knows what moves it, or whether it gains from rising or from falling prices.
        if (link.product() && (!link.known() || link.type() == ProductType.UNKNOWN)) return Optional.empty();
        boolean product = link.product(), rising = !product || link.type().gainsWhenUnderlyingRises();
        Instrument about = product ? link.subject() : purchase.security();
        Listing listing = (product ? link.listing() : Optional.ofNullable(purchase.listing())).or(() -> market.venue(about)).orElse(null);
        BigDecimal now = listing == null ? null : prices.apply(listing).filter(price -> price.signum() > 0).orElse(null);
        if (now == null) return Optional.empty();

        BigDecimal barrier = product && link.type().hasBarrier() ? link.terms().map(DerivativeTerms::barrier).orElse(null) : null;
        TradingCalendar calendar = market.calendar(listing);
        List<Candle> days = days(listing, calendar);
        PlanMarks marks = PlanMarks.of(rising ? days : days.stream().map(day -> mirrored(day, now)).toList(), calendar.zone(), holdingDays.getAsInt());
        Level stop = before(barrier, level(marks.stop(now)), now, rising);
        Level target = level(marks.target(now, stop.price()));
        if (!rising) {
            // The words speak of the course as it was mirrored, so only the prices are taken back.
            stop = new Level(AlertText.rounded(mirrored(stop.price(), now)), "");
            target = new Level(AlertText.rounded(mirrored(target.price(), now)), "");
        }
        Optional<Intent> intent = intents.stream().map(source -> source.of(purchase.security(), about, rising, listing.currency())).flatMap(Optional::stream).findFirst();
        stop = intent.map(meant -> meant(meant.stop(), now, !rising, meant.origin())).orElse(stop);
        target = intent.map(meant -> meant(meant.target(), now, rising, meant.origin())).orElse(target);

        List<AlertRequest> alarms = new ArrayList<>();
        List<String> words = new ArrayList<>();
        Instant until = product ? link.lastDay().map(day -> day.plusDays(1).atStartOfDay(clock.getZone()).toInstant()).orElse(null) : null;
        boolean wantsStop = !purchase.stop() && (wanted || !covered(about, listing, now, stop.price()));
        boolean wantsTarget = !purchase.target() && (wanted || !covered(about, listing, now, target.price()));
        if (wantsStop) add(alarms, words, about, listing, now, stop, rising, "Stopp", purchase, position.key() + STOP, until);
        if (wantsTarget) add(alarms, words, about, listing, now, target, !rising, "Ziel", purchase, position.key() + TARGET, until);
        if (alarms.isEmpty()) return Optional.empty();
        String title = (alarms.size() == 2 ? "Stopp und Ziel" : wantsStop ? "Stopp" : "Ziel") + " als Alarm?";
        // Whoever followed an idea or a plan recognises its prices.
        String origin = intent.map(Intent::origin).filter(from -> alarms.stream().allMatch(alarm -> alarm.note().contains(from))).map(from -> ", " + from).orElse("");
        return Optional.of(new Offer(about, title, about.name() + " " + String.join(" und ", words) + origin, List.copyOf(alarms)));
    }

    /** A price that was meant, while it still lies on its side of the present one; else null. */
    private static Level meant(BigDecimal price, BigDecimal now, boolean above, String origin) {
        return price != null && price.signum() > 0 && (above ? price.compareTo(now) > 0 : price.compareTo(now) < 0) ? new Level(AlertText.rounded(price), origin) : null;
    }

    private static void add(List<AlertRequest> alarms, List<String> words, Instrument about, Listing listing, BigDecimal now, Level level,
                            boolean below, String name, Purchase purchase, String key, Instant until) {
        double way = level.price().doubleValue() / now.doubleValue() * 100 - 100;
        words.add((below ? "unter " : "über ") + AlertText.price(level.price(), listing.currency()) + " (" + AlertText.signedPercent(way) + ")");
        alarms.add(request(about, listing, level, below, name, purchase, key, until));
    }

    private static AlertRequest request(Instrument about, Listing listing, Level level, boolean below, String name, Purchase purchase, String key, Instant until) {
        boolean product = !about.id().equals(purchase.security().id());
        String note = name + (product ? " für " + purchase.security().name() : " deiner Position") + (purchase.practice() == null ? "" : " im Übungskonto")
                + (level.reason().isEmpty() ? "" : ", " + level.reason());
        return (below ? AlertRequest.below(about, listing, level.price()) : AlertRequest.above(about, listing, level.price()))
                .note(note + ".").key(key).until(until);
    }

    /** A knock-out ends at its barrier; a stop close to it or beyond would never be told in time. */
    private static Level before(BigDecimal barrier, Level stop, BigDecimal now, boolean rising) {
        if (barrier == null || barrier.signum() <= 0) return stop;
        double end = (rising ? barrier : mirrored(barrier, now)).doubleValue(), price = now.doubleValue();
        double half = (price + end) / 2;
        if (end >= price || stop.price().doubleValue() >= half) return stop;
        return new Level(AlertText.rounded(BigDecimal.valueOf(half)), "auf halbem Weg zur Barriere");
    }

    /** Whether an alarm waits on this side of the price already, not further than twice as far away. */
    private boolean covered(Instrument about, Listing listing, BigDecimal now, BigDecimal level) {
        double way = level.subtract(now).doubleValue();
        return desk.views().stream().filter(view -> view.alert().on() && view.mark() != null && view.alert().instrument() != null
                        && view.alert().instrument().id().equals(about.id()) && view.follows() != null && view.follows().currency().equals(listing.currency()))
                .mapToDouble(view -> view.mark().subtract(now).doubleValue()).anyMatch(other -> other * way > 0 && Math.abs(other) <= 2 * Math.abs(way));
    }

    /** "Unter dem Tief vom 12. Februar" goes on in the middle of a sentence. */
    private static Level level(PlanMarks.Mark mark) {
        String name = mark.name();
        return new Level(mark.price(), name.startsWith("Hoch ") ? name : Character.toLowerCase(name.charAt(0)) + name.substring(1));
    }

    /** The finished days; without any the prices are a usual distance away. */
    private List<Candle> days(Listing listing, TradingCalendar calendar) {
        Instant now = clock.instant();
        LocalDate today = LocalDate.ofInstant(now, calendar.zone());
        try {
            HistoricalDataSnapshot past = market.candles(listing, HistoryRequest.from(now.minus(PAST), calendar.zone(), AggregationPeriod.ONE_DAY));
            if (past.period() != AggregationPeriod.ONE_DAY) return List.of();
            return past.candles().stream().filter(day -> LocalDate.ofInstant(day.time(), calendar.zone()).isBefore(today)).toList();
        } catch (RuntimeException unavailable) {
            return List.of();
        }
    }

    /** The course upside down, so that a product on falling prices is measured by the same rules. */
    private static Candle mirrored(Candle day, BigDecimal around) {
        return new Candle(day.time(), mirrored(day.open(), around), mirrored(day.low(), around), mirrored(day.high(), around), mirrored(day.close(), around), day.volume());
    }

    /** As many times above as it was below. */
    private static BigDecimal mirrored(BigDecimal price, BigDecimal around) {
        return price.signum() <= 0 ? around : around.multiply(around).divide(price, MathContext.DECIMAL64);
    }
}
