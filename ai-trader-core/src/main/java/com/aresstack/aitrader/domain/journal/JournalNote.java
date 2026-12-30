package com.aresstack.aitrader.domain.journal;

import java.math.BigDecimal;

/**
 * What the journal knows of a trade beyond its executions: the user's two sentences and what was planned at the purchase.
 *
 * @param why    why the user bought; empty when nothing was said
 * @param lesson what the user learnt from it; empty when nothing was said
 * @param reason the reason the user chose; {@code null} leaves it to the words of {@code why}
 * @param stop   where the loss was to end, in the currency of the paper; {@code null} without one
 * @param target where the profit was to be taken; {@code null} without one
 */
public record JournalNote(String why, String lesson, JournalReason reason, BigDecimal stop, BigDecimal target) {
    public static final JournalNote EMPTY = new JournalNote("", "", null, null, null);

    public JournalNote {
        why = why == null ? "" : why.strip();
        lesson = lesson == null ? "" : lesson.strip();
        stop = stop == null || stop.signum() <= 0 ? null : stop;
        target = target == null || target.signum() <= 0 ? null : target;
    }

    public JournalNote why(String sentence) {
        return new JournalNote(sentence, lesson, reason, stop, target);
    }

    public JournalNote lesson(String sentence) {
        return new JournalNote(why, sentence, reason, stop, target);
    }

    public JournalNote reason(JournalReason chosen) {
        return new JournalNote(why, lesson, chosen, stop, target);
    }

    public JournalNote planned(BigDecimal newStop, BigDecimal newTarget) {
        return new JournalNote(why, lesson, reason, newStop, newTarget);
    }

    public boolean isEmpty() {
        return equals(EMPTY);
    }
}
