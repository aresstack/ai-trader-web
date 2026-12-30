package com.aresstack.aitrader.application.research.etf;

import com.aresstack.aitrader.domain.research.etf.EtfFund;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * The largest companies in the indexes that exchange-traded funds follow, so that two funds can be laid side by side by what is
 * inside. A fund that follows an index holds its companies with the same weights, apart from hundredths.
 */
public final class EtfPositions {
    /** @param weight share of the index in percent */
    public record Position(String isin, String name, double weight) {
        public Position {
            Objects.requireNonNull(isin, "isin");
            Objects.requireNonNull(name, "name");
        }
    }

    /**
     * @param index   the index, as {@link EtfFund#index} writes it
     * @param asOf    the day of the weights
     * @param members how many companies are in the index; 0 when not known
     * @param largest the largest ones, by weight
     */
    public record Holdings(String index, LocalDate asOf, int members, List<Position> largest) {
        public Holdings {
            Objects.requireNonNull(index, "index");
            Objects.requireNonNull(asOf, "asOf");
            largest = List.copyOf(largest);
        }

        /** What the listed positions make up together, in percent. */
        public double share() {
            return largest.stream().mapToDouble(Position::weight).sum();
        }
    }

    private static final String RESOURCE = "index-positions.tsv";

    private final Map<String, Holdings> indexes = new HashMap<>();

    /** The indexes shipped with the application. */
    public EtfPositions() {
        this(Shipped.INDEXES);
    }

    /** @param indexes these and no others, e.g. the invented ones of the demo mode */
    public EtfPositions(Collection<Holdings> indexes) {
        for (Holdings holdings : indexes) this.indexes.put(key(holdings.index()), holdings);
    }

    /** What is inside the fund; empty when nobody has told the application. */
    public Optional<Holdings> of(EtfFund fund) {
        return fund.index().isEmpty() ? Optional.empty() : Optional.ofNullable(indexes.get(key(fund.index())));
    }

    public List<Holdings> all() {
        return List.copyOf(indexes.values());
    }

    private static String key(String index) {
        return index.strip().toLowerCase(Locale.ROOT);
    }

    private static final class Shipped {
        static final List<Holdings> INDEXES = read();

        private static List<Holdings> read() {
            List<Holdings> all = new ArrayList<>();
            String[] index = null;
            List<Position> largest = new ArrayList<>();
            for (String[] row : ShippedTable.rows(RESOURCE)) {
                if (row[0].equals("index")) {
                    if (index != null) all.add(holdings(index, largest));
                    index = row;
                    largest.clear();
                } else {
                    largest.add(new Position(row[0], row[2], Double.parseDouble(row[1])));
                }
            }
            if (index != null) all.add(holdings(index, largest));
            return List.copyOf(all);
        }

        private static Holdings holdings(String[] index, List<Position> largest) {
            return new Holdings(index[1], LocalDate.parse(index[2]), index[3].isEmpty() ? 0 : Integer.parseInt(index[3]), largest);
        }
    }
}
