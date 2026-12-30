package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.application.InstrumentMasterData;
import com.aresstack.aitrader.application.trading.data.SheetUnderlyings;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.product.ProductKinds;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.data.ProductSheet;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds out what moves one security: from the broker's master data, the provider's product page and the resolver
 * both feed. Blocks, for seconds when a page has to be read; {@link ProductDirectory} calls it in the background.
 */
public final class ProductLookup {
    private static final Pattern DATE = Pattern.compile("(\\d{1,2})\\.(\\d{1,2})\\.(\\d{4}|\\d{2})");

    private final TradingData data;
    private final DerivativeAnalysis derivatives;
    private final ListingPreference venues;
    private final UnaryOperator<Instrument> master;
    private final Predicate<String> companies;

    /** Without a list of companies: whether something is a share is up to the broker and the product page. */
    public ProductLookup(TradingData data, DerivativeAnalysis derivatives, ListingPreference venues, UnaryOperator<Instrument> master) {
        this(data, derivatives, venues, master, isin -> false);
    }

    /**
     * @param venues    chooses between the venues of an underlying that trade in the currency of the strike
     * @param master    fills in what is missing of an underlying, as for every security the user chooses, see
     *                  {@link InstrumentMasterData#complete}: ratings and company figures are found by its ISIN
     * @param companies whether an ISIN is that of a company the program knows without asking anybody
     */
    public ProductLookup(TradingData data, DerivativeAnalysis derivatives, ListingPreference venues, UnaryOperator<Instrument> master, Predicate<String> companies) {
        this.data = Objects.requireNonNull(data, "data");
        this.derivatives = Objects.requireNonNull(derivatives, "derivatives");
        this.venues = Objects.requireNonNull(venues, "venues");
        this.master = Objects.requireNonNull(master, "master");
        this.companies = Objects.requireNonNull(companies, "companies");
    }

    /**
     * What can be found out now. An underlying that is known already stays; only its venue and the terms are read
     * again, and what cannot be read keeps its old value.
     */
    public ProductLink look(ProductLink before) {
        Optional<Instrument> details = data.instrument(reference(before.instrument()));
        Instrument instrument = details.map(found -> completed(found, before.instrument()))
                .orElseGet(() -> InstrumentMasterData.withIsinFromId(before.instrument()));
        // Whoever looks at a whole market asks about its shares, too: one the broker does not have must not cost a page again and again.
        if (!before.known() && (ProductKinds.itself(instrument) || companies.test(instrument.isin()))) return ProductLink.itself(instrument);

        InstrumentRef product = reference(instrument);
        ProductLink link = data.productSheet(product)
                .map(page -> before.withTerms(derivatives.terms(page), lastTradingDay(page), page.collectedAt())).orElse(before).with(instrument);
        if (link.known()) return linked(link, link.subject());

        UnderlyingLink answer = data.underlying(product);
        List<Instrument> possible = answer.candidates().stream().map(candidate -> ProductLinks.instrument(candidate.instrument())).toList();
        return switch (answer.resolution()) {
            case UNIQUE -> linked(link, possible.get(0));
            case AMBIGUOUS -> link.between(possible);
            // The broker knows the security, and neither it nor a product page calls it a product: it stands for itself.
            case UNKNOWN -> details.isPresent() && !ProductKinds.derived(instrument) && link.type() == ProductType.UNKNOWN
                    ? ProductLink.itself(instrument) : link.unanswered();
        };
    }

    private ProductLink linked(ProductLink link, Instrument subject) {
        Instrument underlying = master.apply(data.instrument(reference(subject)).map(found -> completed(found, subject)).orElse(subject));
        ProductLink linked = link.to(underlying, venue(underlying, link).or(link::listing));
        return linked.terms().map(terms -> linked.withTerms(terms.withUnderlying(SheetUnderlyings.idOf(reference(underlying))),
                linked.lastTradingDay(), linked.asOf().orElse(null))).orElse(linked);
    }

    /** Strike and barrier are only worth comparing with a price in their own currency. */
    private Optional<Listing> venue(Instrument underlying, ProductLink link) {
        List<Listing> all = data.listings(reference(underlying));
        String currency = link.terms().map(DerivativeTerms::underlyingCurrency).orElse("");
        List<Listing> comparable = all.stream().filter(listing -> listing.currency().equalsIgnoreCase(currency)).toList();
        return venues.choose(underlying, comparable.isEmpty() ? all : comparable);
    }

    /** What the broker says about the security, completed by what only the asker knew. */
    private static Instrument completed(Instrument found, Instrument asked) {
        Instrument asker = new Instrument(found.id(), asked.name(), asked.venue(), asked.currency(), asked.isin(), asked.wkn(),
                asked.priceFactor(), asked.exchangeIds(), asked.symbol(), asked.type(), asked.issuer());
        return InstrumentMasterData.withIsinFromId(InstrumentMasterData.merge(found, asker));
    }

    /** A security known by its WKN alone carries that WKN as id; the broker must not be asked for it as an id. */
    private static InstrumentRef reference(Instrument instrument) {
        String id = instrument.id().equalsIgnoreCase(instrument.wkn()) ? "" : instrument.id();
        return new InstrumentRef(id, instrument.wkn(), instrument.isin(), instrument.name());
    }

    /** The terms carry the maturity; trading often ends days before it. */
    private static Optional<LocalDate> lastTradingDay(ProductSheet sheet) {
        for (Map.Entry<String, String> field : sheet.fields().entrySet()) {
            if (!field.getKey().toLowerCase(Locale.ROOT).startsWith("letzter handelstag")) continue;
            Matcher date = DATE.matcher(field.getValue());
            if (!date.find()) return Optional.empty();
            int year = Integer.parseInt(date.group(3));
            try {
                return Optional.of(LocalDate.of(year < 100 ? 2000 + year : year, Integer.parseInt(date.group(2)), Integer.parseInt(date.group(1))));
            } catch (DateTimeException impossible) {
                return Optional.empty();
            }
        }
        return Optional.empty();
    }
}
