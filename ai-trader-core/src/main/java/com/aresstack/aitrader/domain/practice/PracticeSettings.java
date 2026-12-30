package com.aresstack.aitrader.domain.practice;

import com.aresstack.aitrader.domain.AccountId;

/**
 * How the user wants to practise, for all practice accounts together.
 *
 * @param confirmation   what has to happen between "send" and the order
 * @param keepTicketOpen whether the order ticket keeps its entries after sending
 * @param selected       the practice account the user has chosen last; empty when a depot of the bank was chosen
 *                       after it, {@code null} before the first choice
 */
public record PracticeSettings(Confirmation confirmation, boolean keepTicketOpen, String selected) {
    /** The steps between the send button and the order, as the ProTrader names them. */
    public enum Confirmation {
        OFF("Aus: sofort senden"),
        ONE_CLICK("Ein Klick: Übersicht zeigen, dann senden"),
        TWO_CLICKS("Zwei Klicks: Übersicht erst abhaken, dann senden");

        private final String label;

        Confirmation(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public static final PracticeSettings USUAL = new PracticeSettings(Confirmation.ONE_CLICK, true, null);

    public PracticeSettings {
        confirmation = confirmation == null ? Confirmation.ONE_CLICK : confirmation;
    }

    public PracticeSettings confirming(Confirmation value) {
        return new PracticeSettings(value, keepTicketOpen, selected);
    }

    public PracticeSettings keepingTicketOpen(boolean value) {
        return new PracticeSettings(confirmation, value, selected);
    }

    /** Remember the user's choice. Of a depot of the bank only that it was one is kept, never its number; null stands for one too. */
    public PracticeSettings selecting(AccountId account) {
        return new PracticeSettings(confirmation, keepTicketOpen, PracticeAccounts.isPractice(account) ? account.value() : "");
    }
}
