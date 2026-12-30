package com.aresstack.aitrader.application.research.sectors;

import com.aresstack.aitrader.domain.research.sectors.Sector;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Which sector and industry a share belongs to: the application's own classification, shipped for every member of the
 * markets it offers, so sectors and market map are complete before any provider has been asked. A share that is not in
 * it can be added at runtime, e.g. the invented companies of the demo mode.
 */
public final class StockSectors {
    /**
     * @param symbol   the ticker symbol at its home exchange; empty when the classification names none
     * @param industry the part of the sector the company works in, e.g. "Halbleiter"
     */
    public record Classified(String isin, String symbol, Sector sector, String industry) {
        public Classified {
            Objects.requireNonNull(isin, "isin");
            Objects.requireNonNull(sector, "sector");
            symbol = symbol == null ? "" : symbol.strip();
            industry = industry == null || industry.isBlank() ? sector.label() : industry.strip();
        }
    }

    private static final String RESOURCE = "stock-sectors.tsv";

    private final Map<String, Classified> added = new ConcurrentHashMap<>();

    /** Shares the shipped classification does not know; known ones stay as shipped. */
    public void add(Collection<Classified> shares) {
        for (Classified share : shares) added.put(key(share.isin()), share);
    }

    public Optional<Classified> find(String isin) {
        if (isin == null) return Optional.empty();
        Classified shipped = Shipped.BY_ISIN.get(key(isin));
        return Optional.ofNullable(shipped != null ? shipped : added.get(key(isin)));
    }

    /** Every share of the shipped classification. */
    public static List<Classified> shipped() {
        return List.copyOf(Shipped.BY_ISIN.values());
    }

    private static String key(String isin) {
        return isin.strip().toUpperCase(Locale.ROOT);
    }

    private static final class Shipped {
        static final Map<String, Classified> BY_ISIN = read();

        private static Map<String, Classified> read() {
            Map<String, Classified> result = new HashMap<>();
            try (InputStream stream = StockSectors.class.getResourceAsStream(RESOURCE)) {
                if (stream == null) throw new IllegalStateException(RESOURCE + " fehlt im Programm.");
                BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
                for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                    if (line.isBlank() || line.startsWith("#")) continue;
                    String[] row = line.split("\t", -1);
                    Sector sector = Sector.of(row[2]).orElseThrow(() -> new IllegalStateException(RESOURCE + ": Branche " + row[2]));
                    result.put(key(row[0]), new Classified(row[0], row[1], sector, row[3]));
                }
            } catch (IOException unreadable) {
                throw new IllegalStateException(RESOURCE + " ist nicht lesbar.", unreadable);
            }
            return Map.copyOf(result);
        }
    }
}
