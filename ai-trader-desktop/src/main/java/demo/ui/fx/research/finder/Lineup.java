package demo.ui.fx.research.finder;

import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which products of a share stand beside each other, in which order and colour: what the user has chosen, what he looks
 * at in the search windows, and suggestions as long as that leaves him no choice.
 */
final class Lineup {
    static final int MOST = Compared.SLOTS;
    /** Suggestions fill up to so many: enough for a choice, few enough to grasp. */
    static final int FILLED = 3;

    /** How a product came here. */
    enum Why {
        /** The user holds it and looks for another one instead. */
        REPLACED,
        /** He keeps it in the picture of the share. */
        HELD,
        /** The window was opened with it. */
        OPENED,
        /** He looks at it in one of the search windows. */
        LOOKED,
        /** Nobody asked for it, it only fits what he expects. */
        SUGGESTED;

        private boolean chosen() {
            return this == REPLACED || this == HELD || this == OPENED;
        }
    }

    /** @param slot number of its colour, see {@link Compared}; negative while it has none */
    record Place(DerivativeTerms terms, int slot, Why why) {
        String key() {
            return terms.product().key();
        }

        private Place in(int colour) {
            return new Place(terms, colour, why);
        }

        private boolean same(Place other) {
            return terms.product().sameInstrument(other.terms().product());
        }
    }

    private Lineup() {
    }

    /**
     * @param own         what is there because of the user, the most important first; the colour of what he keeps is fixed
     * @param suggestions what may fill up, the best first; empty when nothing is to come by itself
     * @param away        products the user does not want to see here, by their keys
     * @param before      what stood here until now with its colour, in that order: whatever is still there keeps both
     */
    static List<Place> of(List<Place> own, List<DerivativeTerms> suggestions, Set<String> away, Map<String, Integer> before) {
        List<Place> places = new ArrayList<>();
        for (Place each : own) if (places.size() < MOST && (each.why() == Why.HELD || !away.contains(each.key())) && places.stream().noneMatch(each::same)) places.add(each);
        // Whoever has chosen two has something to compare.
        if (places.stream().filter(each -> each.why().chosen()).count() < 2) {
            List<String> known = List.copyOf(before.keySet());
            suggestions.stream().map(terms -> new Place(terms, -1, Why.SUGGESTED)).filter(each -> !away.contains(each.key()))
                    .sorted(Comparator.comparingInt(each -> known.contains(each.key()) ? known.indexOf(each.key()) : known.size()))
                    .forEach(each -> {
                        if (places.size() < FILLED && places.stream().noneMatch(each::same)) places.add(each);
                    });
        }
        return coloured(inOrder(places, List.copyOf(before.keySet())), before);
    }

    /** What the user wants to give up stands first; the rest stays where it is, and what is new joins at the end. */
    private static List<Place> inOrder(List<Place> places, List<String> before) {
        List<Place> ordered = new ArrayList<>(places.stream().filter(each -> each.why() == Why.REPLACED).toList());
        for (String key : before) places.stream().filter(each -> each.key().equals(key) && !ordered.contains(each)).forEach(ordered::add);
        places.stream().filter(each -> !ordered.contains(each)).toList().forEach(ordered::add);
        return ordered;
    }

    private static List<Place> coloured(List<Place> places, Map<String, Integer> before) {
        Place[] coloured = new Place[places.size()];
        Set<Integer> taken = new HashSet<>();
        // What is kept has the colour it has in the other windows; then comes what is looked at there, then what had one here.
        for (int round = 0; round < 4; round++) {
            for (int i = 0; i < coloured.length; i++) {
                if (coloured[i] != null) continue;
                Place each = places.get(i);
                int wanted = switch (round) {
                    case 0 -> each.why() == Why.HELD ? each.slot() : -1;
                    case 1 -> each.slot();
                    case 2 -> before.getOrDefault(each.key(), -1);
                    default -> free(taken);
                };
                if (wanted >= 0 && taken.add(wanted)) coloured[i] = each.in(wanted);
            }
        }
        return List.of(coloured);
    }

    /** The first colour nothing has. */
    static int free(Collection<Integer> taken) {
        int slot = 0;
        while (taken.contains(slot)) slot++;
        return slot;
    }
}
