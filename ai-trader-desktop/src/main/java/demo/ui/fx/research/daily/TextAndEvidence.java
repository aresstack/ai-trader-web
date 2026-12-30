package demo.ui.fx.research.daily;

import javafx.geometry.Orientation;
import javafx.scene.layout.Region;

/** A text and what it stands on: side by side where the window is wide enough for both, else one below the other. */
final class TextAndEvidence extends Region {
    private static final double BESIDE = 600, GAP = 26, BELOW = 10;
    private final Region text;
    private final Region evidence;

    /** @param evidence null when there is none */
    TextAndEvidence(Region text, Region evidence) {
        this.text = text;
        this.evidence = evidence;
        setMinWidth(0);
        getChildren().add(text);
        if (evidence != null) getChildren().add(evidence);
    }

    private static double beside(double width) {
        return Math.round(Math.max(236, Math.min(320, width * 0.37)));
    }

    @Override public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override protected double computePrefWidth(double height) {
        return 720;
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computePrefHeight(double width) {
        double room = width < 0 ? (getWidth() > 0 ? getWidth() : 720) : width;
        if (evidence == null) return text.prefHeight(room);
        if (room < BESIDE) return text.prefHeight(room) + BELOW + evidence.prefHeight(room);
        double right = beside(room);
        return Math.max(text.prefHeight(room - right - GAP), evidence.prefHeight(right));
    }

    @Override protected void layoutChildren() {
        double room = getWidth();
        if (evidence == null) {
            text.resizeRelocate(0, 0, room, getHeight());
        } else if (room < BESIDE) {
            double height = text.prefHeight(room);
            text.resizeRelocate(0, 0, room, height);
            evidence.resizeRelocate(0, height + BELOW, room, evidence.prefHeight(room));
        } else {
            double right = beside(room);
            text.resizeRelocate(0, 0, room - right - GAP, text.prefHeight(room - right - GAP));
            evidence.resizeRelocate(room - right, 0, right, evidence.prefHeight(right));
        }
    }
}
