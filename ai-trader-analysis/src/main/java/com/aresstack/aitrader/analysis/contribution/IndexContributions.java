package com.aresstack.aitrader.analysis.contribution;

import com.aresstack.aitrader.analysis.contribution.IndexMembershipPort.Membership;
import com.aresstack.aitrader.analysis.drawing.TradingTimeAxis;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/**
 * Loads what the contribution view of one index needs and calculates the matrix: members with
 * their periods, their price series for the requested span only (a few at a time), and the
 * weights. Price series are kept per security, interval and start date for a short while, so a
 * live update of the index recalculates without asking for every member again.
 *
 * <p>Blocking; call from a worker thread. The caller passes a check that tells when the answer
 * is no longer wanted (another index, interval or span was chosen); loading then stops.
 */
public final class IndexContributions implements AutoCloseable {
    private static final int PARALLEL = 4;
    private static final Duration INTRADAY_FRESH = Duration.ofSeconds(60);
    private static final Duration DAILY_FRESH = Duration.ofMinutes(15);

    /**
     * @param notes   what the reader should know about the data, in plain words
     * @param sources member id to price source
     */
    public record Result(ContributionMatrix matrix, List<String> notes, Instant loadedAt) { }

    private record Key(String isin, AggregationPeriod period, LocalDate start) { }

    /** @param prices empty when the source does not know the security */
    private record Kept(Optional<MemberPricePort.Prices> prices, Instant at) { }

    private final IndexMembershipPort memberships;
    private final MemberPricePort prices;
    private final IndexWeightPort weights;
    private final Clock clock;
    private final ZoneId zone;
    private final Map<Key, Kept> kept = new ConcurrentHashMap<>();
    private final ExecutorService pool = Executors.newFixedThreadPool(PARALLEL, runnable -> {
        Thread thread = new Thread(runnable, "index-contributions");
        thread.setDaemon(true);
        return thread;
    });

    public IndexContributions(IndexMembershipPort memberships, MemberPricePort prices, IndexWeightPort weights, Clock clock, ZoneId zone) {
        this.memberships = memberships;
        this.prices = prices;
        this.weights = weights == null ? IndexWeightPort.none() : weights;
        this.clock = clock;
        this.zone = zone;
    }

    /**
     * @param indexCandles the observed index as the chart shows it
     * @param unwanted     true once the caller moved on; checked between members
     * @param progress     number of members loaded so far, for a progress line; may be null
     * @return empty when the index has no known members
     * @throws CancellationException when the answer is no longer wanted
     */
    public Optional<Result> load(String indexIsin, List<Candle> indexCandles, AggregationPeriod period, HistoryRequest request,
                                 BooleanSupplier unwanted, IntConsumer progress) {
        if (indexCandles.isEmpty()) return Optional.empty();
        List<Membership> members = memberships.members(indexIsin);
        if (members.isEmpty()) return Optional.empty();
        Instant[] times = new Instant[indexCandles.size()];
        double[] levels = new double[indexCandles.size()];
        for (int i = 0; i < times.length; i++) {
            times[i] = indexCandles.get(i).time();
            levels[i] = indexCandles.get(i).close() == null ? Double.NaN : indexCandles.get(i).close().doubleValue();
        }
        Duration step = TradingTimeAxis.duration(period);
        IndexSeries index = new IndexSeries(times, levels, step);
        Instant first = times[0];
        List<Membership> relevant = members.stream().filter(member -> member.validTo() == null || member.validTo().isAfter(first)).toList();
        AtomicInteger done = new AtomicInteger();
        List<Future<Optional<MemberPricePort.Prices>>> pending = new ArrayList<>();
        for (Membership member : relevant) {
            pending.add(pool.submit(() -> {
                if (unwanted.getAsBoolean()) throw new CancellationException();
                Optional<MemberPricePort.Prices> loaded = prices(member, period, request);
                if (progress != null) progress.accept(done.incrementAndGet());
                return loaded;
            }));
        }
        List<MemberSeries> series = new ArrayList<>();
        int failed = 0;
        int unknown = 0;
        boolean adjusted = true;
        try {
            for (int i = 0; i < relevant.size(); i++) {
                Membership member = relevant.get(i);
                Optional<MemberPricePort.Prices> loaded;
                try {
                    loaded = pending.get(i).get();
                } catch (java.util.concurrent.ExecutionException failure) {
                    if (failure.getCause() instanceof CancellationException cancelled) throw cancelled;
                    failed++;
                    loaded = Optional.empty();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new CancellationException();
                }
                double[] closes = new double[times.length];
                Arrays.fill(closes, Double.NaN);
                String source = "";
                if (loaded.isPresent()) {
                    align(loaded.get().candles(), times, step, period, closes);
                    if (period != AggregationPeriod.ONE_DAY) carryForward(closes, times, zone);
                    source = loaded.get().source();
                    adjusted &= loaded.get().adjusted();
                } else {
                    unknown++;
                }
                series.add(new MemberSeries(member.isin(), member.name(), member.group(), closes, member.validFrom(), member.validTo(), source));
            }
        } finally {
            for (Future<?> future : pending) future.cancel(false);
        }
        if (unwanted.getAsBoolean()) throw new CancellationException();
        Optional<IndexWeights> known = weights.weights(indexIsin, series);
        ContributionMatrix matrix = IndexContributionCalculator.compute(index, series, known.orElse(null), List.of(), IndexVariant.PRICE, true);
        List<String> notes = new ArrayList<>();
        if (unknown > 0) notes.add(unknown + " von " + relevant.size() + " Titeln ohne Kursreihe" + (failed > 0 ? " (" + failed + " Abrufe fehlgeschlagen)" : ""));
        if (known.isEmpty()) notes.add("Keine belastbaren Gewichte: nur Aktienänderung in %");
        else if (known.get().quality() == IndexWeights.Quality.ESTIMATED) notes.add("Gewichte geschätzt: " + known.get().source());
        if (!adjusted) notes.add("Bereinigung der Kursreihen um Splits und Ausschüttungen nicht gesichert");
        return Optional.of(new Result(matrix, List.copyOf(notes), clock.instant()));
    }

    /** Forget the kept price series, e.g. after the connection came back. */
    public void forget() {
        kept.clear();
    }

    private Optional<MemberPricePort.Prices> prices(Membership member, AggregationPeriod period, HistoryRequest request) {
        Key key = new Key(member.isin(), period, request.startDate());
        Kept known = kept.get(key);
        Duration fresh = period == AggregationPeriod.ONE_DAY ? DAILY_FRESH : INTRADAY_FRESH;
        Instant now = clock.instant();
        if (known != null && Duration.between(known.at(), now).compareTo(fresh) < 0) return known.prices();
        Optional<MemberPricePort.Prices> loaded = prices.prices(member.isin(), member.name(), request);
        kept.put(key, new Kept(loaded, now));
        return loaded;
    }

    /** Put each member candle on the index column that covers its start; daily candles go by their trading day. */
    private void align(List<Candle> candles, Instant[] times, Duration step, AggregationPeriod period, double[] closes) {
        if (period == AggregationPeriod.ONE_DAY) {
            Map<LocalDate, Integer> columns = new java.util.HashMap<>();
            for (int i = 0; i < times.length; i++) columns.put(times[i].atZone(zone).toLocalDate(), i);
            for (Candle candle : candles) {
                if (candle.time() == null || candle.close() == null) continue;
                Integer column = columns.get(candle.time().atZone(zone).toLocalDate());
                if (column != null) closes[column] = candle.close().doubleValue();
            }
            return;
        }
        long[] starts = Arrays.stream(times).mapToLong(Instant::toEpochMilli).toArray();
        for (Candle candle : candles) {
            if (candle.time() == null || candle.close() == null) continue;
            long at = candle.time().toEpochMilli();
            int found = Arrays.binarySearch(starts, at);
            int column = found >= 0 ? found : -found - 2;
            if (column < 0 || at >= starts[column] + step.toMillis()) continue;
            closes[column] = candle.close().doubleValue();
        }
    }

    /**
     * Inside a day a venue writes a candle only for an interval with a trade. Between two candles
     * of a member on the same trading day an interval without one therefore means "no trade,
     * price unchanged", not "price unknown": it keeps the last close. Nothing is assumed before
     * the first and after the last candle, nor across a night: a day without candles stays unknown
     * and the opening move is not put off.
     */
    static void carryForward(double[] closes, Instant[] times, ZoneId zone) {
        int before = -1;
        for (int i = 0; i < closes.length; i++) {
            if (Double.isNaN(closes[i])) continue;
            if (before >= 0 && i - before > 1
                    && times[before].atZone(zone).toLocalDate().equals(times[i].atZone(zone).toLocalDate())) {
                for (int gap = before + 1; gap < i; gap++) closes[gap] = closes[before];
            }
            before = i;
        }
    }

    @Override public void close() {
        pool.shutdownNow();
    }
}
