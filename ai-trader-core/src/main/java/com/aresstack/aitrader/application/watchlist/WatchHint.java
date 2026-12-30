package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.workspace.WorkspaceCommand;

import java.util.Objects;

/**
 * One reason why a watched value deserves a look, said in a few words. A list shows the most urgent one of each value in
 * its row and all of them in the preview, so whoever glances at the list knows which value needs attention, and why.
 *
 * <p>How to choose the rank: take the step that fits and add up to nine to order hints of the same step.
 *
 * @param rank   how urgent it is, see the steps below; the highest one wins
 * @param symbol what it is about; the window picks the picture for it
 * @param text   what stands in the row, at most about 26 characters, e.g. "Zahlen heute Abend"
 * @param detail the whole sentence for the tooltip and the advisors; the text itself when there is nothing to add
 * @param open   what a click on it does; null when there is nothing more to see
 */
public record WatchHint(int rank, Symbol symbol, String text, String detail, WorkspaceCommand open)
        implements Comparable<WatchHint> {
    /** Something is to be done now: an alarm went off, a position should be closed. */
    public static final int ACT = 90;
    /** It happens today: results this evening, news of the last hour, a move far beyond the usual. */
    public static final int TODAY = 70;
    /** Worth a look when there is time: a new low of the year, an idea, a pattern in the chart. */
    public static final int LOOK = 50;
    /** Coming up in the next days, or yesterday's. */
    public static final int SOON = 30;
    /** Good to know, never a reason to look: held in the depot. */
    public static final int KNOW = 10;

    /** What a hint is about. */
    public enum Symbol {
        ALARM("Alarm"), WISH("Wunschkurs"), DATE("Termin"), NEWS("Meldung"), LOW("Tief"), HIGH("Hoch"), MOVE("Bewegung"),
        VOLUME("Volumen"), PATTERN("Muster"), IDEA("Idee"), PULLBACK("Rücksetzer"), HOLDING("Depot"), EXPIRY("Verfall");

        private final String label;

        Symbol(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public WatchHint {
        Objects.requireNonNull(symbol, "symbol");
        if (text == null || text.isBlank()) throw new IllegalArgumentException("A hint says something.");
        rank = Math.max(0, Math.min(100, rank));
        text = text.strip();
        detail = detail == null || detail.isBlank() ? text : detail.strip();
    }

    public WatchHint(int rank, Symbol symbol, String text, String detail) {
        this(rank, symbol, text, detail, null);
    }

    /** Whether the value should be looked at today; the others are only good to know. */
    public boolean attention() {
        return rank >= TODAY;
    }

    /** The more urgent one is the greater one. */
    @Override public int compareTo(WatchHint other) {
        return Integer.compare(rank, other.rank);
    }
}
