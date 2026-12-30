package com.aresstack.aitrader.domain.ideas;

import java.time.LocalDate;

/**
 * What a held warrant, knock-out or certificate still needs from its share. Movements are those of the share from its
 * price now, in percent, upwards positive; {@code null} stands for whatever is unknown or does not exist.
 *
 * @param rising     whether it gains when the share rises
 * @param word       what the user calls it, with its article: "der Schein", "das Zertifikat"
 * @param lastDay    the last day that counts; {@code null} for a product without end
 * @param daysLeft   calendar days until then
 * @param lossPerDay what it loses in a day on which the share stands still, in percent of its value; negative when
 *                   time works for the holder
 * @param breakEven  movement until the last day from which on the purchase pays
 * @param strike     movement to the strike
 * @param knockOut   movement to the price that ends it at once
 * @param ended      whether it ran out or was knocked out
 * @param sentence   how much time and movement it still needs, in words; may be empty
 */
public record HeldProduct(boolean rising, String word, LocalDate lastDay, Long daysLeft, Double lossPerDay, Double breakEven, Double strike,
                          Double knockOut, boolean ended, String sentence) {
    public HeldProduct {
        word = word == null || word.isBlank() ? "der Schein" : word.strip();
        sentence = sentence == null ? "" : sentence.strip();
    }

    /** "Der Schein", at the beginning of a sentence. */
    public String subject() {
        return Character.toUpperCase(word.charAt(0)) + word.substring(1);
    }

    /** Whether it is worth something today only because the share may still move. */
    public boolean outOfTheMoney() {
        return strike != null && (rising ? strike > 0 : strike < 0);
    }

    /** How far the share still has to move the right way until the last day, in percent; 0 when the purchase already pays. */
    public double needed() {
        return breakEven == null ? 0 : Math.max(0, rising ? breakEven : -breakEven);
    }
}
