package com.aresstack.aitrader.application.research.sectors;

import com.aresstack.aitrader.domain.research.sectors.Sector;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * For every sector the exchange-traded fund that holds its shares, for whoever wants the whole sector and not one company.
 * American sectors have funds on the S&amp;P 500, European ones on the large companies of Europe; there are none for a
 * single country as small as Germany.
 */
public final class SectorFunds {
    public enum Region {
        USA("USA"), EUROPE("Europa");

        private final String label;

        Region(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        /** Where shares quoted in this currency are at home. */
        public static Region of(String currency) {
            return "USD".equals(currency) ? USA : EUROPE;
        }

        private static Region named(String label) {
            for (Region region : values()) if (region.label.equals(label)) return region;
            throw new IllegalStateException(RESOURCE + ": Region " + label);
        }
    }

    public record Fund(Region region, Sector sector, String isin, String name) {
        public Fund {
            Objects.requireNonNull(region, "region");
            Objects.requireNonNull(sector, "sector");
            Objects.requireNonNull(isin, "isin");
            Objects.requireNonNull(name, "name");
        }
    }

    private static final String RESOURCE = "sector-funds.tsv";

    private final List<Fund> funds = new CopyOnWriteArrayList<>();

    /** The funds shipped with the application. */
    public SectorFunds() {
        funds.addAll(Shipped.FUNDS);
    }

    /** @param funds these and no others, e.g. the invented ones of the demo mode */
    public SectorFunds(Collection<Fund> funds) {
        this.funds.addAll(funds);
    }

    public Optional<Fund> find(Sector sector, Region region) {
        return funds.stream().filter(fund -> fund.sector() == sector && fund.region() == region).findFirst();
    }

    public List<Fund> all() {
        return List.copyOf(funds);
    }

    private static final class Shipped {
        static final List<Fund> FUNDS = read();

        private static List<Fund> read() {
            List<Fund> funds = new ArrayList<>();
            try (InputStream stream = SectorFunds.class.getResourceAsStream(RESOURCE)) {
                if (stream == null) throw new IllegalStateException(RESOURCE + " fehlt im Programm.");
                BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
                for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                    if (line.isBlank() || line.startsWith("#")) continue;
                    String[] row = line.split("\t", -1);
                    funds.add(new Fund(Region.named(row[0]), Sector.of(row[1]).orElseThrow(() -> new IllegalStateException(RESOURCE + ": Branche " + row[1])),
                            row[2], row[3]));
                }
            } catch (IOException unreadable) {
                throw new IllegalStateException(RESOURCE + " ist nicht lesbar.", unreadable);
            }
            return List.copyOf(funds);
        }
    }
}
