package demo.ui.fx.research.evidence;

import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.scene.layout.Region;

/** The record of a signal and the shares that show it: side by side where both have room, else one above the other. */
final class HitRateDetail extends Region {
    private static final double GAP = 14, LIST = 290, LOWEST = 200;
    /** Longer lines than this are hard to read. */
    private static final double WIDEST_CARD = 560;

    private final Region card, shares;

    HitRateDetail(Region card, Region shares) {
        this.card = card;
        this.shares = shares;
        setPadding(new Insets(12, 14, 12, 14));
        getChildren().addAll(card, shares);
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

    /** Side by side the list takes what the card leaves, and the card no more than its table needs until the list has enough. */
    private static double cardWidth(double inner) {
        return beside(inner) ? Math.min(WIDEST_CARD, Math.max(EvidenceCard.WIDTH, Math.min(inner - GAP - LIST, inner * 0.5))) : Math.min(WIDEST_CARD, inner);
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    @Override protected double computePrefWidth(double height) {
        return EvidenceCard.WIDTH + snappedLeftInset() + snappedRightInset();
    }

    @Override protected double computeMinHeight(double width) {
        double inner = inner(width < 0 ? getWidth() : width);
        double above = card.prefHeight(cardWidth(inner));
        return snappedTopInset() + snappedBottomInset() + (beside(inner) ? Math.max(above, LOWEST) : above + GAP + LOWEST);
    }

    @Override protected double computePrefHeight(double width) {
        return computeMinHeight(width);
    }

    @Override protected void layoutChildren() {
        double left = snappedLeftInset(), top = snappedTopInset(), inner = inner(getWidth());
        double height = Math.max(0, getHeight() - top - snappedBottomInset());
        double width = snapSizeX(cardWidth(inner)), above = snapSizeY(card.prefHeight(width));
        card.resizeRelocate(left, top, width, above);
        if (beside(inner)) shares.resizeRelocate(left + width + GAP, top, inner - width - GAP, height);
        else shares.resizeRelocate(left, top + above + GAP, inner, Math.max(0, height - above - GAP));
    }
}
