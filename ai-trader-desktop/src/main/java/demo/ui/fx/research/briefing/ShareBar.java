package demo.ui.fx.research.briefing;

import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.List;

/** One whole in its parts: a thin bar whose pieces are as long as their share. Each piece says what it is on hover. */
final class ShareBar extends Region {
    private static final double HEIGHT = 8, GAP = 2;

    /** @param style style class of the piece, e.g. "buy" */
    record Piece(double amount, String style, String tooltip) {
    }

    private final List<Region> regions = new ArrayList<>();
    private List<Piece> pieces = List.of();

    ShareBar() {
        getStyleClass().add("share-bar");
        setMinSize(40, HEIGHT);
        setPrefSize(160, HEIGHT);
        setMaxHeight(HEIGHT);
    }

    void show(List<Piece> next) {
        List<Piece> shown = next.stream().filter(piece -> piece.amount() > 0).toList();
        if (shown.equals(pieces)) return;
        pieces = shown;
        regions.clear();
        for (int i = 0; i < pieces.size(); i++) {
            Region region = new Region();
            region.getStyleClass().addAll("piece", pieces.get(i).style());
            if (i == 0) region.getStyleClass().add(pieces.size() == 1 ? "only" : "first");
            else if (i == pieces.size() - 1) region.getStyleClass().add("last");
            Tooltip.install(region, new Tooltip(pieces.get(i).tooltip()));
            regions.add(region);
        }
        getChildren().setAll(regions);
        requestLayout();
    }

    @Override protected void layoutChildren() {
        double total = pieces.stream().mapToDouble(Piece::amount).sum();
        if (total <= 0) return;
        double room = getWidth() - GAP * (pieces.size() - 1);
        double x = 0;
        for (int i = 0; i < pieces.size(); i++) {
            double wide = i == pieces.size() - 1 ? getWidth() - x : Math.max(3, snapSizeX(room * pieces.get(i).amount() / total));
            regions.get(i).resizeRelocate(x, 0, Math.max(2, wide), HEIGHT);
            x += wide + GAP;
        }
    }
}
