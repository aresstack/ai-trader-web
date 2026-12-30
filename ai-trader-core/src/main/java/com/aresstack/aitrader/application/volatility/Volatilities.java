package com.aresstack.aitrader.application.volatility;

import com.aresstack.aitrader.application.briefing.Subject;
import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.product.ProductSituations;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.history.SessionTimes;
import com.aresstack.aitrader.application.research.statistics.SecurityStatistics;
import com.aresstack.aitrader.application.volatility.VolatilityPicture.Own;
import com.aresstack.aitrader.application.volatility.WarrantVolatility.Reading;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.statistics.VolatilityPoint;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * How much a security fluctuates and how much the market expects it to, from what the program knows already: daily
 * prices, the volatility index of an index, and the prices of warrants. A warrant leads to its underlying.
 *
 * <p>{@link #follow} tells at once what is stored and goes on telling while more arrives; it never waits.
 */
public final class Volatilities {
    /** Trading days for the measure of a year compared with the year before. */
    private static final int SESSIONS = 520;
    /** Somebody who clicks through a list does not want the warrants of every line. */
    static final Duration DWELL = Duration.ofMillis(1500);
    private static final Duration AGAIN = Duration.ofMinutes(15);
    /** The statistics remember for a minute that nothing was known. */
    private static final Duration UNKNOWN = Duration.ofSeconds(65);
    /** A smaller change of a warrant's own volatility is not worth telling. */
    private static final double NOTICEABLE = 0.002;

    /** What the figures come from; each is asked for when it is needed and may be missing then. */
    public record Sources(Supplier<SecurityStatistics> statistics, Supplier<DailyHistory> history, Supplier<FittingProducts> products,
                          Supplier<ProductLinks> links, Supplier<Optional<ProductSituations>> situations, ExpectedDiary diary) {
    }

    private final Sources sources;
    private final Clock clock;
    private final Executor worker;
    private final Duration dwell;

    public Volatilities(Sources sources, Clock clock, Executor worker) {
        this(sources, clock, worker, DWELL);
    }

    Volatilities(Sources sources, Clock clock, Executor worker, Duration dwell) {
        this.sources = Objects.requireNonNull(sources, "sources");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.worker = Objects.requireNonNull(worker, "worker");
        this.dwell = dwell;
    }

    /** @param listener called on a background thread, one call after the other */
    public Subscription follow(Instrument instrument, Consumer<VolatilityPicture> listener) {
        Following following = new Following(instrument, listener);
        following.run(following::start);
        return following;
    }

    /** One complete answer, or what is known when the patience ends. Blocks; for advisors, never on the user interface. */
    public VolatilityPicture await(Instrument instrument, Duration patience) {
        AtomicReference<VolatilityPicture> latest = new AtomicReference<>();
        CountDownLatch complete = new CountDownLatch(1);
        try (Subscription ignored = follow(instrument, picture -> {
            latest.set(picture);
            if (!picture.loadingActual() && !picture.searching()) complete.countDown();
        })) {
            complete.await(patience.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        return latest.get();
    }

    private final class Following implements Subscription {
        private final Instrument instrument;
        private final Consumer<VolatilityPicture> listener;
        private final List<Subscription> watches = new ArrayList<>();
        private Subscription search;
        private volatile boolean closed;
        /** Counts the subjects; an answer for an earlier one is dropped. */
        private int round;
        private Instrument subject;
        private HomeMarket market;
        private Optional<VolatilityProfile> actual = Optional.empty();
        private List<VolatilityPoint> actualCourse = List.of();
        private Optional<ExpectedVolatility> expected = Optional.empty();
        private List<VolatilityPoint> expectedCourse = List.of();
        private List<Reading> readings = List.of();
        private ProductSituation situation;
        private double toldOwn;
        private OptionalDouble close = OptionalDouble.empty();
        private String currency = "";
        private boolean loading = true;
        private boolean searching = true;

        Following(Instrument instrument, Consumer<VolatilityPicture> listener) {
            this.instrument = Objects.requireNonNull(instrument, "instrument");
            this.listener = Objects.requireNonNull(listener, "listener");
        }

        private void run(Runnable step) {
            try {
                worker.execute(() -> guarded(step));
            } catch (RejectedExecutionException closing) {
                // The program ends.
            }
        }

        private void later(Duration delay, Runnable step) {
            CompletableFuture.delayedExecutor(delay.toMillis(), TimeUnit.MILLISECONDS).execute(() -> {
                if (!closed) run(step);
            });
        }

        private void guarded(Runnable step) {
            if (closed) return;
            try {
                step.run();
            } catch (RuntimeException failed) {
                System.getLogger(Volatilities.class.getName()).log(System.Logger.Level.WARNING, "Schwankung nicht ermittelt.", failed);
                synchronized (this) {
                    loading = searching = false;
                    if (subject != null) tell();
                }
            }
        }

        // ── What it is about ────────────────────────────────────

        void start() {
            ProductLinks links = sources.links().get();
            InstrumentRef asked = InstrumentRef.of(instrument);
            keep(links.onChange(link -> {
                if (InstrumentRef.of(link.instrument()).sameInstrument(asked)) run(() -> about(link));
            }));
            ProductLink link = links.focus(instrument);
            about(link);
            // Only an ordinary warrant is priced by the fluctuation in the same way as the ones it is compared with.
            if (link.product()) sources.situations().get().ifPresent(situations -> keep(situations.follow(instrument, this::own)));
        }

        private synchronized void keep(Subscription watch) {
            if (closed) watch.close();
            else watches.add(watch);
        }

        private void about(ProductLink link) {
            // While the underlying of a warrant is being looked up, the warrant's own ups and downs would only mislead.
            boolean unknown = link.product() && !link.known();
            Instrument next = VolatilityIndexes.itself(link.subject().isin())
                    .map(entry -> new Instrument(entry.underlying(), entry.underlyingName(), "", "", entry.underlying(), "", null, List.of(), "", "Index"))
                    .orElse(link.subject());
            int mine;
            synchronized (this) {
                if (unknown) {
                    subject = next;
                    loading = searching = link.state() == ProductLink.State.SEARCHING;
                    tell();
                    return;
                }
                if (market != null && subject != null && subject.isin().equals(next.isin()) && subject.id().equals(next.id())) return;
                mine = ++round;
                subject = next;
                market = home(next);
                actual = Optional.empty();
                actualCourse = List.of();
                expected = Optional.empty();
                expectedCourse = List.of();
                readings = List.of();
                close = OptionalDouble.empty();
                loading = searching = !next.isin().isBlank();
            }
            if (next.isin().isBlank()) {
                synchronized (this) {
                    tell();
                }
                return;
            }
            stored(mine);
            sources.products().get().known(request(next)).ifPresent(known -> warrants(mine, known, false));
            load(mine, true);
        }

        private HomeMarket home(Instrument of) {
            if (of.isIndex()) return Subject.INDEXES;
            return sources.statistics().get().home(of.isin()).orElseGet(() -> Subject.of(of, null, null).home());
        }

        private synchronized boolean current(int mine) {
            return !closed && mine == round;
        }

        // ── What it did ─────────────────────────────────────────

        /** Shows what is stored, without asking anybody. */
        private void stored(int mine) {
            SecurityStatistics statistics = sources.statistics().get();
            String isin = subject.isin();
            Optional<VolatilityProfile> profile = statistics.volatility(isin, market);
            List<VolatilityPoint> course = statistics.volatilityCourse(isin, market);
            Optional<DailySeries> days = sources.history().get().stored(isin, market, 1);
            Optional<VolatilityIndexes.Entry> index = VolatilityIndexes.of(isin);
            Optional<DailySeries> levels = index.flatMap(entry -> sources.history().get().stored(entry.isin(), Subject.INDEXES, VolatilityProfile.YEAR));
            List<VolatilityPoint> noted = sources.diary().course(isin);
            synchronized (this) {
                if (!current(mine)) return;
                if (profile.isPresent()) {
                    actual = profile;
                    actualCourse = course;
                }
                days.flatMap(DailySeries::last).ifPresent(bar -> close = OptionalDouble.of(bar.close().doubleValue()));
                days.ifPresent(series -> currency = series.listing().currency());
                boolean stated = levels.filter(series -> stated(index.orElseThrow(), series)).isPresent();
                if (!stated && (expected.isEmpty() || expected.get().basis() == ExpectedVolatility.Basis.WARRANTS)) expectedCourse = lastYear(noted);
                tell();
            }
        }

        /** Takes a volatility index; false when its last level is too old to say anything about the time to come. */
        private boolean stated(VolatilityIndexes.Entry index, DailySeries levels) {
            Optional<DailyBar> last = levels.last();
            LocalDate today = LocalDate.now(clock.withZone(Subject.INDEXES.zone()));
            if (last.isEmpty() || last.get().session().isBefore(today.minusDays(7)) || last.get().close().signum() <= 0) return false;
            expected = Optional.of(new ExpectedVolatility(ExpectedVolatility.Basis.INDEX, last.get().close().doubleValue() / 100, VolatilityIndexes.DAYS,
                    0, 0, index.name(), levels.checkedAt()));
            expectedCourse = lastYear(levels.bars().stream().map(bar -> new VolatilityPoint(bar.session(), bar.close().doubleValue() / 100)).toList());
            searching = false;
            return true;
        }

        private List<VolatilityPoint> lastYear(List<VolatilityPoint> course) {
            LocalDate first = LocalDate.now(clock).minusYears(1);
            return course.stream().filter(point -> !point.day().isBefore(first)).toList();
        }

        private void load(int mine, boolean first) {
            if (!current(mine)) return;
            Instrument about = subject;
            DailyHistory history = sources.history().get();
            days(history, about.isin(), about.name(), market);
            VolatilityIndexes.of(about.isin()).ifPresent(index -> days(history, index.isin(), index.name(), Subject.INDEXES));
            boolean missing, wanted;
            synchronized (this) {
                if (!current(mine)) return;
                loading = false;
            }
            stored(mine);
            synchronized (this) {
                missing = actual.isEmpty();
                wanted = expected.isEmpty() || expected.get().basis() == ExpectedVolatility.Basis.WARRANTS;
            }
            if (missing && first) later(UNKNOWN, () -> stored(mine));
            if (wanted) later(first ? dwell : Duration.ZERO, () -> search(mine));
            later(AGAIN, () -> load(mine, false));
        }

        private void days(DailyHistory history, String isin, String name, HomeMarket at) {
            try {
                history.series(isin, name, at, SESSIONS);
            } catch (RuntimeException unreachable) {
                // What is stored stays.
            }
        }

        // ── What the market expects ─────────────────────────────

        /** The warrants of all issuers the user would look at anyway, so that another search for them costs nothing. */
        private FittingProducts.Request request(Instrument underlying) {
            return FittingProducts.Request.usual(underlying, View.RISES).of(ProductFamily.WARRANT).from("");
        }

        private void search(int mine) {
            if (!current(mine)) return;
            Subscription started = sources.products().get().search(request(subject), result -> guarded(() -> warrants(mine, result, true)));
            synchronized (this) {
                if (current(mine)) {
                    if (search != null) search.close();
                    search = started;
                    return;
                }
            }
            started.close();
        }

        /** @param fresh whether it was just read, not remembered from an earlier search */
        private void warrants(int mine, FittingProducts.Result result, boolean fresh) {
            Instant now = clock.instant();
            LocalDate today = LocalDate.now(clock);
            List<Reading> read = WarrantVolatility.readings(result.of(ProductFamily.WARRANT), today);
            Optional<ExpectedVolatility> found = WarrantVolatility.expected(read, result.at() == null ? now : result.at());
            synchronized (this) {
                if (!current(mine) || expected.filter(known -> known.basis() == ExpectedVolatility.Basis.INDEX).isPresent()) return;
                if (found.isPresent()) {
                    expected = found;
                    readings = read;
                    // While the home exchange sleeps, the issuers know more than its last price, and the two do not fit together.
                    if (fresh && result.finished() && SessionTimes.open(market, now)) {
                        sources.diary().note(subject.isin(), SessionTimes.calendar(market).dayOf(now), found.get().value());
                        expectedCourse = lastYear(sources.diary().course(subject.isin()));
                    }
                }
                if (fresh && result.finished()) searching = false;
                tell();
            }
        }

        private void own(ProductSituation now) {
            synchronized (this) {
                double value = now.expectedVolatility().orElse(0);
                ProductType type = now.link().type();
                if (type != ProductType.CLASSIC_CALL && type != ProductType.CLASSIC_PUT) return;
                if (closed || value <= 0 || situation != null && Math.abs(value - toldOwn) < NOTICEABLE) return;
                situation = now;
                toldOwn = value;
                if (subject != null) tell();
            }
        }

        private Optional<Own> own() {
            if (situation == null) return Optional.empty();
            OptionalDouble peers = situation.strike().isEmpty() || situation.daysLeft().isEmpty() ? OptionalDouble.empty()
                    : WarrantVolatility.like(InstrumentRef.of(instrument).key(), situation.strike().get().price().doubleValue(), situation.daysLeft().getAsLong(), readings);
            return Optional.of(new Own(toldOwn, peers));
        }

        /** Only while holding the lock, so that no older picture follows a newer one. */
        private void tell() {
            if (closed) return;
            listener.accept(new VolatilityPicture(instrument, subject, actual, actualCourse, expected, expectedCourse, own(), close, currency, loading, searching));
        }

        @Override public synchronized void close() {
            closed = true;
            watches.forEach(Subscription::close);
            watches.clear();
            if (search != null) search.close();
        }
    }
}
