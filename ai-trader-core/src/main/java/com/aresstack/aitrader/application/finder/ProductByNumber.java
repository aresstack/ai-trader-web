package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.application.DerivativeFinder;
import com.aresstack.aitrader.application.finder.FittingProducts.Numbered;
import com.aresstack.aitrader.application.finder.FittingProducts.Picked;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.finder.FinderForm;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.finder.FinderOption;
import com.aresstack.aitrader.domain.finder.FinderQuery;
import com.aresstack.aitrader.domain.finder.FinderResultPage;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.data.ProductSheet;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * One product by its WKN or ISIN. The provider's finders cannot be asked for a number, so the product's own page says what it
 * is, and the list is asked for exactly this strike and this last day. A product the list does not have is shown all the
 * same, from its own page, and is marked as missing there. Blocks.
 */
final class ProductByNumber {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    /** The list names the last day of trading, the page the day that counts for the payout, or the other way round. */
    private static final int DAYS_APART = 10;
    private static final int PAGES = 3;

    private final DerivativeFinder finder;
    private final TradingData data;
    private final DerivativeAnalysis derivatives;
    private final ProductQuotes quotes;
    private final Clock clock;

    ProductByNumber(DerivativeFinder finder, TradingData data, DerivativeAnalysis derivatives, ProductQuotes quotes, Clock clock) {
        this.finder = finder;
        this.data = data;
        this.derivatives = derivatives;
        this.quotes = quotes;
        this.clock = clock;
    }

    /** @param known what the number stands for as far as somebody knows it already */
    Numbered find(InstrumentRef known) {
        String number = known.wkn().isEmpty() ? known.isin() : known.wkn();
        InstrumentRef product = data.instrument(known).map(InstrumentRef::of).orElse(known);
        ProductSheet sheet = data.productSheet(product).orElse(null);
        DerivativeTerms terms = sheet == null ? null : derivatives.terms(sheet);
        ProductFamily family = terms == null ? null : ProductFamily.of(terms.type()).filter(each -> each != ProductFamily.SHARE).orElse(null);
        if (family == null) return Numbered.missing("Zu „" + number + "“ gibt es bei comdirect gerade keine Produktseite.");
        Instrument underlying = underlying(product).orElse(null);
        Optional<Listed> listed = Optional.empty();
        try {
            if (underlying != null) listed = listed(family, product, terms, underlying);
        } catch (RuntimeException unanswered) {
            // The product's own page is enough to show it.
        }
        return new Numbered(listed.map(Listed::hit).orElseGet(() -> row(product, terms, sheet)), family, underlying, listed.isPresent(), listed.map(Listed::source).orElse(sheet.source()), "");
    }

    private Optional<Instrument> underlying(InstrumentRef product) {
        UnderlyingLink link = data.underlying(product);
        if (link.resolution() != UnderlyingLink.Resolution.UNIQUE || link.candidates().isEmpty()) return Optional.empty();
        InstrumentRef found = link.candidates().getFirst().instrument();
        return Optional.of(data.instrument(found).orElseGet(() -> new Instrument(found.key(), found.label(), "", "", found.isin(), found.wkn(), null, List.of())));
    }

    private record Listed(DerivativeHit hit, String source) {
    }

    /** The provider's own row of it. */
    private Optional<Listed> listed(ProductFamily family, InstrumentRef product, DerivativeTerms terms, Instrument underlying) {
        FinderKind kind = family.finder().orElseThrow();
        FinderForm form = finder.form(kind, "");
        if (kind == FinderKind.CERTIFICATES) {
            Optional<FinderOption> type = family.providerType(form.productTypes());
            if (type.isEmpty()) return Optional.empty();
            form = finder.form(kind, type.get().value());
        }
        FinderOption name = finder.underlying(kind, underlying).orElse(null);
        FormFiller filler = new FormFiller(form);
        if (name == null || !filler.underlying(name)) return Optional.empty();
        if (family == ProductFamily.WARRANT || family == ProductFamily.DISCOUNT_WARRANT) filler.level("STRIKE_ABS", terms.strike());
        else if (family == ProductFamily.DISCOUNT) filler.level("CAP_ABS", terms.cap());
        LocalDate last = terms.valuationDate() == null ? terms.maturity() : terms.valuationDate();
        if (last != null) filler.maturity(LocalDate.now(clock), last.minusDays(DAYS_APART), last.plusDays(DAYS_APART));
        FinderQuery query = filler.query("");
        for (int number = 1; number <= PAGES; number++) {
            FinderResultPage page = finder.look(query.withPage(number));
            if (page.failed()) return Optional.empty();
            Optional<DerivativeHit> hit = page.hits().stream().filter(row -> !row.wkn().isBlank() && row.wkn().equalsIgnoreCase(product.wkn()) || !row.isin().isBlank() && row.isin().equalsIgnoreCase(product.isin())).findFirst();
            if (hit.isPresent()) return hit.map(row -> new Listed(row, page.source()));
            if (!page.hasNext()) break;
        }
        return Optional.empty();
    }

    /** What the list would say about it, with the names the provider gives his columns. */
    private DerivativeHit row(InstrumentRef product, DerivativeTerms terms, ProductSheet sheet) {
        Optional<Picked> price = quotes.now(Picked.of(terms));
        String levels = terms.underlyingCurrency().isBlank() ? "" : " " + terms.underlyingCurrency();
        LocalDate last = terms.maturity() == null ? terms.valuationDate() : terms.maturity();
        Map<String, String> cells = new LinkedHashMap<>();
        cells.put("WKN", product.wkn());
        cells.put("Typ", ProductFamily.of(terms.type()).filter(family -> family == ProductFamily.WARRANT).isPresent() ? terms.type().gainsWhenUnderlyingRises() ? "Call" : "Put" : terms.type().label());
        put(cells, "Basispreis", terms.strike(), levels);
        put(cells, "Cap", terms.cap(), levels);
        put(cells, "Knock Out", terms.barrier(), levels);
        cells.put("Fälligkeit", last == null ? "endlos" : DAY.format(last));
        cells.put("Geld", price.map(now -> number(now.bid())).orElse("--"));
        cells.put("Brief", price.map(now -> number(now.ask())).orElse("--"));
        cells.put("Emittent", terms.issuer());
        return new DerivativeHit(product.wkn(), product.isin(), product.name(), sheet.sourceUrl(), cells);
    }

    private static void put(Map<String, String> cells, String column, BigDecimal level, String unit) {
        if (level != null) cells.put(column, number(level) + unit);
    }

    private static String number(BigDecimal value) {
        BigDecimal plain = value.stripTrailingZeros();
        return String.format(Locale.GERMANY, "%,." + Math.max(2, plain.scale()) + "f", plain);
    }
}
