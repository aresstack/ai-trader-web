package com.aresstack.aitrader.application.ideas.depots;

import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaProduct;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.trader.TraderProfile;

import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;

/**
 * What an advisor bought with play money, and how that stands or ended. All amounts in euros.
 *
 * @param entry  the idea behind it, as it stands in the book
 * @param kind   what was bought: the share itself, or the product of this kind written down with the idea
 * @param why    the reason that weighed most for this advisor
 * @param price  what one piece cost
 * @param paid   what all of them cost, with the fee
 * @param day    the day it was sold, or the newest day it was looked at
 * @param now    what a sale of one piece brought, or brings now
 * @param worth  what all of them brought after the fee, or bring now
 */
public record DepotTrade(String advisor, IdeaEntry entry, TraderProfile.Product kind, IdeaReason why, LocalDate bought, int pieces, double price, double paid,
                         LocalDate day, double now, double worth) {
    public DepotTrade {
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(why, "why");
        if (pieces <= 0 || !(price > 0)) throw new IllegalArgumentException("A purchase needs its pieces and their price.");
    }

    public boolean open() {
        return entry.open();
    }

    /** When the advisor last did something with it: the day of the sale, or that of the purchase while it is held. */
    public LocalDate latest() {
        return open() ? bought : day;
    }

    /** Whether the advisor bought what it had proposed itself. */
    public boolean own() {
        return entry.idea().author().equals(advisor);
    }

    public IdeaSecurity security() {
        return entry.idea().security();
    }

    /** The warrant, knock-out or certificate that was bought; empty for the share itself. */
    public Optional<IdeaProduct> product() {
        return kind == TraderProfile.Product.SHARE ? Optional.empty() : entry.idea().product(kind);
    }

    /** Gain or loss in euros, the fees included. */
    public double result() {
        return worth - paid;
    }

    public double percent() {
        return result() / paid * 100;
    }
}
