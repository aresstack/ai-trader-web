package com.aresstack.aitrader.application.trading.data;

import com.aresstack.aitrader.application.InstrumentMasterData;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Isin;
import com.aresstack.aitrader.domain.product.ProductKinds;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.UnderlyingId;
import com.aresstack.aitrader.domain.trading.data.ProductSheet;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Resolves an underlying from the broker's master data and the provider's product page.
 *
 * <ol>
 * <li>A share, index, fund or bond is its own underlying.</li>
 * <li>A product page that names the underlying's ISIN or WKN resolves through the broker search;
 * exactly one hit is unique. An ISIN names the underlying even when the broker does not have it.</li>
 * <li>A product page that names the underlying only by name is searched by that name among
 * instruments that can be an underlying. One hit with exactly that name is unique; several
 * hits are reported as ambiguous with their candidates; none is unknown.</li>
 * </ol>
 *
 * The id of an underlying is its ISIN where known ({@code ISIN:…}), else its WKN, else the
 * broker's instrument id, so two products on the same underlying add up under one id.
 */
public final class SheetUnderlyings implements UnderlyingResolver {
    private static final int MAX_CANDIDATES = 10;

    private final InstrumentSearchPort search;
    private final String source;

    public SheetUnderlyings(InstrumentSearchPort search, String source) {
        this.search = search;
        this.source = source == null ? "" : source;
    }

    /** The stable id of an instrument used as underlying. */
    public static UnderlyingId idOf(InstrumentRef underlying) {
        if (!underlying.isin().isEmpty()) return new UnderlyingId("ISIN:" + underlying.isin());
        if (!underlying.wkn().isEmpty()) return new UnderlyingId("WKN:" + underlying.wkn());
        return new UnderlyingId("ID:" + underlying.instrumentId());
    }

    @Override public UnderlyingLink resolve(InstrumentRef product, Optional<Instrument> instrument, Optional<ProductSheet> sheet) {
        if (instrument.isPresent() && ProductKinds.itself(instrument.get())) {
            InstrumentRef self = reference(instrument.get());
            return UnderlyingLink.unique(product, idOf(self), self, source + " (Stammdaten)");
        }
        if (sheet.isEmpty()) return UnderlyingLink.unknown(product, source);
        String origin = sheet.get().source();
        String identifier = first(sheet.get(), true);
        if (!identifier.isEmpty()) {
            List<InstrumentRef> hits = candidates(identifier, null);
            hits.removeIf(hit -> !identifier.equalsIgnoreCase(hit.isin()) && !identifier.equalsIgnoreCase(hit.wkn()));
            if (hits.size() == 1) return UnderlyingLink.unique(product, idOf(hits.get(0)), hits.get(0), origin);
            if (hits.size() > 1) return ambiguous(product, hits, origin);
            if (Isin.valid(identifier)) {
                InstrumentRef named = byIsin(identifier, first(sheet.get(), false));
                return UnderlyingLink.unique(product, idOf(named), named, origin);
            }
        }
        String name = first(sheet.get(), false);
        if (name.isEmpty()) return UnderlyingLink.unknown(product, origin);
        List<InstrumentRef> hits = candidates(name, product);
        List<InstrumentRef> exact = hits.stream().filter(hit -> normal(hit.name()).equals(normal(name))).toList();
        if (exact.size() == 1) return UnderlyingLink.unique(product, idOf(exact.get(0)), exact.get(0), origin);
        if (hits.isEmpty()) return UnderlyingLink.unknown(product, origin);
        return ambiguous(product, hits, origin);
    }

    private static UnderlyingLink ambiguous(InstrumentRef product, List<InstrumentRef> hits, String origin) {
        List<UnderlyingLink.Candidate> candidates = hits.stream().limit(MAX_CANDIDATES)
                .map(hit -> new UnderlyingLink.Candidate(idOf(hit), hit)).toList();
        return new UnderlyingLink(product, UnderlyingLink.Resolution.AMBIGUOUS, Optional.empty(), candidates, origin);
    }

    /** Instruments that can be an underlying for a search text, each once. */
    private List<InstrumentRef> candidates(String text, InstrumentRef exclude) {
        Map<String, InstrumentRef> hits = new LinkedHashMap<>();
        List<Instrument> found;
        try {
            found = search.search(text);
        } catch (RuntimeException failure) {
            found = List.of();
        }
        for (Instrument instrument : found) {
            if (ProductKinds.derived(instrument)) continue;
            InstrumentRef reference = reference(instrument);
            if (exclude != null && reference.sameInstrument(exclude)) continue;
            hits.putIfAbsent(reference.key(), reference);
        }
        return new ArrayList<>(hits.values());
    }

    /** The broker files a security under its ISIN, also when its search does not find it by that. */
    private InstrumentRef byIsin(String isin, String name) {
        try {
            Optional<Instrument> filed = search.resolve(isin);
            if (filed.isPresent()) return reference(filed.get());
        } catch (RuntimeException unavailable) {
            // The ISIN stands on its own.
        }
        return new InstrumentRef("", "", isin, name);
    }

    private static InstrumentRef reference(Instrument instrument) {
        return InstrumentRef.of(InstrumentMasterData.withIsinFromId(instrument));
    }

    /** The underlying's identifier or name as the page states it; labels are matched tolerantly. */
    private static String first(ProductSheet sheet, boolean identifier) {
        String fallback = "";
        for (Map.Entry<String, String> field : sheet.fields().entrySet()) {
            String label = field.getKey().toLowerCase(Locale.ROOT);
            String value = field.getValue().strip();
            if (!label.contains("basiswert") || value.isEmpty() || value.equals("--")) continue;
            boolean names = label.contains("isin") || label.contains("wkn");
            if (identifier && names) return value;
            if (!identifier && !names) {
                if (label.equals("basiswert")) return value;
                if (fallback.isEmpty() && !label.contains("kurs") && !label.contains("abstand") && !label.contains("typ")
                        && !label.contains("währung")) fallback = value;
            }
        }
        return fallback;
    }

    private static String normal(String name) {
        return name == null ? "" : name.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{Nd}]", "");
    }
}
