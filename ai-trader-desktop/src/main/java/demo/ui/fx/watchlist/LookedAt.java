package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.smart.RecentlyViewed;
import com.aresstack.aitrader.application.workspace.Selection;
import demo.ui.fx.workspace.ActiveDesk;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.util.Duration;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * Notices which security the user looks at: the one all windows follow, whatever window it was chosen in. Whoever only
 * clicks through a list on the way to another value has not looked at what lies between. Lives on the FX thread.
 */
final class LookedAt implements AutoCloseable {
    private static final Duration BEAT = Duration.seconds(1);
    /** So many beats in a row the same security has to be in focus. */
    private static final int ENOUGH = 4;

    private final Supplier<ActiveDesk> desk;
    private final RecentlyViewed viewed;
    private final Timeline clock = new Timeline(new KeyFrame(BEAT, event -> look()));
    private Selection last;
    private int beats;

    /** @param desk the window in front; may give null as long as there is none */
    LookedAt(Supplier<ActiveDesk> desk, RecentlyViewed viewed) {
        this.desk = desk;
        this.viewed = viewed;
        clock.setCycleCount(Animation.INDEFINITE);
        clock.play();
    }

    void look() {
        ActiveDesk front = desk.get();
        Selection now = front == null || front.get() == null ? null : front.get().focusSelection().orElse(null);
        beats = Objects.equals(now, last) ? beats + 1 : 0;
        last = now;
        if (now != null && beats == ENOUGH) viewed.viewed(now.instrument(), now.listing());
    }

    @Override public void close() {
        clock.stop();
    }
}
