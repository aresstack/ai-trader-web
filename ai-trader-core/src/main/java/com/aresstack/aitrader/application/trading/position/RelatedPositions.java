package com.aresstack.aitrader.application.trading.position;

import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.trading.InstrumentRef;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * What the user holds that moves with one security: pieces of it, the share it follows, and products that follow the
 * same share. Money of the bank and play money stay apart: every position says where it lies, and nothing is added up
 * across accounts.
 *
 * @param about the security somebody looks at, and what moves it
 * @param held  what is held, in no particular order
 * @param depot whether the depot of the bank could be read; only then nothing in the list means that nothing is there
 */
public record RelatedPositions(ProductLink about, List<Held> held, boolean depot) {
    /** What a position has to do with the security somebody looks at. */
    public enum Relation {
        /** It is the security itself. */
        ITSELF,
        /** The security follows it. */
        UNDERLYING,
        /** A product that follows the security, or the same share as the security does. */
        PRODUCT
    }

    /** @param link what moves the position; of a share it says that it is no product */
    public record Held(OwnPosition position, ProductLink link, Relation relation) {
        public Held {
            Objects.requireNonNull(position, "position");
            Objects.requireNonNull(link, "link");
            Objects.requireNonNull(relation, "relation");
        }
    }

    /**
     * A position the first sentence leaves out or only counts.
     *
     * @param title  what it is, e.g. "Discount-Call 78,00 €"; of the same security in another account that account
     * @param detail how much of it, e.g. "300 Stück · Übungskonto"
     */
    public record Line(Held held, String title, String detail) {
    }

    public RelatedPositions {
        Objects.requireNonNull(about, "about");
        held = List.copyOf(held);
    }

    /** What a position has to do with the security; {@code null} for nothing at all. */
    static Relation relation(ProductLink about, InstrumentRef position, ProductLink link) {
        if (position.sameInstrument(InstrumentRef.of(about.instrument()))) return Relation.ITSELF;
        InstrumentRef subject = InstrumentRef.of(about.subject());
        if (about.known() && position.sameInstrument(subject)) return Relation.UNDERLYING;
        return link.known() && InstrumentRef.of(link.subject()).sameInstrument(subject) ? Relation.PRODUCT : null;
    }

    /**
     * What lies in the account the windows show comes first, and there the security itself before everything else.
     *
     * @param chosen {@code null} while no account is chosen
     */
    public List<Held> ordered(AccountId chosen) {
        return held.stream().sorted(Comparator.<Held>comparingInt(one -> in(chosen, one.position()) ? 0 : 1)
                .thenComparing(one -> one.position().practising()).thenComparing(one -> one.position().account())
                .thenComparing(Held::relation).thenComparing(one -> one.position().instrument().name(), String.CASE_INSENSITIVE_ORDER)
                .thenComparing(one -> one.position().key())).toList();
    }

    private static boolean in(AccountId chosen, OwnPosition position) {
        return position.practising() ? position.practice().equals(chosen) : !PracticeAccounts.isPractice(chosen);
    }

    /**
     * Whether the user has it, e.g. "Du hast 100 Stück" or "Du hast im Übungskonto einen Schein darauf"; empty when
     * nothing is held. That it lies in the depot of the bank goes without saying unless a practice account is chosen.
     */
    public String sentence(AccountId chosen) {
        List<Held> all = ordered(chosen);
        if (all.isEmpty()) return "";
        Held first = all.getFirst();
        String place = first.position().practising() || PracticeAccounts.isPractice(chosen) ? first.position().where() + " " : "";
        return "Du hast " + place + switch (first.relation()) {
            case ITSELF -> pieces(first.position());
            case UNDERLYING -> accusative(ProductText.underlying(about.subject())) + " dazu";
            case PRODUCT -> products(all.stream().filter(one -> one.relation() == Relation.PRODUCT && together(one, first)).count());
        };
    }

    private String products(long count) {
        if (!about.known()) return count == 1 ? "einen Schein darauf" : count + " Scheine darauf";
        String underlying = ProductText.underlying(about.subject());
        return (count == 1 ? "einen anderen Schein" : count + " andere Scheine") + " auf " + (underlying.startsWith("die ") ? "dieselbe " : "denselben ") + underlying.substring(4);
    }

    private static String accusative(String named) {
        return named.startsWith("der ") ? "den " + named.substring(4) : named;
    }

    /** Everything the first sentence does not tell completely. */
    public List<Line> lines(AccountId chosen) {
        List<Held> all = ordered(chosen);
        List<Line> lines = new ArrayList<>();
        for (Held one : all) {
            Held first = all.getFirst();
            if (one == first && one.relation() == Relation.ITSELF) continue;
            String title = switch (one.relation()) {
                case ITSELF -> one.position().place();
                case UNDERLYING -> about.subject().name();
                case PRODUCT -> ProductText.kind(one.link());
            };
            boolean plain = one.relation() == Relation.ITSELF || together(one, first);
            lines.add(new Line(one, title, pieces(one.position()) + (plain ? "" : " · " + one.position().place())));
        }
        return List.copyOf(lines);
    }

    private static boolean together(Held one, Held other) {
        return Objects.equals(one.position().practice(), other.position().practice());
    }

    private static String pieces(OwnPosition position) {
        return AlertText.number(position.quantity()) + " Stück";
    }
}
