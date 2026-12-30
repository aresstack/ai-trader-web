package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.briefing.SecurityForm;
import com.aresstack.aitrader.application.events.InstrumentLinks;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;

/**
 * Whose dates concern a security. A share stands for its company; a warrant or certificate for the company
 * behind it, so a position in a product shows the share's report, and the day the product itself ends. That may
 * take a product sheet, so it runs on the worker: until an answer is there the product counts by its own
 * identifier only, and the listeners are called once more is known.
 *
 * <p>An ambiguous underlying contributes all its candidates: an event shown once too often costs a glance, one
 * left out can cost a position held through a report.
 */
final class ProductLinks implements InstrumentLinks {
    /** How long an unanswered or unknown resolution rests before it is asked again. */
    static final Duration RETRY = Duration.ofMinutes(2);
    /** The broker's categories of exchange traded derivatives, which {@link SecurityForm} does not count as products. */
    private static final Set<String> DERIVED = Set.of("option", "future", "mini-future", "strukturiertes produkt", "bezugs-/optionsrecht", "swap", "forward");

    /** Where the data of a product come from. Every method may block and may fail. */
    interface Products {
        UnderlyingLink underlying(InstrumentRef product);

        /** The day the product ends; null when it has none or none is known. */
        LocalDate end(InstrumentRef product);
    }

    /**
     * What is known about one product.
     *
     * @param underlyings what the product depends on; the security itself when it is a share
     */
    record Resolved(Link link, List<Instrument> underlyings, Instant at) {
        /** Name of the underlying as the source writes it; empty when unknown. */
        String name() {
            return underlyings.isEmpty() ? "" : underlyings.get(0).name();
        }
    }

    private final Products products;
    private final UsTickers tickers;
    private final Executor worker;
    private final Clock clock;
    private final Map<String, Resolved> known = new HashMap<>();
    private final Set<String> pending = new LinkedHashSet<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    ProductLinks(Products products, UsTickers tickers, Executor worker, Clock clock) {
        this.products = products;
        this.tickers = tickers;
        this.worker = worker;
        this.clock = clock;
        tickers.onReady(this::tell);
    }

    static boolean product(Instrument instrument) {
        return SecurityForm.of(instrument) == SecurityForm.DERIVATIVE || DERIVED.contains(instrument.type().strip().toLowerCase(Locale.ROOT));
    }

    @Override public Link of(Instrument instrument) {
        if (instrument == null) return new Link(Set.of(), null, false, true);
        if (!product(instrument)) return share(instrument);
        if (instrument.id().isBlank() && instrument.isin().isBlank() && instrument.wkn().isBlank()) return new Link(Set.of(), null, true, true);
        return resolved(InstrumentRef.of(instrument)).link();
    }

    private Link share(Instrument instrument) {
        Set<String> keys = new LinkedHashSet<>(InstrumentLinks.keys(instrument));
        Optional<Set<String>> found = tickers.of(instrument);
        found.ifPresent(keys::addAll);
        return new Link(keys, null, false, found.isPresent());
    }

    /** What is known now about a position or product; asks for the rest on the worker. */
    Resolved resolved(InstrumentRef product) {
        String id = product.key();
        Resolved answer;
        boolean ask;
        synchronized (this) {
            answer = known.get(id);
            ask = (answer == null || !answer.link().settled() && !clock.instant().isBefore(answer.at().plus(RETRY))) && pending.add(id);
        }
        if (ask) {
            try {
                worker.execute(() -> resolve(product));
            } catch (RuntimeException rejected) {
                synchronized (this) {
                    pending.remove(id);
                }
            }
            // A worker that runs at once has the answer by now.
            synchronized (this) {
                answer = known.get(id);
            }
        }
        return answer != null ? withTickers(answer) : new Resolved(new Link(own(product), null, true, false), List.of(), Instant.EPOCH);
    }

    private Resolved withTickers(Resolved answer) {
        if (answer.underlyings().isEmpty()) return answer;
        Set<String> keys = new LinkedHashSet<>(answer.link().keys());
        boolean settled = answer.link().settled();
        for (Instrument underlying : answer.underlyings()) {
            Optional<Set<String>> found = tickers.of(underlying);
            found.ifPresent(keys::addAll);
            settled &= found.isPresent();
        }
        return new Resolved(new Link(keys, answer.link().expiry(), answer.link().product(), settled), answer.underlyings(), answer.at());
    }

    private static Set<String> own(InstrumentRef product) {
        Set<String> keys = new LinkedHashSet<>();
        add(keys, product.isin());
        add(keys, product.instrumentId());
        return keys;
    }

    private void resolve(InstrumentRef product) {
        Set<String> keys = own(product);
        List<Instrument> underlyings = new ArrayList<>();
        LocalDate end = null;
        boolean settled = false, derived = true;
        try {
            UnderlyingLink link = products.underlying(product);
            if (link != null) {
                for (UnderlyingLink.Candidate candidate : link.candidates()) {
                    InstrumentRef underlying = candidate.instrument();
                    String value = candidate.id() == null ? "" : candidate.id().value();
                    int colon = value.indexOf(':');
                    add(keys, colon < 0 ? value : value.substring(colon + 1));
                    if (underlying == null) continue;
                    add(keys, underlying.isin());
                    add(keys, underlying.instrumentId());
                    // A share in the depot is its own underlying.
                    if (underlying.sameInstrument(product)) derived = false;
                    underlyings.add(new Instrument(underlying.instrumentId(), underlying.name(), "", "", underlying.isin(), underlying.wkn(), null, List.of()));
                }
            }
            if (derived) end = products.end(product);
            // Settled last: when the end cannot be read, the product is asked again after the pause, too.
            settled = link != null && link.resolution() != UnderlyingLink.Resolution.UNKNOWN;
        } catch (RuntimeException failure) {
            // Asked again after the pause; until then the product counts with what was found so far.
        }
        Resolved fresh = new Resolved(new Link(keys, end, derived, settled), List.copyOf(underlyings), clock.instant());
        boolean news;
        synchronized (this) {
            Resolved before = known.put(product.key(), fresh);
            pending.remove(product.key());
            news = before == null ? settled || end != null : !before.link().equals(fresh.link());
        }
        if (news) tell();
    }

    private void tell() {
        for (Runnable listener : listeners) listener.run();
    }

    private static void add(Set<String> keys, String text) {
        if (text != null && !text.isBlank()) keys.add(text.strip().toUpperCase(Locale.ROOT));
    }

    @Override public AutoCloseable onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }
}
