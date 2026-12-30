package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.WishWay;
import demo.ui.fx.toolwindow.Icons;
import javafx.css.PseudoClass;

/** The bell beside a wish price: whether the user is told when it is reached. A click sets the alarm or takes it away. */
final class WishBell extends RowMark {
    static final double SIZE = 17;
    private static final double ICON = 13;
    private static final PseudoClass ON = PseudoClass.getPseudoClass("on");

    private WatchRow row;

    WishBell(WatchActions actions) {
        super("wish-bell", SIZE);
        picture(Icons.of(Icons.BELL, ICON));
        press(() -> {
            if (row != null) actions.alarm(row);
        });
        setVisible(false);
    }

    /** @param way the wish price of the row; null while there is none, or none that can have an alarm */
    void show(WatchRow next, WishWay way) {
        row = next;
        setVisible(way != null);
        if (way == null) return;
        pseudoClassStateChanged(ON, way.alarm());
        say(way.alarm() ? "Alarm bei " + way.wish().text() + ", ein Klick schaltet ihn aus" : "Alarm setzen, wenn " + way.wish().text() + " erreicht sind");
    }
}
