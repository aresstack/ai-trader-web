package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.application.events.UpcomingEvents;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.product.Holding;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Looks after the products the user holds and speaks up in time about what never happens to a share: the last day
 * comes nearer, the time value melts, the company behind it reports before the end, the issuer makes no price, the
 * barrier comes near. Every occasion is told once, also after a restart.
 *
 * <p>Somebody calls {@link #look()} about once a minute. It returns at once and works in the background. What the
 * user sets in {@link ProductMemory} counts from the next look on.
 */
public final class ProductWatch {
    private static final System.Logger LOG = System.getLogger(ProductWatch.class.getName());
    /** Everything but the quotes changes slowly, and some certificates take a second to be valued. */
    private static final Duration EVERYTHING = Duration.ofMinutes(15);
    /** An issuer who pauses for a moment is no news. */
    private static final Duration SILENCE = Duration.ofMinutes(5);
    /** Some begin the day later than their venue. */
    private static final Duration LATE_START = Duration.ofHours(1);
    /** The time value has calmed down once it is this far below the limit; around the limit nothing is told twice. */
    private static final double CALM = 0.8;
    /** Up to so many products get a notice each, more of them share one. */
    private static final int SEPARATE = 2;

    /**
     * Products in one place. A product that lies in several counts for the first of them.
     *
     * @param name what a hint adds to the name of the product; empty for the depot of the bank
     */
    public record Depot(String name, Holdings holdings) {
    }

    /** Where the hints go; called on a worker. */
    public interface Voice {
        void tell(ProductHint hint);

        /** What the hint said no longer holds. */
        void settle(String id);
    }

    private record Owned(String key, String place, String depot, ProductLink link, Holding holding) {
    }

    private final ProductLinks links;
    private final ProductSituations situations;
    private final List<Depot> depots;
    private final Supplier<UpcomingEvents> events;
    private final TradingData data;
    private final BooleanSupplier online;
    private final KnockOutAlarms alarms;
    private final ProductMemory memory;
    private final TradingEnvironment environment;
    private final Voice voice;
    private final AtomicBoolean looking = new AtomicBoolean();
    // Only the one look at a time touches these.
    private boolean again;
    private List<Owned> lookedAt = List.of();
    private ProductReminders lookedFor;
    private Instant lookedLast = Instant.MIN;
    private LocalDate lookedOn = LocalDate.MIN;
    private final Map<String, Silence> quoting = new HashMap<>();
    /** Reports whose usual move is being read. */
    private final Set<String> asked = new HashSet<>();

    /** How long an issuer has made no price for a product. */
    private static final class Silence {
        final Listing venue;
        Instant since;
        LocalDate quotedOn;
        boolean told;

        Silence(Listing venue) {
            this.venue = venue;
        }
    }

    /**
     * @param events dates of the companies; asked at every look, for the calendar may come later than this
     * @param online whether quotes can be expected; nothing is looked at while it is false
     */
    public ProductWatch(ProductLinks links, ProductSituations situations, List<Depot> depots, Supplier<UpcomingEvents> events, TradingData data,
                        BooleanSupplier online, KnockOutAlarms alarms, ProductMemory memory, TradingEnvironment environment, Voice voice) {
        this.links = Objects.requireNonNull(links, "links");
        this.situations = Objects.requireNonNull(situations, "situations");
        this.depots = List.copyOf(depots);
        this.events = Objects.requireNonNull(events, "events");
        this.data = Objects.requireNonNull(data, "data");
        this.online = Objects.requireNonNull(online, "online");
        this.alarms = Objects.requireNonNull(alarms, "alarms");
        this.memory = Objects.requireNonNull(memory, "memory");
        this.environment = Objects.requireNonNull(environment, "environment");
        this.voice = Objects.requireNonNull(voice, "voice");
    }

    public void look() {
        if (!online.getAsBoolean() || !looking.compareAndSet(false, true)) return;
        try {
            environment.worker().execute(() -> {
                try {
                    round();
                } catch (RuntimeException failure) {
                    LOG.log(System.Logger.Level.WARNING, "Die eigenen Scheine ließen sich nicht prüfen.", failure);
                } finally {
                    looking.set(false);
                }
            });
        } catch (RejectedExecutionException programEnds) {
            looking.set(false);
        }
    }

    private void round() {
        Instant now = environment.clock().instant();
        LocalDate today = LocalDate.now(environment.clock());
        Set<String> read = new HashSet<>();
        List<Owned> owned = owned(today, read);
        quotes(owned, now, today);
        ProductReminders wanted = memory.current().reminders();
        if (!again && owned.equals(lookedAt) && wanted.equals(lookedFor) && today.equals(lookedOn) && now.isBefore(lookedLast.plus(EVERYTHING))) return;
        again = false;
        lookedAt = owned;
        lookedFor = wanted;
        lookedLast = now;
        lookedOn = today;
        List<OwnProduct> products = owned.stream()
                .map(one -> new OwnProduct(one.key(), one.place(), one.depot(), situations.now(one.link().instrument(), one.holding()))).toList();
        reminders(products, today);
        alarms.look(products, read, today);
    }

    /**
     * Asking for the link of a product nobody knows yet starts looking it up; it is part of a later look.
     *
     * @param read filled with the accounts that could be read
     */
    private List<Owned> owned(LocalDate today, Set<String> read) {
        Map<String, Owned> all = new LinkedHashMap<>();
        for (Depot depot : depots) {
            String place = depot.name() + "|" + depot.holdings().account().orElse("");
            if (depot.holdings().account().isPresent()) read.add(place);
            for (Holdings.Held held : depot.holdings().all()) {
                ProductLink link = links.find(held.security());
                if (!link.product() || !link.known() || link.ended(today)) continue;
                String key = InstrumentRef.of(link.instrument()).key();
                all.putIfAbsent(key, new Owned(key, place, depot.name(), link, held.holding()));
            }
        }
        return List.copyOf(all.values());
    }

    // ── Time and money ──────────────────────────────────────────

    /** What one look has to say; the occasions are kept before anything is told. */
    private final class Findings {
        final ProductReminders wanted = memory.current().reminders();
        final Map<String, LocalDate> told = memory.current().told();
        final List<String> dealtWith = new ArrayList<>();
        final List<String> over = new ArrayList<>();
        final List<OwnProduct> ending = new ArrayList<>();
        final List<OwnProduct> melting = new ArrayList<>();
        final List<ProductHint> hints = new ArrayList<>();
    }

    private void reminders(List<OwnProduct> products, LocalDate today) {
        Findings findings = new Findings();
        Map<Instrument, List<OwnProduct>> bySubject = new LinkedHashMap<>();
        for (OwnProduct one : products) {
            if (one.situation().knockedOut()) continue;
            boolean ending = expiry(one, today, findings);
            decay(one, ending, findings);
            bySubject.computeIfAbsent(one.link().subject(), subject -> new ArrayList<>()).add(one);
        }
        if (findings.wanted.reportDays() > 0) bySubject.forEach((subject, all) -> report(subject, all, today, findings));
        grouped("product-expiry", findings.ending, ProductHint::expiry, findings);
        grouped("product-decay", findings.melting, ProductHint::decay, findings);
        memory.change(state -> state.forgetting(findings.over::contains).telling(findings.dealtWith, today));
        findings.hints.forEach(voice::tell);
    }

    /** The nearest reminder that has come up; the ones before it are dealt with too. */
    private static boolean expiry(OwnProduct one, LocalDate today, Findings findings) {
        long days = one.link().daysLeft(today).orElse(Long.MAX_VALUE);
        List<Integer> reached = findings.wanted.expiry().stream().filter(limit -> days <= limit).toList();
        if (reached.isEmpty()) return false;
        String about = "expiry:" + one.key() + ":" + one.link().lastDay().orElseThrow() + ":";
        if (findings.told.containsKey(about + reached.getLast())) return false;
        reached.forEach(limit -> findings.dealtWith.add(about + limit));
        findings.ending.add(one);
        return true;
    }

    private static void decay(OwnProduct one, boolean ending, Findings findings) {
        String about = "decay:" + one.key();
        double limit = findings.wanted.decay();
        Optional<Double> percent = one.situation().lossPerDayShare().map(share -> share.doubleValue() * 100);
        // The daily costs of a product without an end are no time value that melts.
        if (percent.isEmpty() || one.link().endless()) return;
        boolean told = findings.told.containsKey(about);
        if (told && percent.get() < limit * CALM) findings.over.add(about);
        if (told || limit <= 0 || percent.get() < limit) return;
        findings.dealtWith.add(about);
        // That the end is near already says what each day costs.
        if (!ending) findings.melting.add(one);
    }

    private void report(Instrument company, List<OwnProduct> products, LocalDate today, Findings findings) {
        UpcomingEvents calendar = events.get();
        UpcomingEvent report = calendar.nextReport(company).orElse(null);
        if (report == null || report.day().isBefore(today) || report.day().isAfter(today.plusDays(findings.wanted.reportDays()))) return;
        List<OwnProduct> concerned = products.stream().filter(one -> one.link().lastDay().map(last -> !report.day().isAfter(last)).orElse(true)).toList();
        // A guessed day that has passed moves along with today, and it is told once.
        LocalDate named = report.entry().filter(entry -> report.guessed()).map(entry -> entry.firstKnown().date()).orElse(report.day());
        String about = "report:" + InstrumentRef.of(company).key() + ":" + named;
        if (concerned.isEmpty() || findings.told.containsKey(about)) return;
        if (report.usualMove().isEmpty() && asked.add(about)) {
            // How far the price usually goes then is worth one more look.
            calendar.prepare(company);
            again = true;
            return;
        }
        findings.dealtWith.add(about);
        findings.hints.add(ProductHint.report("product-" + about, company.name(), report, concerned));
    }

    private interface Wording {
        ProductHint of(String id, List<OwnProduct> products);
    }

    private static void grouped(String topic, List<OwnProduct> products, Wording wording, Findings findings) {
        if (products.size() > SEPARATE) findings.hints.add(wording.of(topic, products));
        else products.forEach(one -> findings.hints.add(wording.of(topic + ":" + one.key(), List.of(one))));
    }

    // ── Quotes ──────────────────────────────────────────────────

    private void quotes(List<Owned> owned, Instant now, LocalDate today) {
        Set<String> keys = new HashSet<>();
        boolean wanted = memory.current().reminders().quotes();
        for (Owned one : owned) {
            keys.add(one.key());
            Silence silence = quoting.get(one.key());
            if (silence == null) {
                Listing venue = wanted ? situations.venue(one.link()).orElse(null) : null;
                if (venue == null) continue;
                quoting.put(one.key(), silence = new Silence(venue));
            }
            TradingCalendar calendar = data.calendar(silence.venue.exchangeId());
            Boolean quoted = !wanted || !calendar.inSession(now) ? null : quoted(data.quote(silence.venue));
            if (Boolean.TRUE.equals(quoted)) silence.quotedOn = today;
            if (!Boolean.FALSE.equals(quoted)) {
                over(one.key(), silence);
                continue;
            }
            if (silence.since == null) silence.since = now;
            Duration patience = today.equals(silence.quotedOn) ? SILENCE : LATE_START;
            if (silence.told || Duration.between(silence.since, now).compareTo(patience) < 0) continue;
            silence.told = true;
            voice.tell(ProductHint.quotes(quotesOf(one.key()), one.link(), one.depot(), silence.venue, silence.since));
        }
        quoting.entrySet().removeIf(entry -> {
            if (keys.contains(entry.getKey())) return false;
            over(entry.getKey(), entry.getValue());
            return true;
        });
    }

    private void over(String key, Silence silence) {
        silence.since = null;
        if (!silence.told) return;
        silence.told = false;
        voice.settle(quotesOf(key));
    }

    private static String quotesOf(String key) {
        return "product-quotes:" + key;
    }

    /** Whether somebody buys the product; null when the venue says nothing at all, which tells nothing about the issuer. */
    private static Boolean quoted(QuoteSnapshot quote) {
        if (quote.bid().known().filter(price -> price.signum() > 0).isPresent()) return true;
        return quote.last().available() || quote.ask().available() ? false : null;
    }
}
