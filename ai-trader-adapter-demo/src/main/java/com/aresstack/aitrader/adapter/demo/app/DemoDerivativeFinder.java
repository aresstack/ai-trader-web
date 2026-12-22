package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.port.DerivativeFinderPort;
import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.finder.FinderField;
import com.aresstack.aitrader.domain.finder.FinderForm;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.finder.FinderOption;
import com.aresstack.aitrader.domain.finder.FinderQuery;
import com.aresstack.aitrader.domain.finder.FinderResultPage;
import com.aresstack.aitrader.domain.Instrument;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * The derivative finders on the demo products. The form is small on purpose (underlying and
 * issuer); the hits are the products of the demo market with the fields of their demo product
 * sheet and the current demo quote, so a hit can be taken into the comparison and the trade plan.
 */
public final class DemoDerivativeFinder implements DerivativeFinderPort {
    static final String SOURCE = "Demo-Daten";
    private static final List<String> COLUMNS = List.of("WKN", "Name", "Typ", "Basiswert", "Basispreis", "Cap", "Fälligkeit", "Geld",
            "Brief", "Emittent");
    private static final List<Instrument> WARRANTS = List.of(DemoMarket.TURBO);
    private static final List<Instrument> CERTIFICATES = List.of(DemoMarket.PRODUCT, DemoMarket.SECOND_PRODUCT, DemoMarket.USD_PRODUCT,
            DemoMarket.TWIN_PRODUCT);

    private final Clock clock;
    private final Function<Instrument, Map<String, String>> sheet;
    private final Function<Instrument, String[]> bidAsk;

    /**
     * @param sheet  the fields of a product's sheet; empty when there is none
     * @param bidAsk bid and ask of a product as display text; null entries when unknown
     */
    public DemoDerivativeFinder(Clock clock, Function<Instrument, Map<String, String>> sheet, Function<Instrument, String[]> bidAsk) {
        this.clock = clock;
        this.sheet = sheet;
        this.bidAsk = bidAsk;
    }

    @Override public FinderForm form(FinderKind kind, String productType) {
        List<FinderOption> types = kind == FinderKind.WARRANTS
                ? List.of(new FinderOption("TURBO", "Turbos")) : List.of(new FinderOption("DISCOUNT", "Discount-Calls"));
        List<FinderField> fields = List.of(
                new FinderField("ID_NOTATION_UNDERLYING", "Basiswert", FinderField.Type.UNDERLYING, List.of(), "", "Basiswert", ""),
                new FinderField("ISSUER", "Emittent", FinderField.Type.TEXT, List.of(), "", "Produkt", ""));
        return new FinderForm(kind, types.getFirst().value(), types, fields, clock.instant(), SOURCE, "demo://finder/" + kind.name().toLowerCase(Locale.ROOT));
    }

    @Override public FinderResultPage search(FinderQuery query) {
        String underlying = query.values().getOrDefault("ID_NOTATION_UNDERLYING", "").strip();
        String issuer = query.values().getOrDefault("ISSUER", "").strip().toLowerCase(Locale.ROOT);
        List<DerivativeHit> hits = new ArrayList<>();
        for (Instrument product : query.kind() == FinderKind.WARRANTS ? WARRANTS : CERTIFICATES) {
            Map<String, String> fields = sheet.apply(product);
            if (!underlying.isEmpty() && !underlying.equals(fields.getOrDefault("WKN Basiswert", ""))) continue;
            if (!issuer.isEmpty() && !fields.getOrDefault("Emittent", "").toLowerCase(Locale.ROOT).contains(issuer)) continue;
            String[] quote = bidAsk.apply(product);
            Map<String, String> cells = new LinkedHashMap<>();
            cells.put("WKN", product.wkn());
            cells.put("Name", product.name());
            cells.put("Typ", fields.getOrDefault("Typ", ""));
            cells.put("Basiswert", fields.getOrDefault("Basiswert", ""));
            cells.put("Basispreis", fields.getOrDefault("Basispreis", ""));
            cells.put("Cap", fields.getOrDefault("Cap", ""));
            cells.put("Fälligkeit", fields.getOrDefault("Fälligkeit", fields.getOrDefault("Laufzeit", "")));
            cells.put("Geld", quote == null || quote[0] == null ? "" : quote[0]);
            cells.put("Brief", quote == null || quote[1] == null ? "" : quote[1]);
            cells.put("Emittent", fields.getOrDefault("Emittent", ""));
            hits.add(new DerivativeHit(product.wkn(), "", product.name(), "demo://produkt/" + product.id(), cells));
        }
        Map<String, String> sortKeys = new LinkedHashMap<>();
        for (String column : List.of("WKN", "Name", "Basispreis", "Geld")) sortKeys.put(column, column);
        // The finder window asks with "<key>:ASCENDING" or "<key>:DESCENDING".
        String sortColumn = query.sort().contains(":") ? query.sort().substring(0, query.sort().indexOf(':')) : query.sort();
        if (sortKeys.containsKey(sortColumn)) {
            Comparator<DerivativeHit> order = Comparator.comparing(hit -> hit.cell(sortColumn));
            hits.sort(query.sort().endsWith(":DESCENDING") ? order.reversed() : order);
        }
        String summary = hits.size() == 1 ? "1 Demo-Produkt" : hits.size() + " Demo-Produkte";
        return new FinderResultPage(query, COLUMNS, sortKeys, summary, hits, 1, 1, hits.size(), clock.instant(), SOURCE,
                "demo://finder/" + query.kind().name().toLowerCase(Locale.ROOT), null);
    }

    /** The demo shares that have products; the option value is the share's WKN. */
    @Override public List<FinderOption> underlyings(FinderKind kind, String text) {
        String term = text == null ? "" : text.strip().toLowerCase(Locale.ROOT);
        if (term.isEmpty()) return List.of();
        List<FinderOption> options = new ArrayList<>();
        for (DemoCompanies.Company company : DemoCompanies.all()) {
            Instrument share = company.instrument();
            String haystack = (share.name() + " " + share.wkn() + " " + share.isin() + " " + share.symbol() + " " + share.id()).toLowerCase(Locale.ROOT);
            if (haystack.contains(term)) options.add(new FinderOption(share.wkn(), share.name()));
        }
        return options;
    }
}
