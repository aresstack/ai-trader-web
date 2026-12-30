package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.watchlist.StarLists.Look;
import com.aresstack.aitrader.application.watchlist.StarLists.Standing;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;

import java.util.function.Supplier;

/**
 * The star of one security as a button: empty, filled, or hatched where the security stands on some of the lists that are meant.
 * What a click does is the same for every star, see {@link Stars}.
 */
public final class StarButton extends IconButton implements AutoCloseable {
    /** On all lists that count, and on some of them. */
    public static final String FULL = "watchlist-on", PARTLY = "watchlist-partly";
    /** A little larger than the other pictures: a star looks smaller than it is, and its hatching has to be seen. */
    static final double PICTURE = 15;

    private final Stars stars;
    private final Supplier<InstrumentTransfer> value;
    private Subscription changes = () -> { };

    /** @param value the security, asked for whenever the star is drawn or clicked; null for none */
    public StarButton(DesktopContext context, FxWorkspace workspace, Supplier<InstrumentTransfer> value) {
        super(Icons.STAR, "Zur Watchlist hinzufügen");
        setGraphic(Icons.of(Icons.STAR, PICTURE));
        this.value = value;
        stars = Stars.of(context);
        getStyleClass().add("watchlist-star");
        setOnAction(event -> {
            InstrumentTransfer meant = value.get();
            if (meant != null) stars.click(this, workspace, meant);
        });
        setOnContextMenuRequested(event -> {
            InstrumentTransfer meant = value.get();
            if (meant != null) stars.open(this, workspace, meant);
            event.consume();
        });
        // One that is in no window, such as the star of a cell that is no longer needed, need not know of changes.
        sceneProperty().addListener((observable, before, scene) -> follow(scene != null));
        refresh();
    }

    private void follow(boolean on) {
        changes.close();
        changes = on ? stars.onChange(this::refresh) : () -> { };
        if (on) refresh();
    }

    /** Another security, or none. */
    public void refresh() {
        InstrumentTransfer meant = value.get();
        Standing standing = meant == null || !stars.available() ? null : stars.standing(meant);
        setDisable(standing == null);
        getStyleClass().removeAll(FULL, PARTLY);
        if (standing == null) return;
        if (standing.look() == Look.FULL) getStyleClass().add(FULL);
        if (standing.look() == Look.PARTLY) getStyleClass().add(PARTLY);
        setTooltipText(standing.tip());
        // The tooltip says what a click does; this is what the button looks like, for whoever is told to look for it.
        setAccessibleText("Stern: " + standing.tip());
    }

    @Override public void close() {
        follow(false);
    }
}
