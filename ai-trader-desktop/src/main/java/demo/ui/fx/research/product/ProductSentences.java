package demo.ui.fx.research.product;

import demo.ui.fx.ui.TextWidths;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.StackPane;
import javafx.scene.text.Text;

import java.util.List;
import java.util.stream.Stream;

/**
 * The sentences about a product, wrapped, in at most so many lines. Where there is no room for all of them the last ones
 * wait in the tooltip, whole; none is cut off in the middle. The room a product once needed stays: what is below must not
 * jump whenever a price has one figure more.
 */
final class ProductSentences extends StackPane {
    /** The sentences that have room at this width, and the height of their lines. */
    private record Fit(double width, String text, double height) {
        boolean at(double other) {
            return Math.abs(width - other) < 0.5;
        }
    }

    private static final Text RULER = new Text();
    private static final Fit NONE = new Fit(-1, "", 0);

    private final int most;
    private final Label label = new Label();
    private final Tooltip tip = new Tooltip();
    private List<String> sentences = List.of();
    private String explanation = "";
    /** Measured last. */
    private Fit fit = NONE;
    /** The width on screen, -1 before the first time, and the most that was needed there. */
    private double wide = -1, tall;

    /** @param most lines */
    ProductSentences(int most) {
        this.most = most;
        label.setId("product-sentence");
        label.getStyleClass().add("product-sentence");
        label.setWrapText(true);
        label.setMinHeight(USE_PREF_SIZE);
        // Not what the label needs with the sentences it shows right now: there may be other ones at another width.
        setMinHeight(USE_PREF_SIZE);
        setAlignment(Pos.TOP_LEFT);
        getChildren().add(label);
        label.fontProperty().addListener((observable, before, font) -> {
            another();
            measureAgain();
        });
    }

    /** Another product: it may need less room. */
    void another() {
        tall = 0;
    }

    /** @param explanation for the tooltip, below the sentences that have no room; may be empty */
    void show(List<String> next, String explanation) {
        if (next.equals(sentences) && explanation.equals(this.explanation)) return;
        sentences = List.copyOf(next);
        this.explanation = explanation;
        measureAgain();
        write(wide < 0 ? all() : fit(wide).text());
    }

    private void measureAgain() {
        fit = NONE;
        requestLayout();
    }

    private String all() {
        return String.join(" ", sentences);
    }

    private void write(String text) {
        if (!text.equals(label.getText())) label.setText(text);
        String left = all().substring(text.length()).strip();
        String more = String.join("\n", Stream.of(left, explanation).filter(part -> !part.isEmpty()).toList());
        if (!more.equals(tip.getText())) tip.setText(more);
        Tooltip wanted = more.isEmpty() ? null : tip;
        if (label.getTooltip() != wanted) label.setTooltip(wanted);
    }

    // ── Room ───────────────────────────────────────────────────

    @Override protected double computePrefWidth(double height) {
        return snappedLeftInset() + TextWidths.of(all(), label.getFont()) + snappedRightInset();
    }

    @Override protected double computePrefHeight(double width) {
        double inside = (width < 0 ? prefWidth(-1) : width) - snappedLeftInset() - snappedRightInset();
        double height = fit(inside).height();
        return snappedTopInset() + (Math.abs(inside - wide) < 0.5 ? Math.max(tall, height) : height) + snappedBottomInset();
    }

    @Override protected void layoutChildren() {
        double inside = getWidth() - snappedLeftInset() - snappedRightInset();
        Fit now = fit(inside);
        tall = Math.abs(inside - wide) < 0.5 ? Math.max(tall, now.height()) : now.height();
        wide = inside;
        write(now.text());
        super.layoutChildren();
    }

    /** As many sentences as have room, the most important ones first; that one is there in any case. */
    private Fit fit(double width) {
        if (fit.at(width)) return fit;
        RULER.setFont(label.getFont());
        RULER.setWrappingWidth(0);
        RULER.setText("X");
        double line = RULER.getLayoutBounds().getHeight();
        RULER.setWrappingWidth(Math.max(1, width));
        for (int count = sentences.size(); ; count--) {
            String text = String.join(" ", sentences.subList(0, count));
            RULER.setText(text);
            double height = text.isEmpty() ? 0 : RULER.getLayoutBounds().getHeight();
            // JavaFX measures the same line a little higher once it has been on screen, so the lines are counted.
            long lines = Math.round(height / line);
            if (count <= 1 || lines <= most) return fit = new Fit(width, text, Math.max(lines * Math.ceil(line), Math.ceil(height)));
        }
    }
}
