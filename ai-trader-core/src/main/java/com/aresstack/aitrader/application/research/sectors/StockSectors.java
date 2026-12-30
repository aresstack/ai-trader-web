package com.aresstack.aitrader.application.research.sectors;

import com.aresstack.aitrader.application.briefing.CompanyDirectory;
import com.aresstack.aitrader.domain.research.sectors.Sector;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Which sector and industry a share belongs to: the application's own classification, shipped for every member of the
 * markets it offers, so sectors and market map are complete before any provider has been asked. The industry is the one of
 * the {@link CompanyDirectory}, so a company has the same industry everywhere; a company only the directory knows gets the
 * sector most companies of its industry have. A share neither knows can be added at runtime, e.g. the invented companies
 * of the demo mode.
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
        Classified known = Shipped.BY_ISIN.get(key(isin));
        if (known == null) known = added.get(key(isin));
        return known != null ? Optional.of(known) : ofIndustry(key(isin), CompanyDirectory.bundled().industryOf(isin));
    }

    private static Optional<Classified> ofIndustry(String isin, String industry) {
        return Optional.ofNullable(Shipped.BY_INDUSTRY.get(industry)).map(sector -> new Classified(isin, "", sector, industry));
    }

    /** The sector most companies of an industry are in; empty for an industry the {@link CompanyDirectory} does not name. */
    public static Optional<Sector> sectorOf(String industry) {
        return Optional.ofNullable(industry == null ? null : Shipped.BY_INDUSTRY.get(industry.strip()));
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
        /** The sector most shares of an industry are in. */
        static final Map<String, Sector> BY_INDUSTRY = usual(BY_ISIN.values());

        private static Map<String, Sector> usual(Collection<Classified> shares) {
            Map<String, Map<Sector, Integer>> counts = new HashMap<>();
            for (Classified share : shares) {
                counts.computeIfAbsent(share.industry(), industry -> new EnumMap<>(Sector.class)).merge(share.sector(), 1, Integer::sum);
            }
            Map<String, Sector> result = new HashMap<>();
            // No member of the offered markets works in it, but companies the directory knows do.
            result.put("Bildung und Dienste für Privatkunden", Sector.DISCRETIONARY);
            counts.forEach((industry, sectors) -> result.put(industry,
                    Collections.max(sectors.entrySet(), Map.Entry.comparingByValue()).getKey()));
            return Map.copyOf(result);
        }

        private static Map<String, Classified> read() {
            Map<String, Classified> result = new HashMap<>();
            try (InputStream stream = StockSectors.class.getResourceAsStream(RESOURCE)) {
                if (stream == null) throw new IllegalStateException(RESOURCE + " fehlt im Programm.");
                BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
                for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                    if (line.isBlank() || line.startsWith("#")) continue;
                    String[] row = line.split("\t", -1);
                    Sector sector = Sector.of(row[2]).orElseThrow(() -> new IllegalStateException(RESOURCE + ": Branche " + row[2]));
                    String industry = CompanyDirectory.bundled().industryOf(row[0]);
                    if (industry.isEmpty() && row.length > 4) industry = row[4];
                    result.put(key(row[0]), new Classified(row[0], row[1], sector, industry));
                }
            } catch (IOException unreadable) {
                throw new IllegalStateException(RESOURCE + " ist nicht lesbar.", unreadable);
            }
            return Map.copyOf(result);
        }
    }
}
