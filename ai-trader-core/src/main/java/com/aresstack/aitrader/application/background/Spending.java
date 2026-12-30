package com.aresstack.aitrader.application.background;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** What language models cost on one day, purpose by purpose. */
public record Spending(LocalDate day, List<Item> items) {
    /**
     * @param purpose    as the user reads it, e.g. "Tagesbericht"
     * @param byItself   the program asked by itself; false for what the user asked for, which no limit stops
     * @param calls      questions asked
     * @param dollars    US dollars
     * @param estimated  part of it is worked out from the length, because the service did not say what it charged
     */
    public record Item(String purpose, boolean byItself, int calls, double dollars, boolean estimated) {
        Item plus(double more, boolean guess) {
            return new Item(purpose, byItself, calls + 1, dollars + more, estimated || guess);
        }

        public double cents() {
            return dollars * 100;
        }
    }

    public Spending {
        items = List.copyOf(items);
    }

    public static Spending none(LocalDate day) {
        return new Spending(day, List.of());
    }

    Spending plus(String purpose, boolean byItself, double dollars, boolean estimated) {
        List<Item> all = new ArrayList<>(items);
        for (int index = 0; index < all.size(); index++) {
            Item item = all.get(index);
            if (item.byItself() == byItself && item.purpose().equals(purpose)) {
                all.set(index, item.plus(dollars, estimated));
                return new Spending(day, all);
            }
        }
        all.add(new Item(purpose, byItself, 1, dollars, estimated));
        return new Spending(day, all);
    }

    /** US cents of the day, for what the program asked by itself or for the rest. */
    public double cents(boolean byItself) {
        return items.stream().filter(item -> item.byItself() == byItself).mapToDouble(Item::cents).sum();
    }

    public double cents() {
        return cents(true) + cents(false);
    }

    /** The items, the most expensive first. */
    public List<Item> dearestFirst() {
        return items.stream().sorted(Comparator.comparingDouble(Item::dollars).reversed()).toList();
    }
}
