package demo.ui.fx.research.evidence;

import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Region;

/**
 * The record of a signal and the shares that show it: side by side where both have room, else one above the other. In a low
 * window the shares come before the figures of the record. Whoever has found a good signal wants to see who gives it, and
 * the figures only say in detail what the sentences above the shares have said already.
 */
final class HitRateDetail extends ScrollPane {
    private static final double GAP = 14, CLOSE = 8, LIST = 290;
    /** Side by side the record gets no wider: its lines end there anyway, and the list can use the room. */
    private static final double WIDEST = EvidenceCard.LINE;
    /** From this height on the whole record has room above the least of the list. */
    private static final double TALL = 620;

    private final Region words, figures, shares;
    private final Parts parts = new Parts();
    private boolean tall;

    /**
     * @param words   what the record says
     * @param figures the same in figures; may be hidden
     */
    HitRateDetail(Region words, Region figures, Region shares) {
        this.words = words;
        this.figures = figures;
        this.shares = shares;
        parts.fill();
        setContent(parts);
        getStyleClass().add("hit-rates-detail");
        setFitToWidth(true);
        setFitToHeight(true);
        setMinWidth(0);
        viewportBoundsProperty().addListener((observable, before, room) -> {
            // Decided by the window alone, so that nothing changes places from one signal to the next.
            boolean now = room.getHeight() >= TALL;
            if (now == tall) return;
            tall = now;
            parts.requestLayout();
        });
    }

    private final class Parts extends Region {
        void fill() {
            setPadding(new Insets(12, 14, 12, 14));
            getChildren().addAll(words, shares, figures);
        }

        @Override public Orientation getContentBias() {
            return Orientation.HORIZONTAL;
        }

        private double inner(double width) {
            return Math.max(0, width - snappedLeftInset() - snappedRightInset());
        }

        private static boolean beside(double inner) {
            return inner >= EvidenceCard.WIDTH + GAP + LIST;
        }

        /** Side by side the list takes what the record leaves, and the record no more than its table needs until the list has enough. */
        private static double record(double inner) {
            return beside(inner) ? Math.min(WIDEST, Math.max(EvidenceCard.WIDTH, Math.min(inner - GAP - LIST, inner * 0.5))) : inner;
        }

        /** The height of the figures; 0 as long as there are none. */
        private double figures(double record) {
            return figures.isManaged() ? snapSizeY(figures.prefHeight(record)) : 0;
        }

        private static double with(double gap, double height) {
            return height > 0 ? gap + height : 0;
        }

        /** The least height the list is of use in. */
        private double lowest(double width) {
            return snapSizeY(shares.minHeight(width));
        }

        @Override protected double computeMinWidth(double height) {
            return 0;
        }

        @Override protected double computePrefWidth(double height) {
            return EvidenceCard.WIDTH + snappedLeftInset() + snappedRightInset();
        }

        @Override protected double computeMinHeight(double width) {
            double inner = inner(width < 0 ? getWidth() : width), record = record(inner), said = snapSizeY(words.prefHeight(record));
            double height = beside(inner) ? Math.max(said + with(CLOSE, figures(record)), lowest(inner - record - GAP))
                    : said + GAP + lowest(inner) + with(tall ? CLOSE : GAP, figures(record));
            return snappedTopInset() + height + snappedBottomInset();
        }

        @Override protected double computePrefHeight(double width) {
            return computeMinHeight(width);
        }

        @Override protected void layoutChildren() {
            double left = snappedLeftInset(), top = snappedTopInset(), inner = inner(getWidth());
            double height = Math.max(0, getHeight() - top - snappedBottomInset());
            double record = snapSizeX(record(inner)), said = snapSizeY(words.prefHeight(record)), shown = figures(record);
            words.resizeRelocate(left, top, record, said);
            if (beside(inner)) {
                figures.resizeRelocate(left, top + said + CLOSE, record, shown);
                shares.resizeRelocate(left + record + GAP, top, inner - record - GAP, height);
            } else if (tall) {
                double above = said + with(CLOSE, shown);
                figures.resizeRelocate(left, top + said + CLOSE, record, shown);
                shares.resizeRelocate(left, top + above + GAP, inner, Math.max(lowest(inner), height - above - GAP));
            } else {
                double below = with(GAP, shown), list = Math.max(lowest(inner), height - said - GAP - below);
                shares.resizeRelocate(left, top + said + GAP, inner, list);
                figures.resizeRelocate(left, top + said + GAP + list + GAP, record, shown);
            }
        }
    }
}
