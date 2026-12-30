package com.aresstack.aitrader.application.depot;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/** How the money in a depot is spread. A warrant counts for the share behind it, with what it is worth itself. */
public final class DepotSplit {
    public enum Aspect {
        BEHIND("Basiswert", DepotPart::behind), KIND("Art", DepotPart::kind), INDUSTRY("Branche", part -> part.index() ? "Ganze Märkte" : part.industry()),
        CURRENCY("Währung", DepotPart::currency);

        private final String label;
        private final Function<DepotPart, String> name;

        Aspect(String label, Function<DepotPart, String> name) {
            this.label = label;
            this.name = name;
        }

        public String label() {
            return label;
        }
    }

    /**
     * @param share  percent of everything in the depot whose value is known, cash not counted
     * @param gained what the day brought; null when no holding of the group tells
     * @param profit since the purchase; null when one of them does not know it
     */
    public record Group(String name, int holdings, double value, double share, Double gained, Double profit) {
    }

    private DepotSplit() {
    }

    /** The largest first; what is not known at the end. */
    public static List<Group> by(Aspect aspect, List<DepotPart> parts) {
        double all = total(parts);
        Map<String, List<DepotPart>> groups = new LinkedHashMap<>();
        for (DepotPart part : parts) {
            String name = aspect.name.apply(part);
            String key = aspect == Aspect.BEHIND ? part.behindKey() : name;
            groups.computeIfAbsent(key == null ? "" : key, unused -> new ArrayList<>()).add(part);
        }
        List<Group> result = new ArrayList<>();
        groups.forEach((key, held) -> {
            String name = aspect.name.apply(held.getFirst());
            double value = total(held);
            Double gained = held.stream().map(DepotPart::gained).filter(Objects::nonNull).reduce(Double::sum).orElse(null);
            Double profit = held.stream().anyMatch(part -> part.profit() == null) ? null : held.stream().mapToDouble(DepotPart::profit).sum();
            result.add(new Group(name == null || name.isBlank() ? "Nicht bekannt" : name, held.size(), value, all == 0 ? 0 : value / all * 100, gained, profit));
        });
        result.sort(Comparator.comparing((Group group) -> group.name().equals("Nicht bekannt")).thenComparing(Comparator.comparingDouble(Group::value).reversed()));
        return result;
    }

    static double total(List<DepotPart> parts) {
        return parts.stream().filter(part -> part.value() != null).mapToDouble(DepotPart::value).sum();
    }
}
