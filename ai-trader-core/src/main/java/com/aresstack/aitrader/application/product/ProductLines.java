package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.chart.PriceLines.Kind;
import com.aresstack.aitrader.application.chart.PriceLines.Line;
import com.aresstack.aitrader.application.chart.PriceLines.Shown;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.product.Holding;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.ProductSituation.Level;
import com.aresstack.aitrader.domain.product.ProductSituation.Prices;
import com.aresstack.aitrader.domain.trading.InstrumentRef;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Draws a product into the chart of what moves it: strike, knock-out and the price from which the purchase pays.
 * Every line another part of the program has for the product itself, e.g. a stop or an alarm at 1.20 euros, stands
 * there too, at the price of the underlying that brings the product there today; moved in this chart, it moves for
 * the product.
 *
 * <p>The window of a product shows the marks of this one alone, a window of the underlying those of every product the
 * user holds and of the one he came from last. What was switched on or off by hand comes on top. The charts ask on the
 * user interface and very often, so prices are worked out in the background and hold for a minute.
 */
public final class ProductLines implements PriceLines.Source, AutoCloseable {
    private static final System.Logger LOG = System.getLogger(ProductLines.class.getName());
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.");
    private static final Duration LASTS = Duration.ofMinutes(1);
    private static final Set<Kind> CARRIED = EnumSet.of(Kind.ALARM, Kind.ORDER, Kind.ENTRY, Kind.STOP, Kind.TARGET);
    private static final int REMEMBERED = 50;
    /** Behind the identifier of a product: what was chosen in its own window. */
    private static final String OWN = "/own";
    private static final ExchangeRate AS_IT_IS = CurrencyRates.none().rate("EUR", "EUR").orElseThrow();

    /** A price of the underlying in the currency of the strike. */
    private record Mark(Kind kind, BigDecimal price, String label) {
    }

    /**
     * What is known of one product. Where its own prices lie in the underlying is kept once it was worked out.
     *
     * @param link    what the marks were asked for with; when that has changed, they are worked out again
     * @param holding the same for what the user held then
     */
    private record Marks(ProductLink link, Optional<Holding> holding, ProductSituation situation, Listing venue, List<Mark> own,
                         Map<BigDecimal, Optional<BigDecimal>> carried, Instant at) {
        Marks(ProductLink link, Optional<Holding> holding, ProductSituation situation, Listing venue, Instant at) {
            this(link, holding, situation, venue, marksOf(situation), new ConcurrentHashMap<>(), at);
        }

        Optional<BigDecimal> carry(BigDecimal price) {
            return carried.computeIfAbsent(price, wanted -> situation.underlyingAt(wanted, situation.today()));
        }
    }

    /** The products drawn into the chart of one underlying in one window, as long as nothing has changed since; with a day a product may end. */
    private record Drawn(long version, LocalDate day, List<ProductLink> products) {
    }

    private final ProductLinks links;
    private final ProductSituations situations;
    private final Holdings holdings;
    private final Supplier<List<InstrumentRef>> watched;
    private final CurrencyRates rates;
    private final PriceLines lines;
    private final ProductMemory memory;
    private final TradingEnvironment environment;
    private final Map<String, Marks> known = new ConcurrentHashMap<>();
    private final Set<String> working = ConcurrentHashMap.newKeySet();
    private final Map<String, Drawn> drawn = new ConcurrentHashMap<>();
    private final AtomicLong version = new AtomicLong();
    /** The products looked at, the last one at the end. */
    private final List<String> looked = new CopyOnWriteArrayList<>();
    /** The products in whose windows a chart has asked. */
    private final Set<String> windows = ConcurrentHashMap.newKeySet();
    private final List<Subscription> watches = new ArrayList<>();
    /** The lines of a product are asked from every source, this one too; it has none for itself. */
    private final ThreadLocal<Boolean> asking = ThreadLocal.withInitial(() -> false);

    /**
     * @param watched what the user keeps on a watchlist; asked when a menu opens, never while a chart is drawn
     * @param lines   where the charts ask; the caller registers this source there
     */
    public ProductLines(ProductLinks links, ProductSituations situations, Holdings holdings, Supplier<List<InstrumentRef>> watched,
                        CurrencyRates rates, PriceLines lines, ProductMemory memory, TradingEnvironment environment) {
        this.links = Objects.requireNonNull(links, "links");
        this.situations = Objects.requireNonNull(situations, "situations");
        this.holdings = Objects.requireNonNull(holdings, "holdings");
        this.watched = Objects.requireNonNull(watched, "watched");
        this.rates = Objects.requireNonNull(rates, "rates");
        this.lines = Objects.requireNonNull(lines, "lines");
        this.memory = Objects.requireNonNull(memory, "memory");
        this.environment = Objects.requireNonNull(environment, "environment");
        watches.add(links.onChange(link -> {
            version.incrementAndGet();
            // A search makes hundreds of products known; only one that may be drawn concerns the charts.
            String key = key(link.instrument());
            if (link.known() && (memory.current().marks().containsKey(key) || looked.contains(key) || windows.contains(key)
                    || holdings.of(link.instrument()).isPresent())) lines.changed();
        }));
        watches.add(rates.onChange(lines::changed));
        watches.add(holdings.onChange(this::held));
        held();
    }

    /** Whatever lies in the depot has to be known by its underlying before a chart asks for it. */
    private void held() {
        holdings.all().forEach(held -> links.find(held.security()));
        changed();
    }

    private void changed() {
        version.incrementAndGet();
        lines.changed();
    }

    // ── What is shown ───────────────────────────────────────────

    /**
     * The user goes from this product to its underlying, or asks how it stands: its marks are in every chart of the
     * underlying until another one takes this place. The window of a product shows them without that.
     */
    public void look(Instrument product) {
        if (!links.focus(product).product()) return;
        String key = key(product);
        if (!looked.isEmpty() && looked.getLast().equals(key)) return;
        looked.remove(key);
        looked.add(key);
        if (looked.size() > REMEMBERED) looked.removeFirst();
        changed();
    }

    /**
     * Switches the marks of a product on or off by hand; remembered.
     *
     * @param window whose window it was done in. For a product in its own window it counts there, otherwise in all other
     *               charts of the underlying
     */
    public void show(ProductLink product, boolean on, Instrument window) {
        boolean usual = usual(product.subject(), window).test(product);
        memory.change(state -> state.marking(choice(product, window), on == usual ? null : on));
        changed();
    }

    /**
     * The products whose marks are in the chart of this underlying.
     *
     * @param window whose window it is: the underlying itself, or one of the products on it
     */
    public List<ProductLink> shown(Instrument underlying, Instrument window) {
        long now = version.get();
        LocalDate today = today();
        String place = key(underlying) + " " + key(window);
        Drawn before = drawn.get(place);
        if (before != null && before.version() == now && before.day().equals(today)) return before.products();
        Map<String, Boolean> chosen = memory.current().marks();
        Predicate<ProductLink> usual = usual(underlying, window);
        List<ProductLink> products = running(underlying).stream().filter(link -> chosen.getOrDefault(choice(link, window), usual.test(link))).toList();
        products.stream().filter(link -> same(link, window)).forEach(link -> windows.add(key(link.instrument())));
        drawn.put(place, new Drawn(now, today, products));
        return products;
    }

    /**
     * The user's products on this underlying, drawn or not: held, on a watchlist, switched by hand, or the one he came from last.
     *
     * @param window whose window it is; a product in its own window belongs to them, too
     */
    public List<ProductLink> own(Instrument underlying, Instrument window) {
        List<ProductLink> all = running(underlying);
        if (all.isEmpty()) return all;
        Map<String, Boolean> chosen = memory.current().marks();
        List<InstrumentRef> listed = watched.get();
        Predicate<ProductLink> own = own(all);
        return all.stream().filter(link -> own.test(link) || same(link, window) || chosen.containsKey(key(link.instrument()))
                || listed.stream().anyMatch(InstrumentRef.of(link.instrument())::sameInstrument)).toList();
    }

    private List<ProductLink> running(Instrument underlying) {
        LocalDate today = today();
        return links.on(underlying).stream().filter(link -> !link.ended(today)).toList();
    }

    /** What is drawn without a word from the user: a product in its own window, and in every other one what he holds or came from last. */
    private Predicate<ProductLink> usual(Instrument underlying, Instrument window) {
        boolean product = links.on(underlying).stream().anyMatch(link -> same(link, window));
        return product ? link -> same(link, window) : own(running(underlying));
    }

    private static String choice(ProductLink product, Instrument window) {
        return key(product.instrument()) + (same(product, window) ? OWN : "");
    }

    private static boolean same(ProductLink product, Instrument instrument) {
        return InstrumentRef.of(product.instrument()).sameInstrument(InstrumentRef.of(instrument));
    }

    /** Whether one of these products is held, or the one of them that was looked at last. */
    private Predicate<ProductLink> own(List<ProductLink> all) {
        List<String> names = all.stream().map(link -> key(link.instrument())).toList();
        String last = looked.reversed().stream().filter(names::contains).findFirst().orElse("");
        List<InstrumentRef> held = holdings.all().stream().map(Holdings.Held::security).toList();
        return link -> key(link.instrument()).equals(last) || held.stream().anyMatch(InstrumentRef.of(link.instrument())::sameInstrument);
    }

    private static String key(Instrument product) {
        return InstrumentRef.of(product).key();
    }

    private LocalDate today() {
        return LocalDate.now(environment.clock());
    }

    // ── Lines ───────────────────────────────────────────────────

    @Override public List<Line> lines(Instrument instrument, Listing listing) {
        return lines(instrument, listing, instrument);
    }

    @Override public List<Line> lines(Instrument instrument, Listing listing, Instrument window) {
        if (asking.get()) return List.of();
        List<ProductLink> products = shown(instrument, window);
        List<Line> all = new ArrayList<>();
        for (ProductLink product : products) {
            Marks marks = marks(product);
            ExchangeRate rate = rate(marks.situation(), listing).orElse(null);
            // Without a rate the line would stand at a wrong price.
            if (rate == null) continue;
            String name = products.size() > 1 ? name(product) + ": " : "";
            for (Mark mark : marks.own()) {
                String price = rate.same() ? "" : " " + AlertText.price(mark.price(), marks.situation().underlyingCurrency());
                all.add(new Line(key(product.instrument()) + "/" + mark.kind() + mark.label(), mark.kind(), rounded(rate.convert(mark.price())),
                        name + mark.label() + price, false));
            }
            for (Shown shown : ofProduct(product, marks)) {
                Line line = shown.line();
                marks.carry(line.price()).ifPresent(price -> all.add(new Line(id(product, shown), line.kind(), rounded(rate.convert(price)),
                        (name.isEmpty() ? "Schein: " : name) + text(line, marks.situation().currency()), line.movable() && line.kind() != Kind.ORDER)));
            }
        }
        return all;
    }

    /** The product follows: whoever has the line hears of the price the product has there today. */
    @Override public void moved(Line line, Instrument instrument, Listing listing, BigDecimal price) {
        // It may have been moved in any window, so every product on the share counts.
        for (ProductLink product : links.on(instrument)) {
            Marks marks = known.get(key(product.instrument()));
            if (marks == null || !line.id().startsWith(key(product.instrument()) + "/")) continue;
            Optional<BigDecimal> wanted = rate(marks.situation(), listing).map(rate -> rate.inverse().convert(price))
                    .flatMap(underlying -> marks.situation().priceAt(underlying, marks.situation().today())).filter(value -> value.signum() > 0);
            if (wanted.isEmpty()) return;
            BigDecimal tick = wanted.get().setScale(wanted.get().compareTo(BigDecimal.ONE) < 0 ? 3 : 2, RoundingMode.HALF_UP);
            ofProduct(product, marks).stream().filter(shown -> id(product, shown).equals(line.id())).findFirst()
                    .ifPresent(shown -> shown.source().moved(shown.line(), product.instrument(), marks.venue(), tick));
            return;
        }
    }

    /** What the other parts of the program have for the product itself. */
    private List<Shown> ofProduct(ProductLink product, Marks marks) {
        asking.set(true);
        try {
            return lines.lines(product.instrument(), marks.venue()).stream().filter(shown -> CARRIED.contains(shown.line().kind())).toList();
        } finally {
            asking.set(false);
        }
    }

    /** Whether one of the lines of this source is about a product; a chart of its share shows those of several. */
    public static boolean about(Line line, Instrument product) {
        return line.id().startsWith(key(product) + "/");
    }

    private static String id(ProductLink product, Shown shown) {
        return key(product.instrument()) + "/" + System.identityHashCode(shown.source()) + "/" + shown.line().id();
    }

    private static String name(ProductLink product) {
        Instrument instrument = product.instrument();
        return instrument.wkn().isBlank() ? instrument.name() : instrument.wkn();
    }

    /** "Stopp 1,20 €": away from the product's own chart a line has to say its price. */
    private static String text(Line line, String currency) {
        String label = line.label().isBlank() ? switch (line.kind()) {
            case ALARM -> "Alarm";
            case ORDER -> "Order";
            case ENTRY -> "Einstieg";
            case STOP -> "Stopp";
            default -> "Ziel";
        } : line.label();
        String price = AlertText.price(line.price());
        return label.contains(price) ? label : label + " " + AlertText.price(line.price(), currency);
    }

    /** From the currency of the strike into that of the chart. Points need no rate, and neither does a price of which nobody names the currency. */
    private Optional<ExchangeRate> rate(ProductSituation situation, Listing listing) {
        Optional<CurrencyUnit> from = CurrencyUnit.of(situation.underlyingCurrency());
        Optional<CurrencyUnit> to = listing == null ? Optional.empty() : CurrencyUnit.of(listing.currency());
        return from.isEmpty() || to.isEmpty() ? Optional.of(AS_IT_IS) : rates.rate(from.get().code(), to.get().code());
    }

    private static BigDecimal rounded(BigDecimal price) {
        return price.setScale(price.compareTo(BigDecimal.TEN) < 0 ? 4 : 2, RoundingMode.HALF_UP);
    }

    // ── Working it out ──────────────────────────────────────────

    /** What is known now, at least what the terms say. The rest and what is old is worked out in the background; then the charts ask again. */
    private Marks marks(ProductLink product) {
        String key = key(product.instrument());
        Optional<Holding> holding = holdings.of(product.instrument());
        Marks marks = known.computeIfAbsent(key, first -> new Marks(product, holding,
                new ProductSituation(product, holding.orElse(null), Prices.NONE, null, "", today()), null, Instant.MIN));
        boolean current = marks.at().isAfter(environment.clock().instant().minus(LASTS)) && marks.link().equals(product) && marks.holding().equals(holding);
        if (current || !working.add(key)) return marks;
        try {
            environment.worker().execute(() -> refresh(product, holding, key, marks));
        } catch (RejectedExecutionException programEnds) {
            working.remove(key);
        }
        return marks;
    }

    private void refresh(ProductLink product, Optional<Holding> holding, String key, Marks before) {
        Marks next = null;
        try {
            next = new Marks(product, holding, situations.now(product.instrument()), situations.venue(product).orElse(null), environment.clock().instant());
            // Without prices for a while, e.g. because the connection is down, the marks stay where they are.
            if (!priced(next.situation()) && priced(before.situation()) && before.link().equals(product) && before.holding().equals(holding) && before.situation().today().equals(today())) {
                next = new Marks(product, holding, before.situation(), before.venue(), before.own(), before.carried(), next.at());
            }
            for (Shown shown : ofProduct(product, next)) next.carry(shown.line().price());
        } catch (RuntimeException failure) {
            LOG.log(System.Logger.Level.DEBUG, "Marken eines Scheins nicht berechnet: {0}", failure.toString());
            // Asked again in a minute, not with the next price.
            next = new Marks(product, holding, before.situation(), before.venue(), before.own(), before.carried(), environment.clock().instant());
        } finally {
            if (next != null) known.put(key, next);
            working.remove(key);
        }
        if (!before.own().equals(next.own()) || !before.carried().equals(next.carried())) lines.changed();
    }

    private static boolean priced(ProductSituation situation) {
        return situation.prices().underlying() != null && (situation.prices().bid() != null || situation.prices().ask() != null);
    }

    private static List<Mark> marksOf(ProductSituation situation) {
        ProductLink link = situation.link();
        if (situation.knockedOut()) return List.of();
        List<Mark> marks = new ArrayList<>();
        Optional<BigDecimal> barrier = situation.barrier().map(Level::price);
        barrier.ifPresent(price -> marks.add(new Mark(Kind.KNOCK_OUT, price, link.type().hasBarrier() ? "Knock-out" : "Barriere")));
        situation.strike().map(Level::price).filter(price -> barrier.isEmpty() || barrier.get().compareTo(price) != 0)
                .ifPresent(price -> marks.add(new Mark(Kind.STRIKE, price, "Basispreis")));
        situation.cap().ifPresent(level -> marks.add(new Mark(Kind.STRIKE, level.price(), "Höchstbetrag")));
        // Without a holding it can only be that of a purchase now. Whoever holds the product takes it for his own.
        boolean strange = situation.holding().isPresent() && situation.holding().flatMap(Holding::cost).isEmpty();
        situation.breakEven().ifPresent(level -> marks.add(new Mark(Kind.BREAK_EVEN, level.price(), "Gewinnschwelle"
                + link.lastDay().map(day -> " am " + DAY.format(day)).orElse("") + (strange ? " bei Kauf jetzt" : ""))));
        return List.copyOf(marks);
    }

    @Override public void close() {
        watches.forEach(Subscription::close);
        watches.clear();
    }
}
