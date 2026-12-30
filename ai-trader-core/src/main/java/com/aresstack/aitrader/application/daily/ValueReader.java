package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.briefing.SecurityForm;
import com.aresstack.aitrader.application.briefing.Subject;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.ideas.TradeIdeas;
import com.aresstack.aitrader.application.news.SymbolLookup;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.Holdings;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.product.ProductSituations;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.ideas.IdeaBoard;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.product.Holding;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * The user's own securities: what lies in the chosen depot and what stands on the watchlists, each once. A warrant comes
 * with its underlying, because that is what moves it.
 */
final class ValueReader {
    /** More than this nobody follows, and every one is a question to the broker. */
    static final int MOST = 40;
    private static final int SESSIONS = 260;
    private static final int PRODUCT_DAYS = 21;
    /** Reasons are looked for where a report tells of the move at all. */
    private static final int REASONS = 6;
    private static final double LARGE = 1.5;
    private static final Duration PRODUCT_PATIENCE = Duration.ofSeconds(20);
    private static final String EURO = "EUR";

    /** A security as the depot or a watchlist names it; the holding is null on a watchlist. */
    private record Own(Instrument instrument, Holding holding) {
    }

    /** A share, an index or a fund with everything read about it; the move is null without prices. */
    private record Share(Instrument instrument, HomeMarket home, DayMove move, DailyInputs.Value value) {
    }

    /**
     * One of the user's securities once it is read.
     *
     * @param security what the user holds or watches
     * @param share    the security itself, for a product its underlying; null when that is unknown
     * @param product  a product with its own price; null for everything else
     * @param move     the move of the security, in its own currency; null without prices
     */
    private record Item(Instrument security, Holding holding, Share share, DailyInputs.Value product, DayMove move) {
        String key() {
            return product != null ? product.key() : share.value().key();
        }

        DailyInputs.Value value() {
            return product != null ? product : share.value();
        }

        /** Pieces in the unit a price is stated for: a bond's price is a percentage. */
        BigDecimal pieces() {
            BigDecimal factor = security.priceFactor();
            return factor == null || factor.signum() <= 0 ? holding.quantity() : holding.quantity().multiply(factor);
        }
    }

    private final DailyDesk desk;
    private final DailyKind kind;
    private final Instant now;
    private final LocalDate today;
    private final SideBySide asked;
    private final Duration depotPatience;
    private final CauseReader causes;
    private final Map<String, CompletableFuture<Share>> shares = new ConcurrentHashMap<>();
    private List<Item> items = List.of();

    /** @param depotPatience how long to wait for a depot that is still being read, e.g. right after the login */
    ValueReader(DailyDesk desk, DailyKind kind, Instant now, SideBySide asked, Duration depotPatience) {
        this.desk = desk;
        this.kind = kind;
        this.now = now;
        this.asked = asked;
        this.depotPatience = depotPatience;
        today = now.atZone(desk.zone()).toLocalDate();
        causes = new CauseReader(desk, kind, now);
    }

    /** Every own security with its prices and, where it moved, the reason. Waits for all of them. */
    List<DailyInputs.Value> read() {
        List<Supplier<Item>> reading = new ArrayList<>();
        List<Own> own = own();
        if (own.size() > MOST) asked.missing("Von deinen " + own.size() + " Werten stehen nur die ersten " + MOST + " im Bericht.");
        for (Own each : own.subList(0, Math.min(MOST, own.size()))) reading.add(asked.ask("", null, () -> item(each)));
        Map<String, Item> read = new LinkedHashMap<>();
        int unread = 0;
        for (Supplier<Item> each : reading) {
            Item item = each.get();
            // The same security may stand on two lists under two identifiers; what is held comes first.
            if (item == null) unread++;
            else read.putIfAbsent(item.key(), item);
        }
        items = List.copyOf(read.values());
        unpriced(unread);
        Map<String, List<DailyInputs.Cause>> found = reasons();
        // An advice counts the days left; one from another day would contradict the rest of the report.
        List<PositionAdvice> advice = desk.ideas().get().map(TradeIdeas::board).filter(board -> board.computed() && board.computedAt().atZone(desk.zone()).toLocalDate().equals(today))
                .map(IdeaBoard::positions).orElse(List.of());
        return items.stream().map(item -> value(item, found, advice)).toList();
    }

    /** @param unread how many could not even be looked up */
    private void unpriced(int unread) {
        List<String> names = items.stream().filter(item -> item.value().price() == null).map(item -> DailyNames.brief(item.value().name())).toList();
        int missing = names.size() + unread;
        if (missing == 0) return;
        asked.missing(missing == items.size() + unread ? "Zu deinen Werten gab es keine Kurse." : unread == 0 && missing <= 3 ? "Keinen Kurs gab es zu " + DailyText.list(names) + "."
                : "Zu " + (missing == 1 ? "einem" : missing) + " deiner Werte gab es keinen Kurs.");
    }

    // ── What the user follows ───────────────────────────────────

    private List<Own> own() {
        Map<String, Own> all = new LinkedHashMap<>();
        for (Holdings.Held held : held()) {
            Instrument instrument = ProductLinks.instrument(held.security());
            all.putIfAbsent(instrument.id(), new Own(instrument, held.holding()));
        }
        for (Watchlist list : desk.watchlists().get()) {
            if (list.index().isPresent()) continue;
            for (WatchlistEntry entry : list.entries()) all.putIfAbsent(entry.listing().instrumentId(), new Own(instrument(entry), null));
        }
        return List.copyOf(all.values());
    }

    /** What lies in the depot. A report that leaves it out because it came a moment too early would be the wrong one. */
    private List<Holdings.Held> held() {
        Holdings holdings = desk.services().find(Holdings.class).orElse(null);
        if (holdings == null) return List.of();
        if (holdings.account().isEmpty() && desk.connected().getAsBoolean()) {
            Semaphore changes = new Semaphore(0);
            long end = System.nanoTime() + depotPatience.toNanos();
            try (Subscription watching = holdings.onChange(changes::release)) {
                while (holdings.account().isEmpty() && changes.tryAcquire(Math.max(0, end - System.nanoTime()), TimeUnit.NANOSECONDS)) changes.drainPermits();
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            }
            if (holdings.account().isEmpty()) asked.missing("Dein Depot war noch nicht gelesen.");
        }
        return holdings.all();
    }

    private static Instrument instrument(WatchlistEntry entry) {
        return new Instrument(entry.listing().instrumentId(), entry.instrumentName(), entry.listing().venue(), entry.listing().currency(), entry.isin(), entry.wkn(),
                BigDecimal.ONE, List.of());
    }

    /** The security with everything the broker knows of it, or as it was named when he does not answer. */
    private Instrument complete(Instrument named) {
        Instrument known;
        try {
            known = desk.overview().instrument(named.id()).orElse(named);
        } catch (RuntimeException unavailable) {
            known = named;
        }
        known = desk.identified().apply(known);
        if (!known.isin().isBlank() || named.isin().isBlank()) return known;
        return new Instrument(known.id(), known.name(), known.venue(), known.currency(), named.isin(), known.wkn().isBlank() ? named.wkn() : known.wkn(), known.priceFactor(),
                known.exchangeIds(), known.symbol(), known.type(), known.issuer());
    }

    private Item item(Own own) {
        Instrument security = complete(own.instrument());
        ProductLinks links = desk.services().findOr(ProductLinks.class, ProductLinks.none());
        if (SecurityForm.of(security) == SecurityForm.DERIVATIVE || links.find(security).product()) return product(security, own.holding(), links);
        Share share = share(security);
        return new Item(security, own.holding(), share, null, share.move());
    }

    // ── Shares, indexes and funds ───────────────────────────────

    /** A share on the watchlist may be behind two warrants as well: it is read once. */
    private Share share(Instrument instrument) {
        CompletableFuture<Share> mine = new CompletableFuture<>();
        CompletableFuture<Share> other = shares.putIfAbsent(Subject.key(instrument), mine);
        if (other != null) return other.join();
        try {
            mine.complete(read(instrument));
        } catch (RuntimeException | Error failed) {
            mine.completeExceptionally(failed);
        }
        return mine.join();
    }

    private Share read(Instrument instrument) {
        HomeMarket home = Subject.of(instrument, null, desk.companies().get()).home();
        try {
            return priced(instrument, home);
        } catch (RuntimeException unavailable) {
            // Without a price the security still belongs into the report: its dates and its place in the news remain.
            return new Share(instrument, home, null, value(instrument, home, null, ""));
        }
    }

    private Share priced(Instrument instrument, HomeMarket home) {
        DailyHistory history = desk.services().find(DailyHistory.class).orElse(null);
        DailySeries series = history == null || instrument.isin().isBlank() ? null : history.series(instrument.isin(), instrument.name(), home, SESSIONS).orElse(null);
        if (series == null) return new Share(instrument, home, null, value(instrument, home, null, ""));
        TradingCalendar calendar = DayMove.calendar(home, instrument.isin());
        DayMove move = DayMove.of(series, DayMove.settled(series, calendar, now) ? null : quote(series.listing()), calendar, now).orElse(null);
        String currency = series.listing().currency().isBlank() ? home.currency() : series.listing().currency();
        DailyInputs.Value value = value(instrument, home, move, currency);
        boolean early = kind == DailyKind.BEFORE_NEW_YORK && HomeMarket.US.equals(home) && move != null && DayMove.opensLater(calendar, now);
        return new Share(instrument, home, move, early ? early(instrument, value, currency) : value);
    }

    private DailyInputs.Value value(Instrument instrument, HomeMarket home, DayMove move, String currency) {
        String country = HomeMarket.US.equals(home) ? "US" : instrument.isin().length() < 2 ? "" : instrument.isin().substring(0, 2);
        String name = desk.overview().commonName(instrument);
        if (move == null) {
            return new DailyInputs.Value(Subject.key(instrument), name, instrument.isin(), symbol(instrument), country, false, null, currency, null, false, false, null, null, null, null,
                    List.of(), null, null, "", desk.source(), null);
        }
        return new DailyInputs.Value(Subject.key(instrument), name, instrument.isin(), symbol(instrument), country, false, move.price(), currency, move.session(), move.running(), false,
                move.percent(), move.week(), move.usual(), move.low(), List.of(), null, null, "", desk.source(), move.at());
    }

    private String symbol(Instrument instrument) {
        return desk.services().find(SymbolLookup.class).map(lookup -> lookup.symbolOf(instrument)).filter(SymbolMatch::known).map(SymbolMatch::symbol).orElse(instrument.symbol());
    }

    /** What the share costs in Germany while New York still sleeps; without such a price the last close stands. */
    private DailyInputs.Value early(Instrument share, DailyInputs.Value value, String currency) {
        DailyInputs.Ahead ahead;
        try {
            ahead = desk.early().share(share, value.price(), currency).orElse(null);
        } catch (RuntimeException unavailable) {
            ahead = null;
        }
        if (ahead == null) return value;
        // The low of the year is in dollars and says nothing about a price in euros.
        return new DailyInputs.Value(value.key(), value.name(), value.isin(), value.symbol(), value.country(), false, ahead.level(), EURO, today, false, true, ahead.percent(), value.week(),
                value.usual(), null, List.of(), null, null, "", ahead.source(), ahead.at());
    }

    /** The running price; null when the venue gives none, for the daily prices are there anyway. */
    private MarketDataSnapshot quote(Listing listing) {
        try {
            return desk.overview().marketData(listing);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    // ── Warrants and other products ─────────────────────────────

    private Item product(Instrument security, Holding holding, ProductLinks links) {
        ProductSituations situations = desk.services().find(ProductSituations.class).orElse(null);
        ProductSituation situation = situations != null ? situations.now(security, holding)
                : new ProductSituation(links.await(security, PRODUCT_PATIENCE), holding, ProductSituation.Prices.NONE, null, "", today);
        Share under = situation.link().known() ? share(complete(situation.link().subject())) : null;
        DayMove move = null;
        String currency = security.currency();
        try {
            Listing venue = desk.venues().choose(security, desk.overview().listings(security)).orElse(null);
            if (venue != null) {
                currency = venue.currency().isBlank() ? currency : venue.currency();
                move = productMove(security, venue);
            }
        } catch (RuntimeException unavailable) {
            // The price of the situation has to do.
        }
        // Without a trade since the underlying moved the product's own price is one of another day and explains nothing.
        if (move != null && under != null && under.move() != null && move.session().isBefore(under.move().session())) move = null;
        BigDecimal price = move != null ? move.price() : situation.price().orElse(null);
        return new Item(security, holding, under, new DailyInputs.Value(Subject.key(security), security.name(), security.isin(), security.symbol(), "", holding != null, price, currency,
                move == null ? null : move.session(), move != null && move.running(), false, move == null ? null : move.percent(), move == null ? null : move.week(), null, null, List.of(),
                situation, null, "", desk.source(), move != null ? move.at() : situation.prices().at()), move);
    }

    /** A product has no long history worth keeping: its few daily prices are read from the venue the user prefers. */
    private DayMove productMove(Instrument security, Listing venue) {
        TradingCalendar calendar = DayMove.calendar(HomeMarket.GERMANY, "");
        List<DailyBar> bars = desk.overview().history(venue, new HistoryRequest(today.minusDays(PRODUCT_DAYS), AggregationPeriod.ONE_DAY)).candles().stream()
                .map(candle -> new DailyBar(calendar.dayOf(candle.time()), candle.open(), candle.high(), candle.low(), candle.close(), candle.volume())).toList();
        DailySeries series = new DailySeries(security.isin(), security.id(), security.symbol(), security.name(), security.wkn(), venue, true, today.minusDays(PRODUCT_DAYS), bars, now);
        return DayMove.of(series, DayMove.settled(series, calendar, now) ? null : quote(venue), calendar, now).orElse(null);
    }

    // ── Reasons ─────────────────────────────────────────────────

    /** Why the shares moved, those the user holds first; a share is looked up once however many warrants there are on it. */
    private Map<String, List<DailyInputs.Cause>> reasons() {
        Map<String, Share> wanted = new LinkedHashMap<>();
        items.stream().filter(item -> item.share() != null && item.share().move() != null && large(item))
                .sorted(Comparator.comparing((Item item) -> item.holding() == null).thenComparing(Comparator.comparingDouble(ValueReader::size).reversed()))
                .forEach(item -> wanted.putIfAbsent(item.share().value().key(), item.share()));
        Map<String, Supplier<List<DailyInputs.Cause>>> reading = new LinkedHashMap<>();
        for (Share share : wanted.values().stream().limit(REASONS).toList()) {
            reading.put(share.value().key(), asked.ask("", List.of(), () -> causes.of(share.instrument(), share.value().symbol(), share.home(), share.move())));
        }
        Map<String, List<DailyInputs.Cause>> found = new LinkedHashMap<>();
        reading.forEach((key, answer) -> found.put(key, answer.get()));
        return found;
    }

    private boolean large(Item item) {
        Double move = item.share().value().move(kind);
        return move != null && (Math.abs(move) >= LARGE || item.holding() != null && Math.abs(move) >= 1);
    }

    private static double size(Item item) {
        return Math.abs(Objects.requireNonNullElse(item.share().value().percent(), 0.0));
    }

    private static DailyInputs.Value value(Item item, Map<String, List<DailyInputs.Cause>> found, List<PositionAdvice> advice) {
        DailyInputs.Value share = item.share() == null ? null : with(item.share().value(), item.product() == null && item.holding() != null, found);
        if (item.product() == null) return share;
        DailyInputs.Value product = item.product();
        return new DailyInputs.Value(product.key(), product.name(), product.isin(), product.symbol(), product.country(), product.held(), product.price(), product.currency(), product.session(),
                product.running(), false, product.percent(), product.week(), null, null, List.of(), product.product(), share, item.holding() == null ? "" : advice(product, share, advice),
                product.source(), product.at());
    }

    private static DailyInputs.Value with(DailyInputs.Value value, boolean held, Map<String, List<DailyInputs.Cause>> found) {
        return new DailyInputs.Value(value.key(), value.name(), value.isin(), value.symbol(), value.country(), held, value.price(), value.currency(), value.session(), value.running(),
                value.early(), value.percent(), value.week(), value.usual(), value.low(), found.getOrDefault(value.key(), List.of()), null, null, "", value.source(), value.at());
    }

    /** What the trade ideas say about a product the user holds, as far as there is something to do. */
    private static String advice(DailyInputs.Value product, DailyInputs.Value share, List<PositionAdvice> advice) {
        return advice.stream().filter(each -> each.action() == PositionAdvice.Action.EXIT || each.action() == PositionAdvice.Action.TAKE_PARTIAL)
                .filter(each -> each.position().derivative() && share != null && each.position().security().isin().equals(share.isin()) && product.name().equals(each.position().product()))
                .findFirst().map(each -> "Die Handelsideen raten, " + (each.action() == PositionAdvice.Action.EXIT ? "auszusteigen" : "einen Teil zu verkaufen") + ": " + each.sentence()).orElse("");
    }

    // ── The depot as a whole ────────────────────────────────────

    /**
     * What the pieces held now won or lost together, in euros with the moves of the currencies. Counts one day for all of them:
     * where a market had a holiday nothing moved. Empty without a depot or when a third of it has no price.
     */
    Optional<DailyInputs.Depot> depot() {
        List<Item> held = items.stream().filter(item -> item.holding() != null).toList();
        LocalDate day = held.stream().map(item -> item.value().session()).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);
        if (day == null) return Optional.empty();
        BigDecimal before = BigDecimal.ZERO;
        BigDecimal after = BigDecimal.ZERO;
        List<String> without = new ArrayList<>();
        for (Item item : held) {
            BigDecimal[] worth = worth(item, day);
            if (worth == null) {
                without.add(item.value().name());
                continue;
            }
            before = before.add(worth[0]);
            after = after.add(worth[1]);
        }
        if (before.signum() <= 0 || without.size() * 3 > held.size()) return Optional.empty();
        double percent = DayMove.percent(before, after);
        // What was bought within the week did not win what the week won: only a day's move is told in money.
        BigDecimal amount = kind == DailyKind.WEEK ? null : after.subtract(before).setScale(2, RoundingMode.HALF_UP);
        return Optional.of(new DailyInputs.Depot(desk.practising().getAsBoolean(), day, percent, amount, EURO, without));
    }

    /** What a holding was worth at the close before and what it is worth now, in euros; null when either is unknown. */
    private BigDecimal[] worth(Item item, LocalDate day) {
        DailyInputs.Value value = item.value();
        DayMove move = item.move();
        if (value.price() == null || value.session() == null) return null;
        CurrencyRates rates = desk.services().findOr(CurrencyRates.class, CurrencyRates.none());
        BigDecimal pieces = item.pieces();
        ExchangeRate present = rates.rate(value.currency(), EURO).orElse(null);
        if (present == null) return null;
        BigDecimal after = present.convert(pieces.multiply(value.price()));
        if (kind != DailyKind.WEEK && value.session().isBefore(day)) return new BigDecimal[] {after, after};
        // A price in Germany ahead of New York is in euros already; its move says what the close before was worth.
        Double percent = value.move(kind);
        if (percent == null || percent <= -100) return null;
        if (value.early() || move == null) return new BigDecimal[] {after.divide(BigDecimal.valueOf(1 + percent / 100), MathContext.DECIMAL64), after};
        LocalDate from = kind == DailyKind.WEEK ? move.weekDay() : move.previous();
        ExchangeRate former = from == null ? present : rates.rateOn(value.currency(), EURO, from).orElse(present);
        return new BigDecimal[] {former.convert(pieces.multiply(kind == DailyKind.WEEK ? move.weekFrom() : move.before())), after};
    }
}
