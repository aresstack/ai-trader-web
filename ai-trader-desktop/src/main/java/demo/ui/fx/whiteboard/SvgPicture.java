package demo.ui.fx.whiteboard;

import com.aresstack.aitrader.application.whiteboard.BoardElement;
import com.aresstack.aitrader.application.whiteboard.SvgReader;
import javafx.scene.Group;
import javafx.scene.layout.Region;
import javafx.scene.transform.Scale;
import javafx.scene.transform.Translate;

/**
 * A drawing to look at, in the plain SVG a whiteboard understands: it fills the width it is given and keeps its
 * shape. Lines and words without a colour of their own take the theme's, so it fits every theme.
 */
public final class SvgPicture extends Region {
    private final Group drawing = new Group();
    private final Scale scale = new Scale(1, 1, 0, 0);
    private final double width;
    private final double height;

    /** @throws IllegalArgumentException when the text is no SVG or names no size */
    public SvgPicture(String svg) {
        SvgReader.Drawing read = SvgReader.read(svg, BoardElement.Author.USER, false);
        if (read.width() <= 0 || read.height() <= 0) throw new IllegalArgumentException("Dem Bild fehlt die Größe (viewBox).");
        width = read.width();
        height = read.height();
        for (BoardElement element : read.elements()) drawing.getChildren().add(BoardShapes.node(element));
        // The drawing's own corner is put at 0,0 first, then everything is scaled from there.
        drawing.getTransforms().setAll(scale, new Translate(-read.minX(), -read.minY()));
        drawing.setManaged(false);
        drawing.setMouseTransparent(true);
        getStyleClass().add("svg-picture");
        getChildren().add(drawing);
    }

    @Override protected void layoutChildren() {
        double inside = getWidth() - snappedLeftInset() - snappedRightInset();
        double factor = Math.max(0.01, Math.min(inside / width, (getHeight() - snappedTopInset() - snappedBottomInset()) / height));
        scale.setX(factor);
        scale.setY(factor);
        drawing.setLayoutX(snappedLeftInset() + (inside - width * factor) / 2);
        drawing.setLayoutY(snappedTopInset());
    }

    @Override public javafx.geometry.Orientation getContentBias() {
        return javafx.geometry.Orientation.HORIZONTAL;
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    @Override protected double computeMinHeight(double width) {
        return 0;
    }

    @Override protected double computePrefWidth(double height) {
        return snappedLeftInset() + width + snappedRightInset();
    }

    @Override protected double computePrefHeight(double forWidth) {
        double inside = (forWidth < 0 ? prefWidth(-1) : forWidth) - snappedLeftInset() - snappedRightInset();
        return snappedTopInset() + height * Math.max(0, inside) / width + snappedBottomInset();
    }

    @Override protected double computeMaxHeight(double width) {
        return prefHeight(width);
    }
}
