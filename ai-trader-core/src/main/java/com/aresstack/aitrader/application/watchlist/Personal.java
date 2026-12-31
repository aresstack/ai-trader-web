package com.aresstack.aitrader.application.watchlist;

/**
 * What the user has noted down about a security himself. It belongs to the security and is the same on every list.
 *
 * @param note  his newest note, the one other windows show, too; empty without one
 * @param wish  the price he waits for; null without one
 * @param alarm whether an alarm is set on that price
 */
public record Personal(String note, WishPrice wish, boolean alarm) {
    public static final Personal NOTHING = new Personal("", null, false);

    public Personal {
        note = note == null ? "" : note.strip();
        alarm = alarm && wish != null;
    }
}
