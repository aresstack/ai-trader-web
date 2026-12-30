package com.aresstack.aitrader.application.briefing;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Which cards the user wants to see and in which order. One layout for every security: a card that does
 * not suit a kind of security is skipped there and keeps its place for the others.
 *
 * @param order  every card exactly once
 * @param hidden cards the user switched off
 */
public record BriefingLayout(List<BriefingCard> order, Set<BriefingCard> hidden) {
    public static final BriefingLayout STANDARD = new BriefingLayout(List.of(BriefingCard.values()), Set.of());

    /** Cards missing in the order (added by a newer version) come at the place they have by default. */
    public BriefingLayout {
        List<BriefingCard> complete = new ArrayList<>();
        for (BriefingCard card : order == null ? List.<BriefingCard>of() : order) if (card != null && !complete.contains(card)) complete.add(card);
        for (BriefingCard card : BriefingCard.values()) {
            if (complete.contains(card)) continue;
            int at = 0;
            for (int i = 0; i < complete.size(); i++) if (complete.get(i).ordinal() < card.ordinal()) at = i + 1;
            complete.add(at, card);
        }
        order = List.copyOf(complete);
        hidden = hidden == null || hidden.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(hidden));
    }

    /** The cards to show for a kind of security, in the user's order. */
    public List<BriefingCard> visible(SecurityForm form) {
        return order.stream().filter(card -> card.suits(form) && !hidden.contains(card)).toList();
    }

    public boolean shows(BriefingCard card) {
        return !hidden.contains(card);
    }

    public BriefingLayout withShown(BriefingCard card, boolean shown) {
        Set<BriefingCard> next = EnumSet.noneOf(BriefingCard.class);
        next.addAll(hidden);
        if (shown) next.remove(card);
        else next.add(card);
        return new BriefingLayout(order, next);
    }

    /** Puts a card directly before another one; a null target moves it to the end. */
    public BriefingLayout withMoved(BriefingCard card, BriefingCard before) {
        if (card == before) return this;
        List<BriefingCard> next = new ArrayList<>(order);
        next.remove(card);
        int at = before == null ? next.size() : next.indexOf(before);
        next.add(at < 0 ? next.size() : at, card);
        return new BriefingLayout(next, hidden);
    }

    /** Moves a card by one place among the cards visible for this kind of security. */
    public BriefingLayout withStepped(BriefingCard card, int step, SecurityForm form) {
        List<BriefingCard> visible = visible(form);
        int at = visible.indexOf(card);
        int target = at + (step < 0 ? -1 : 1);
        if (at < 0 || target < 0 || target >= visible.size()) return this;
        if (step < 0) return withMoved(card, visible.get(target));
        return target + 1 < visible.size() ? withMoved(card, visible.get(target + 1)) : withMoved(card, after(visible.get(target)));
    }

    private BriefingCard after(BriefingCard card) {
        int at = order.indexOf(card);
        return at + 1 < order.size() ? order.get(at + 1) : null;
    }

    public boolean standard() {
        return equals(STANDARD);
    }

    /** The card names in order, for storing. */
    public List<String> orderNames() {
        return order.stream().map(Enum::name).toList();
    }

    public List<String> hiddenNames() {
        return order.stream().filter(hidden::contains).map(Enum::name).toList();
    }

    /** From stored names; names of cards that no longer exist are ignored. */
    public static BriefingLayout of(Collection<String> order, Collection<String> hidden) {
        return new BriefingLayout(cards(order), Set.copyOf(cards(hidden)));
    }

    private static List<BriefingCard> cards(Collection<String> names) {
        if (names == null) return List.of();
        return names.stream().map(BriefingCard::named).flatMap(java.util.Optional::stream).distinct().toList();
    }
}
