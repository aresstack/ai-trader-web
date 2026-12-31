package demo.ui.fx.research.indexes;

import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.application.watchlist.WatchFigures;

/** How far back the small lines of the lists go. The short one is that of the watchlist. */
enum LineSpan {
    WEEKS("4 Wochen", "vier Wochen", WatchFigures.WEEKS), MONTHS("3 Monate", "drei Monate", StockFacts.QUARTER);

    private final String title, said;
    private final int closes;

    LineSpan(String title, String said, int closes) {
        this.title = title;
        this.said = said;
        this.closes = closes;
    }

    /** What stands above the lines. */
    String title() {
        return title;
    }

    /** What is chosen in the menu, in the words of the watchlist. */
    String label() {
        return "Kurslinie der letzten " + said;
    }

    String about() {
        return "Verlauf der letzten " + said + ". Grün heißt höher als am Anfang, rot tiefer. Den Zeitraum wählst du links oben bei der Ansicht.";
    }

    int closes() {
        return closes;
    }
}
