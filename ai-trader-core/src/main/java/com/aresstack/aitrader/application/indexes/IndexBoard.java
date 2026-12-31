package com.aresstack.aitrader.application.indexes;

import com.aresstack.aitrader.application.MarketMap.IndexEntry;
import com.aresstack.aitrader.application.indexes.IndexGuide.About;
import com.aresstack.aitrader.application.indexes.IndexGuide.Heading;
import com.aresstack.aitrader.domain.MarketGeography;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * The indexes below headings, the way somebody looks for them: by country, the best known first, and those of a single line
 * of business apart from the others. By line of business alone they stand in the {@link BranchBoard}.
 */
public final class IndexBoard {
    /**
     * One index as it stands below its heading.
     *
     * @param name what it is called there
     * @param main shown at once; the others only on request
     */
    public record Item(IndexEntry entry, String name, boolean main) {
        public String isin() {
            return entry.index().isin();
        }
    }

    /** A heading with its indexes; the first of them are shown at once. */
    public record Shelf(String name, List<Item> items) {
        public Shelf {
            items = List.copyOf(items);
        }

        public List<Item> main() {
            return items.stream().filter(Item::main).toList();
        }

        /** Those that are shown on request only. */
        public List<Item> rest() {
            return items.stream().filter(item -> !item.main()).toList();
        }
    }

    /** One index with where it belongs. */
    private record Placed(String heading, int headingPlace, int place, Item item) {
    }

    private IndexBoard() {
    }

    /** Every index stands below one heading. */
    public static List<Shelf> of(List<IndexEntry> entries, IndexGuide guide) {
        List<Placed> placed = new ArrayList<>();
        for (int i = 0; i < entries.size(); i++) {
            IndexEntry entry = entries.get(i);
            About about = guide.about(entry.index().isin()).orElse(null);
            // Whatever nobody has written down comes after what is known, in the broker's order.
            int place = about == null ? guide.size() + i : about.place();
            placed.add(placed(entry, about, place, guide));
        }
        placed.sort(Comparator.comparingInt(Placed::headingPlace).thenComparingInt(Placed::place));
        Map<String, List<Item>> shelves = new LinkedHashMap<>();
        placed.forEach(one -> shelves.computeIfAbsent(one.heading(), name -> new ArrayList<>()).add(one.item()));
        List<Shelf> board = new ArrayList<>();
        shelves.forEach((name, items) -> board.add(new Shelf(name, allWhenFew(items))));
        return List.copyOf(board);
    }

    /** Nobody should have to ask for one or two more, or find a heading with nothing below it. */
    private static List<Item> allWhenFew(List<Item> items) {
        long main = items.stream().filter(Item::main).count();
        return main > 0 && items.size() - main > 2 ? items : items.stream().map(item -> new Item(item.entry(), item.name(), true)).toList();
    }

    private static Placed placed(IndexEntry entry, About about, int place, IndexGuide guide) {
        if (about != null) return new Placed(about.heading().label(), 2 * about.heading().ordinal(), place, new Item(entry, about.brief(), about.main()));
        String where = where(entry);
        String heading = entry.sectors().isEmpty() ? where : "Branchen " + where;
        // A country the guide has no heading for stands behind those it has, its lines of business behind those of the others.
        int known = Stream.of(Heading.values()).filter(one -> one.label().equals(heading)).map(Heading::ordinal).findFirst().orElse(Integer.MIN_VALUE);
        int headings = Heading.values().length, firstSectors = Heading.SECTOR_DE.ordinal();
        int position = known >= 0 ? 2 * known : 2 * (entry.sectors().isEmpty() ? firstSectors : headings) - 1;
        return new Placed(heading, position, place, new Item(entry, guide.name(entry.index()), true));
    }

    /** The country of an index as the headings name it, else its region. */
    private static String where(IndexEntry entry) {
        if (entry.countries().size() == 1 && Stream.of(Heading.values()).anyMatch(one -> one.label().equals(entry.countries().getFirst()))) return entry.countries().getFirst();
        String region = entry.regions().isEmpty() ? Heading.WORLD.label() : entry.regions().getFirst();
        return switch (region) {
            case MarketGeography.EASTERN_EUROPE -> Heading.EU.label();
            case MarketGeography.AMERICAS -> Heading.AMERICA.label();
            case MarketGeography.AFRICA_MIDDLE_EAST -> Heading.ASIA.label();
            case "Rohstoffe" -> Heading.WORLD.label();
            default -> region;
        };
    }
}
