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
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.Function;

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
     * @param name name of the underlying as the source writes it; empty when unknown
     */
    record Resolved(Link link, String name, Instant at) {
    }

    private final Products products;
    private final Function<Instrument, Set<String>> tickers;
    private final Executor worker;
    private final Clock clock;
    private final Map<String, Resolved> known = new HashMap<>();
    private final Set<String> pending = new LinkedHashSet<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    /** @param tickers US tickers known for a security, without asking anybody outside; may be empty */
    ProductLinks(Products products, Function<Instrument, Set<String>> tickers, Executor worker, Clock clock) {
        this.products = products;
        this.tickers = tickers;
        this.worker = worker;
        this.clock = clock;
    }

    static boolean product(Instrument instrument) {
        return SecurityForm.of(instrument) == SecurityForm.DERIVATIVE || DERIVED.contains(instrument.type().strip().toLowerCase(Locale.ROOT));
    }

    @Override public Link of(Instrument instrument) {
        if (instrument == null) return new Link(Set.of(), null, false, true);
        if (!product(instrument)) return new Link(share(instrument), null, false, true);
        if (instrument.id().isBlank() && instrument.isin().isBlank() && instrument.wkn().isBlank()) return new Link(Set.of(), null, true, true);
        return resolved(InstrumentRef.of(instrument)).link();
    }

    private Set<String> share(Instrument instrument) {
        Set<String> keys = new LinkedHashSet<>(InstrumentLinks.keys(instrument));
        keys.addAll(tickers(instrument));
        return keys;
    }

    private Set<String> tickers(Instrument instrument) {
        try {
            return tickers.apply(instrument);
        } catch (RuntimeException unavailable) {
            return Set.of();
        }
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
        }
        return answer != null ? answer : new Resolved(new Link(own(product), null, true, false), "", Instant.EPOCH);
    }

    private static Set<String> own(InstrumentRef product) {
        Set<String> keys = new LinkedHashSet<>();
        add(keys, product.isin());
        add(keys, product.instrumentId());
        return keys;
    }

    private void resolve(InstrumentRef product) {
        Set<String> keys = own(product);
        LocalDate end = null;
        String name = "";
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
                    if (name.isEmpty()) name = underlying.name();
                    // A share in the depot is its own underlying.
                    if (underlying.sameInstrument(product)) derived = false;
                    keys.addAll(tickers(new Instrument(underlying.instrumentId(), underlying.name(), "", "", underlying.isin(), underlying.wkn(), null, List.of())));
                }
                settled = link.resolution() != UnderlyingLink.Resolution.UNKNOWN;
            }
            if (derived) end = products.end(product);
        } catch (RuntimeException failure) {
            // Asked again after the pause; the position keeps counting by its own identifier.
        }
        Resolved fresh = new Resolved(new Link(keys, end, derived, settled), name, clock.instant());
        boolean news;
        synchronized (this) {
            Resolved before = known.put(product.key(), fresh);
            pending.remove(product.key());
            news = before == null ? settled || end != null : !before.link().equals(fresh.link());
        }
        if (news) for (Runnable listener : listeners) listener.run();
    }

    private static void add(Set<String> keys, String text) {
        if (text != null && !text.isBlank()) keys.add(text.strip().toUpperCase(Locale.ROOT));
    }

    @Override public AutoCloseable onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }
}
