package com.aresstack.aitrader.application.currency;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.data.FxSource;
import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Sourced;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;

/**
 * Joins the two sources of exchange rates. The currency pairs of the connection are asked against the euro
 * on the worker and kept for a minute; other pairs are crossed over the euro. Whichever is newer counts:
 * the running price while the connection quotes the pair, the reference rate otherwise.
 *
 * <p>By itself the service asks the connection for the dollar only, which the search finds by its securities
 * number. Searching another pair by its name brings a hundred certificates along, so that happens only for a
 * calculation that needs the running price; what it finds then serves everybody.
 *
 * <p>A running price that is far from the reference rate belongs to something else (a certificate on the
 * pair, the pair the other way round) and is left out with a line in the log.
 */
public final class SharedCurrencyRates implements CurrencyRates {
    /** The euro rates of the European Central Bank refer to this time of day. */
    static final LocalTime FIXING = LocalTime.of(14, 15);
    static final ZoneId FIXING_ZONE = ZoneId.of("Europe/Berlin");
    /** A running price is asked again after this time, when somebody needs it. */
    static final Duration QUOTE_LIFETIME = Duration.ofSeconds(60);
    /** A pair the connection does not quote is asked for again after this time only: every search costs it work. */
    static final Duration MISS_LIFETIME = Duration.ofMinutes(30);
    /** An older running price is no longer told as the price of this moment. */
    private static final Duration PRESENT = Duration.ofMinutes(15);
    /** A rate of the last days is the usual delay of a daily rate, also over bank holidays. */
    private static final Duration USUAL_DELAY = Duration.ofDays(5);
    /** No major currency moves this far between two fixings; what does is not the pair. */
    private static final BigDecimal IMPLAUSIBLE = new BigDecimal("0.10");
    private static final String EURO = "EUR";
    private static final System.Logger LOG = System.getLogger(SharedCurrencyRates.class.getName());

    private static final String DOLLAR = "USD";

    /** The last price of the connection for the units of a currency per euro. */
    private record Price(Sourced<BigDecimal> rate, Instant askedAt) {
    }

    /** What the connection quotes, and whether there is a connection to ask. */
    private record Pairs(FxSource source, BooleanSupplier connected) {
    }

    private final ReferenceRateSource references;
    private final Clock clock;
    private final Executor worker;
    /** Running prices by currency, each against the euro. */
    private final Map<String, Price> prices = new ConcurrentHashMap<>();
    /** When a pair was last searched in vain. */
    private final Map<String, Instant> misses = new ConcurrentHashMap<>();
    private final Set<String> asking = ConcurrentHashMap.newKeySet();
    private final Set<String> reported = ConcurrentHashMap.newKeySet();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private volatile Pairs pairs;

    /** @param worker runs the questions to the connection, one per currency at a time */
    public SharedCurrencyRates(ReferenceRateSource references, Clock clock, Executor worker) {
        this.references = references;
        this.clock = clock;
        this.worker = worker;
        references.onChange(this::changed);
    }

    /**
     * Takes in the currency pairs the connection quotes and gives them back completed by the reference
     * rates, for calculations that may wait for the connection.
     *
     * @param connected whether the connection can be asked; without one nobody searches
     */
    public FxSource complete(FxSource quoted, BooleanSupplier connected) {
        Pairs taken = new Pairs(quoted, connected);
        pairs = taken;
        prices.clear();
        misses.clear();
        return (base, quote) -> waiting(taken, base, quote);
    }

    /** Asks for the reference rates once more if the last attempt failed. */
    public void readAgain() {
        references.readAgain();
    }

    @Override public Optional<ExchangeRate> rate(String from, String to) {
        return find(from, to, today(), true);
    }

    @Override public Optional<ExchangeRate> rateOn(String from, String to, LocalDate day) {
        if (day == null) return Optional.empty();
        LocalDate today = today();
        // East of here the next day has begun already; further ahead nobody knows a rate.
        if (day.isAfter(today.plusDays(1))) return NoRates.same(from, to, DataQuality.LIVE);
        return find(from, to, day, !day.isBefore(today));
    }

    private Optional<ExchangeRate> find(String from, String to, LocalDate day, boolean now) {
        Optional<ExchangeRate> same = NoRates.same(from, to, DataQuality.LIVE);
        if (same.isPresent()) return same;
        CurrencyUnit source = CurrencyUnit.of(from).orElse(null);
        CurrencyUnit target = CurrencyUnit.of(to).orElse(null);
        if (source == null || target == null) return Optional.empty();
        Optional<ExchangeRate> reference = reference(source, target, day, now);
        if (!now) return reference;
        Optional<ExchangeRate> running = running(source, target);
        // After a break of the connection the reference rate may be the newer one.
        return running.isPresent() && (reference.isEmpty() || !running.get().asOf().isBefore(reference.get().asOf())) ? running : reference;
    }

    private Optional<ExchangeRate> reference(CurrencyUnit source, CurrencyUnit target, LocalDate day, boolean now) {
        ReferenceRateTable table = references.table();
        return table.on(source.currency(), target.currency(), day).map(fixing -> {
            Instant asOf = fixing.day().atTime(FIXING).atZone(FIXING_ZONE).toInstant();
            // A past day is answered by the rate that applied then: nothing about it is old.
            DataQuality quality = now ? graded(DataQuality.DELAYED, asOf) : DataQuality.DELAYED;
            return new ExchangeRate(source.code(), target.code(), scaled(fixing.value(), source, target), ExchangeRate.Kind.REFERENCE,
                    fixing.day(), asOf, table.label(), quality);
        });
    }

    /** The pair from the running prices against the euro; empty while one of them is not at hand. */
    private Optional<ExchangeRate> running(CurrencyUnit source, CurrencyUnit target) {
        Sourced<BigDecimal> first = leg(source.currency());
        Sourced<BigDecimal> second = leg(target.currency());
        if (first == null || second == null) return Optional.empty();
        BigDecimal value = second.value().divide(first.value(), ExchangeRate.PRECISION);
        boolean firstCounts = !EURO.equals(source.currency()) && (EURO.equals(target.currency()) || time(first).isBefore(time(second)));
        Sourced<BigDecimal> origin = firstCounts ? first : second;
        Instant asOf = time(origin);
        return Optional.of(new ExchangeRate(source.code(), target.code(), scaled(value, source, target), ExchangeRate.Kind.QUOTED,
                asOf.atZone(FIXING_ZONE).toLocalDate(), asOf, origin.source(), graded(origin.quality(), asOf)));
    }

    /** A price without a time is the one just read. */
    private Instant time(Sourced<BigDecimal> rate) {
        return rate.asOf() == null ? clock.instant() : rate.asOf();
    }

    /** How current a market rate is by its age: a price that ran an hour ago is delayed, not worthless. */
    private DataQuality graded(DataQuality told, Instant asOf) {
        if (told != DataQuality.LIVE && told != DataQuality.DELAYED && told != DataQuality.STALE) return told;
        Duration age = Duration.between(asOf, clock.instant());
        if (told == DataQuality.LIVE && age.compareTo(PRESENT) <= 0) return DataQuality.LIVE;
        return age.compareTo(USUAL_DELAY) <= 0 ? DataQuality.DELAYED : DataQuality.STALE;
    }

    /** Units of a currency for one euro as last quoted; {@code null} when unknown. Asks again when it is time. */
    private Sourced<BigDecimal> leg(String currency) {
        if (EURO.equals(currency)) return Sourced.of(BigDecimal.ONE, null, "", DataQuality.LIVE);
        Price price = prices.get(currency);
        boolean due = price != null ? !clock.instant().isBefore(price.askedAt().plus(QUOTE_LIFETIME))
                : DOLLAR.equals(currency) && !missed(EURO, currency);
        if (due) {
            ask(currency);
            price = prices.get(currency);
        }
        return price == null ? null : price.rate();
    }

    private void ask(String currency) {
        Pairs asked = pairs;
        if (asked == null || !asked.connected().getAsBoolean() || !asking.add(currency)) return;
        try {
            worker.execute(() -> {
                try {
                    quoted(asked, EURO, currency);
                } finally {
                    asking.remove(currency);
                }
            });
        } catch (RuntimeException refused) {
            // The worker is closing down; the reference rate stays.
            asking.remove(currency);
        }
    }

    /** Asks the connection for a pair, and keeps the answer for everybody; unavailable when it has none that can be right. */
    private Sourced<BigDecimal> quoted(Pairs asked, String base, String quote) {
        Sourced<BigDecimal> read;
        try {
            read = asked.source().rate(base, quote);
        } catch (RuntimeException failure) {
            LOG.log(System.Logger.Level.DEBUG, "Wechselkurs " + base + "/" + quote + " nicht lesbar", failure);
            read = Sourced.unavailable("", "");
        }
        if (!read.available() || !plausible(base, quote, read.value())) {
            misses.put(base + quote, clock.instant());
            // A price that cannot be read for once stays the last known one; its age says the rest.
            if (EURO.equals(base)) prices.computeIfPresent(quote, (key, before) -> new Price(before.rate(), clock.instant()));
            return Sourced.unavailable(read.source(), read.note());
        }
        misses.remove(base + quote);
        if (EURO.equals(base)) keep(quote, read);
        else if (EURO.equals(quote)) keep(base, read.map(value -> BigDecimal.ONE.divide(value, ExchangeRate.PRECISION)));
        return read;
    }

    private void keep(String currency, Sourced<BigDecimal> perEuro) {
        if (prices.put(currency, new Price(perEuro, clock.instant())) == null) changed();
    }

    /** Whether the connection was asked for the pair in vain a short while ago. */
    private boolean missed(String base, String quote) {
        Instant at = misses.get(base + quote);
        return at != null && clock.instant().isBefore(at.plus(MISS_LIFETIME));
    }

    /** Whether a running price can be the pair at all; without a reference rate it is believed. */
    private boolean plausible(String from, String to, BigDecimal value) {
        if (value.signum() <= 0) return false;
        Optional<ReferenceRateTable.Fixing> known = references.table().on(from, to, today());
        if (known.isEmpty()) return true;
        BigDecimal apart = value.divide(known.get().value(), ExchangeRate.PRECISION).subtract(BigDecimal.ONE).abs();
        if (apart.compareTo(IMPLAUSIBLE) <= 0) return true;
        if (reported.add(from + to)) {
            LOG.log(System.Logger.Level.WARNING, "Der Kurs " + value.toPlainString() + " für " + from + "/" + to
                    + " passt nicht zum Referenzkurs " + known.get().value().toPlainString() + " vom " + known.get().day()
                    + " und wird nicht verwendet.");
        }
        return false;
    }

    /** The answer for a caller that may wait: the pair itself as the connection quotes it, else what is at hand here. */
    private Sourced<BigDecimal> waiting(Pairs asked, String base, String quote) {
        CurrencyUnit source = CurrencyUnit.of(base).orElse(null);
        CurrencyUnit target = CurrencyUnit.of(quote).orElse(null);
        if (source == null || target == null || source.currency().equals(target.currency())) return asked.source().rate(base, quote);
        if (asked.connected().getAsBoolean() && !missed(source.currency(), target.currency())) {
            Sourced<BigDecimal> direct = quoted(asked, source.currency(), target.currency());
            if (direct.available()) return direct.map(value -> scaled(value, source, target));
        }
        return rate(base, quote).map(ExchangeRate::sourced).orElseGet(() -> Sourced.unavailable("", missing(base, quote)));
    }

    private static BigDecimal scaled(BigDecimal value, CurrencyUnit source, CurrencyUnit target) {
        return source.perUnit() == target.perUnit() ? value : value.multiply(NoRates.units(source, target), ExchangeRate.PRECISION);
    }

    @Override public String missing(String from, String to) {
        if (rate(from, to).isPresent()) return "";
        for (String written : List.of(from == null ? "" : from, to == null ? "" : to)) {
            if (CurrencyUnit.of(written).isEmpty()) {
                return written.isBlank() ? "Die Währung ist nicht bekannt." : "„" + written.strip() + "“ ist keine Währung.";
            }
        }
        ReferenceRateTable table = references.table();
        String problem = references.problem();
        if (table.isEmpty()) return problem.isEmpty() ? "Die Wechselkurse werden noch geladen." : problem;
        for (String written : List.of(from, to)) {
            String currency = CurrencyUnit.of(written).orElseThrow().currency();
            if (!EURO.equals(currency) && !table.currencies().contains(currency)) return "Für " + currency + " gibt es keinen Wechselkurs.";
        }
        return problem.isEmpty() ? "Für " + from + " und " + to + " gibt es keinen aktuellen Wechselkurs." : problem;
    }

    @Override public Subscription onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    private void changed() {
        for (Runnable listener : listeners) {
            try {
                listener.run();
            } catch (RuntimeException failure) {
                LOG.log(System.Logger.Level.WARNING, "Ein Empfänger der Wechselkurse ist gescheitert", failure);
            }
        }
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(FIXING_ZONE));
    }
}
