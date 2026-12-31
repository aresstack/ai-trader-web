package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.ideas.IdeaPriceLines;

/**
 * What the ideas window has in front. An advisor who is asked about "this idea" looks here, and every chart of its share
 * shows its prices. Only a window that is to be seen counts; those of the other perspectives live on in the background.
 */
final class InFront implements AutoCloseable {
    private final IdeaPriceLines lines;
    private Object window;
    private volatile String name = "";

    InFront(IdeaPriceLines lines) {
        this.lines = lines;
    }

    /** The id of an idea, the name of a position, else the ISIN of the share it is about; empty for nothing. */
    String name() {
        return name;
    }

    /** A window shows this line now; {@code null} for none. JavaFX thread, as everything that follows. */
    void show(Object from, BoardLine line) {
        window = from;
        name = name(line);
        switch (line) {
            case BoardLine.Buy buy -> lines.show(buy.entry());
            case BoardLine.Past past -> lines.show(past.entry());
            case BoardLine.Deal deal -> lines.show(deal.trades().getFirst().entry());
            case BoardLine.Held held -> lines.show(held.advice());
            case BoardLine.Watched watched -> lines.show(watched.watch());
            case null, default -> lines.clear();
        }
    }

    private static String name(BoardLine line) {
        return switch (line) {
            case BoardLine.Buy buy -> buy.entry().idea().id();
            case BoardLine.Past past -> past.entry().idea().id();
            case BoardLine.Deal deal -> deal.trades().getFirst().entry().idea().id();
            case BoardLine.Held held -> held.advice().position().label();
            case null -> "";
            default -> line.security() == null ? "" : line.security().key();
        };
    }

    /** Nobody sees that window any more. When another one has taken its place already, that one stays in front. */
    void gone(Object from) {
        if (window != from) return;
        window = null;
        name = "";
        lines.clear();
    }

    @Override public void close() {
        lines.close();
    }
}
