package demo.ui.fx.research.today;

import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.today.TodayOverview;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;

/** The markets next to each other over the whole width of the page. The user pulls one to another place with the mouse. */
final class MarketsView extends CardFrame {
    /** So many places it keeps while its content is not there yet. */
    private static final int EXPECTED = 10;
    private static final double GRIP = 6;

    private final Host host;
    private final BiConsumer<String, String> move;
    private final List<MarketTile> tiles = new ArrayList<>();
    private final Region marker = new Region();
    private List<TodayLine> lines = List.of();
    private int columns = 1;
    private double height = PageFit.TITLE;
    private double pressedX;
    private double pressedY;
    private MarketTile held;
    private int before = -1;

    /** @param move puts the market with the first key in front of the second one, or at the end when that is null */
    MarketsView(Host host, BiConsumer<String, String> move) {
        super(host, "today-markets");
        this.host = host;
        this.move = move;
        marker.getStyleClass().add("move-marker");
        marker.setMouseTransparent(true);
        marker.setVisible(false);
        getChildren().add(marker);
    }

    @Override void update(TodayOverview.Shown shown) {
        lines = shown.content().lines();
        while (tiles.size() < lines.size()) {
            MarketTile tile = new MarketTile(host);
            tile.addEventHandler(MouseEvent.MOUSE_PRESSED, event -> pressed(event));
            tile.addEventHandler(MouseEvent.MOUSE_DRAGGED, event -> dragged(tile, event));
            tile.addEventHandler(MouseEvent.MOUSE_RELEASED, event -> released());
            tiles.add(tile);
            getChildren().add(tile);
        }
        for (int i = 0; i < tiles.size(); i++) {
            tiles.get(i).setVisible(i < lines.size());
            if (i < lines.size()) tiles.get(i).show(lines.get(i));
        }
    }

    /** How many markets the page has to keep room for. */
    int count() {
        return lines.isEmpty() ? EXPECTED : lines.size();
    }

    void grid(int columns, double height) {
        if (this.columns == columns && this.height == height) return;
        this.columns = Math.max(1, columns);
        this.height = height;
        requestLayout();
    }

    Optional<Lead> place(String key) {
        return tiles.stream().filter(tile -> tile.isVisible() && tile.line().key().equals(key)).map(Lead.class::cast).findFirst();
    }

    @Override protected void layoutChildren() {
        super.layoutChildren();
        double inner = getWidth() - 4;
        // All tiles look alike: as soon as one name would be cut off beside its change, the changes stand beside the prices.
        double width = Math.floor(inner / columns);
        List<MarketTile> shown = tiles.subList(0, lines.size());
        boolean below = height >= MarketTile.TALL && shown.stream().anyMatch(tile -> !tile.fits(width)) && shown.stream().allMatch(tile -> tile.fitsBelow(width));
        shown.forEach(tile -> tile.changeBelow(below));
        for (int i = 0; i < lines.size(); i++) {
            int row = i / columns;
            int inRow = Math.min(columns, lines.size() - row * columns);
            // The last row keeps the columns of the one above it, so that prices stand below prices.
            double each = Math.floor(inner / Math.max(inRow, columns));
            tiles.get(i).resizeRelocate(2 + i % columns * each, PageFit.TITLE + row * (height + PageFit.TILE_GAP), each, height);
        }
    }

    // ── Moving a market ────────────────────────────────────────

    private void pressed(MouseEvent event) {
        pressedX = event.getSceneX();
        pressedY = event.getSceneY();
        held = null;
    }

    private void dragged(MarketTile tile, MouseEvent event) {
        if (!event.isPrimaryButtonDown()) return;
        if (held == null && Math.hypot(event.getSceneX() - pressedX, event.getSceneY() - pressedY) < GRIP) return;
        held = tile;
        var at = sceneToLocal(event.getSceneX(), event.getSceneY());
        before = index(at.getX(), at.getY());
        MarketTile beside = tiles.get(Math.min(before, lines.size() - 1));
        double x = before < lines.size() ? beside.getLayoutX() : beside.getLayoutX() + beside.getWidth();
        marker.resizeRelocate(x - 1, beside.getLayoutY(), 2, beside.getHeight());
        marker.toFront();
        marker.setVisible(true);
        event.consume();
    }

    /** The place in front of which the pointer stands. */
    private int index(double x, double y) {
        int row = (int) Math.max(0, Math.min((lines.size() - 1) / columns, (y - PageFit.TITLE) / (height + PageFit.TILE_GAP)));
        double each = Math.floor((getWidth() - 4) / columns);
        int column = (int) Math.max(0, Math.min(columns, Math.round((x - 2) / each)));
        return Math.min(lines.size(), row * columns + column);
    }

    private void released() {
        marker.setVisible(false);
        MarketTile moved = held;
        held = null;
        if (moved == null || before < 0) return;
        String key = moved.line().key();
        String next = before < lines.size() ? lines.get(before).key() : null;
        before = -1;
        if (!key.equals(next)) move.accept(key, next);
    }
}
