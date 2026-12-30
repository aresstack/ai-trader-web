package com.aresstack.aitrader.application.product;

import java.util.List;

/**
 * When the user wants to hear about the products they hold. Zero means never.
 *
 * @param expiryDays days before the last day at which the first of the {@link #EXPIRY reminders} comes
 * @param decay      percent of its value a product loses on a day without movement
 * @param barrier    percent the underlying is away from the barrier of a knock-out product
 * @param reportDays days before the quarterly figures of the company behind a product
 * @param quotes     when the issuer makes no price
 */
public record ProductReminders(int expiryDays, double decay, double barrier, int reportDays, boolean quotes) {
    /** Days before the last day, the first reminder first. */
    public static final List<Integer> EXPIRY = List.of(30, 10, 3);
    /** For a user who has not decided: enough time to act, and nothing that happens every week. */
    public static final ProductReminders USUAL = new ProductReminders(30, 1.5, 5, 3, true);

    public ProductReminders {
        if (expiryDays < 0 || decay < 0 || barrier < 0 || barrier >= 100 || reportDays < 0) throw new IllegalArgumentException("Eine Grenze ist nicht möglich.");
    }

    /** The days before the end on which something is said, the first one first. */
    public List<Integer> expiry() {
        return EXPIRY.stream().filter(days -> days <= expiryDays).toList();
    }
}
