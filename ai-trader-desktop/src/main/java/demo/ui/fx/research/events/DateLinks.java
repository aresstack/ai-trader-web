package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.events.InstrumentLinks;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.InstrumentRef;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

/**
 * Whose dates concern a security: a share stands for its company, a warrant or certificate for the company behind
 * it, so a position in a product shows the share's report and the day the product itself ends. What moves a product
 * is known to {@link ProductLinks}; the US tickers are added here, because sources in New York write nothing else.
 *
 * <p>While several underlyings are possible all of them count: an event shown once too often costs a glance, one
 * left out can cost a position held through a report.
 */
final class DateLinks implements InstrumentLinks {
    private final Supplier<ProductLinks> source;
    private final UsTickers tickers;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private ProductLinks followed;

    /** @param source asked each time, because the service may be installed later; never null */
    DateLinks(Supplier<ProductLinks> source, UsTickers tickers) {
        this.source = source;
        this.tickers = tickers;
        tickers.onReady(this::tell);
    }

    private ProductLinks products() {
        ProductLinks products = source.get();
        boolean fresh;
        synchronized (this) {
            fresh = products != followed;
            followed = products;
        }
        if (fresh) products.onChange(link -> tell());
        return products;
    }

    /** What moves a position or product, as far as it is known now. */
    ProductLink product(InstrumentRef reference) {
        return products().find(reference);
    }

    @Override public Link of(Instrument instrument) {
        if (instrument == null) return new Link(Set.of(), null, false, true);
        if (instrument.id().isBlank() && instrument.isin().isBlank() && instrument.wkn().isBlank()) {
            return new Link(InstrumentLinks.keys(instrument), null, false, true);
        }
        return of(products().find(instrument));
    }

    Link of(ProductLink known) {
        Set<String> keys = new LinkedHashSet<>();
        // The product itself, too: whoever records a date for it means it.
        add(keys, known.instrument());
        List<Instrument> companies = known.known() ? List.of(known.subject()) : known.state() == ProductLink.State.AMBIGUOUS ? known.candidates()
                : known.product() ? List.of() : List.of(known.instrument());
        // What nobody could tell is asked again later, but no answer is on its way.
        boolean settled = known.state() != ProductLink.State.SEARCHING;
        for (Instrument company : companies) {
            add(keys, company);
            Optional<Set<String>> found = tickers.of(company);
            found.ifPresent(keys::addAll);
            settled &= found.isPresent();
        }
        return new Link(keys, known.lastDay().orElse(null), known.product(), settled);
    }

    /** The share itself or what a product is on; its ticker is the one of New York, never the letters a German exchange uses. */
    @Override public EventSubject company(Instrument instrument) {
        ProductLink known = products().find(instrument);
        Instrument company = known.known() ? known.subject() : known.instrument();
        String ticker = tickers.of(company).flatMap(found -> found.stream().sorted().findFirst()).orElse("");
        return EventSubject.company(ticker, company.isin(), company.name());
    }

    @Override public boolean reports(Instrument instrument) {
        ProductLink known = products().find(instrument);
        if (known.known()) return InstrumentLinks.share(known.subject());
        if (known.state() == ProductLink.State.AMBIGUOUS) return known.candidates().stream().anyMatch(InstrumentLinks::share);
        return known.product() || InstrumentLinks.share(known.instrument());
    }

    /** The broker's identifier of a security often is its ISIN; where the ISIN is missing it stands in for it. */
    private static void add(Set<String> keys, Instrument instrument) {
        keys.addAll(InstrumentLinks.keys(instrument));
        if (instrument.isin().isBlank() && !instrument.id().isBlank()) keys.add(instrument.id().strip().toUpperCase(Locale.ROOT));
    }

    private void tell() {
        for (Runnable listener : listeners) listener.run();
    }

    @Override public AutoCloseable onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }
}
