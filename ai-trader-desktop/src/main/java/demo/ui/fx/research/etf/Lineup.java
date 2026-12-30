package demo.ui.fx.research.etf;

import com.aresstack.aitrader.domain.research.etf.EtfFund;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which funds stand side by side: the one that is selected in the list, and those the user has ticked. As long as nothing is
 * ticked, the program suggests what to look at beside it, so that there is always something to compare. A fund gets the first
 * free colour when it joins and keeps it until it leaves, whatever happens to the others.
 */
final class Lineup {
    /** Four lines can still be told apart. */
    static final int MOST = 4, TICKED = MOST - 1;

    private final List<String> ticked = new ArrayList<>();
    private final Map<String, Integer> colours = new HashMap<>();
    private List<String> suggested = List.of();
    private String selected;

    /** The selected fund in front unless it is one of the others, whose order never changes. */
    List<String> funds() {
        List<String> funds = new ArrayList<>(ticked.isEmpty() ? suggested : ticked);
        if (selected != null && !funds.contains(selected)) funds.addFirst(selected);
        return funds;
    }

    String selected() {
        return selected;
    }

    List<String> ticked() {
        return List.copyOf(ticked);
    }

    boolean ticked(String isin) {
        return ticked.contains(isin);
    }

    /** Whether no other fund can be ticked. */
    boolean full() {
        return ticked.size() >= TICKED;
    }

    /** 0 to 3 for a fund that is compared; -1 for any other. */
    int colour(String isin) {
        return colours.getOrDefault(isin, -1);
    }

    /** @param isin null for none */
    void select(String isin) {
        selected = isin;
        dye();
    }

    /** @return false when there is no room for another one */
    boolean tick(String isin, boolean on) {
        if (on && !ticked.contains(isin)) {
            if (full()) return false;
            ticked.add(isin);
        } else if (!on) {
            ticked.remove(isin);
        }
        dye();
        return true;
    }

    /** These and no others are ticked from now on; what goes beyond the room for them is left out. */
    void tick(Collection<String> isins) {
        ticked.clear();
        isins.stream().distinct().limit(TICKED).forEach(ticked::add);
        dye();
    }

    /**
     * Another list, of which something is worth looking at as long as nothing is ticked. Fund and suggestions change together:
     * otherwise what is about to leave would still hold its colour.
     *
     * @param isin the fund selected in it; null for none
     */
    void show(List<EtfFund> list, String isin) {
        suggested = suggestion(list);
        selected = isin;
        dye();
    }

    /** Everything about it that can be seen. */
    record Look(List<String> funds, List<String> ticked, String selected, Map<String, Integer> colours) {
    }

    Look look() {
        return new Look(funds(), ticked(), selected, Map.copyOf(colours));
    }

    /**
     * The first fund of the list, and beside it the next ones on other indexes; where all follow the same one, those of other
     * companies. Funds that pay out are not mixed with funds that do not, because their prices say different things.
     */
    static List<String> suggestion(List<EtfFund> list) {
        if (list.isEmpty()) return List.of();
        EtfFund first = list.getFirst();
        List<EtfFund> alike = list.stream().filter(fund -> fund.distribution() == first.distribution()).toList();
        List<EtfFund> chosen = new ArrayList<>(List.of(first));
        for (EtfFund fund : alike) {
            if (chosen.size() < TICKED && chosen.stream().noneMatch(one -> one.index().equalsIgnoreCase(fund.index()))) chosen.add(fund);
        }
        for (EtfFund fund : alike) {
            if (chosen.size() < TICKED && chosen.stream().noneMatch(one -> one.company().equals(fund.company()))) chosen.add(fund);
        }
        return chosen.stream().map(EtfFund::isin).toList();
    }

    private void dye() {
        List<String> funds = funds();
        colours.keySet().retainAll(funds);
        Set<Integer> used = new HashSet<>(colours.values());
        for (String isin : funds) {
            if (colours.containsKey(isin)) continue;
            int colour = 0;
            while (used.contains(colour)) colour++;
            used.add(colour);
            colours.put(isin, colour);
        }
    }
}
