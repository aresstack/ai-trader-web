package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.BriefingCard;
import javafx.geometry.Orientation;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DataFormat;
import javafx.scene.input.DragEvent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Lays the cards out in as many columns as fit, in the user's order: each card goes to the column that is shortest so
 * far. Which column that is depends on the usual heights of the cards and not on what they show at the moment, so
 * nothing jumps while the page fills. All columns end at the same height as long as there is room to spare.
 *
 * <p>A card is moved by dragging its title; a line shows where it will go.
 */
final class CardGrid extends Region {
    private static final DataFormat CARD = new DataFormat("aitrader/briefing-card");
    static final double GAP = 8;
    private static final double[] COLUMNS_FROM = {0, 620, 960, 1420};
    /** How much taller than needed a card is made at most, to let the columns end alike. */
    private static final double MOST_EXTRA = 24;

    private final Region dropLine = new Region();
    private final BiConsumer<BriefingCard, BriefingCard> moved;
    private List<Card> cards = List.of();

    /** Where a dragged card would go: before this card, or null for the end, and the card the line stands at. */
    private record Drop(BriefingCard before, Card at, boolean above) {
    }

    /** @param moved gets the dragged card and the one it is put before, null for the end */
    CardGrid(BiConsumer<BriefingCard, BriefingCard> moved) {
        this.moved = moved;
        getStyleClass().add("card-grid");
        dropLine.getStyleClass().add("drop-line");
        dropLine.setManaged(false);
        dropLine.setVisible(false);
        setOnDragOver(event -> {
            Drop drop = drop(event);
            if (drop != null) event.acceptTransferModes(TransferMode.MOVE);
            mark(drop);
            event.consume();
        });
        setOnDragExited(event -> mark(null));
        setOnDragDropped(event -> {
            Drop drop = drop(event);
            mark(null);
            if (drop != null) BriefingCard.named((String) event.getDragboard().getContent(CARD)).ifPresent(card -> {
                if (card != drop.before()) moved.accept(card, drop.before());
            });
            event.setDropCompleted(drop != null);
            event.consume();
        });
    }

    /** The cards in the order they are read. */
    void show(List<Card> next) {
        if (next.equals(cards)) return;
        cards = List.copyOf(next);
        cards.forEach(this::movable);
        getChildren().setAll(cards);
        getChildren().add(dropLine);
        requestLayout();
    }

    private void movable(Card card) {
        card.handle().setOnDragDetected(event -> {
            Dragboard board = card.handle().startDragAndDrop(TransferMode.MOVE);
            ClipboardContent content = new ClipboardContent();
            content.put(CARD, card.kind().name());
            board.setContent(content);
            board.setDragView(card.handle().snapshot(null, null));
            event.consume();
        });
    }

    private Drop drop(DragEvent event) {
        if (!event.getDragboard().hasContent(CARD) || cards.isEmpty()) return null;
        for (Card card : cards) {
            if (event.getX() < card.getLayoutX() || event.getX() > card.getLayoutX() + card.getWidth() + GAP) continue;
            if (event.getY() < card.getLayoutY() || event.getY() > card.getLayoutY() + card.getHeight() + GAP) continue;
            boolean above = event.getY() < card.getLayoutY() + card.getHeight() / 2;
            int next = cards.indexOf(card) + 1;
            return new Drop(above ? card.kind() : next < cards.size() ? cards.get(next).kind() : null, card, above);
        }
        return new Drop(null, cards.getLast(), false);
    }

    private void mark(Drop drop) {
        dropLine.setVisible(drop != null);
        if (drop == null) return;
        Card at = drop.at();
        double y = drop.above() ? at.getLayoutY() - GAP / 2 - 1 : at.getLayoutY() + at.getHeight() + GAP / 2 - 1;
        dropLine.resizeRelocate(at.getLayoutX(), Math.max(0, y), at.getWidth(), 2);
    }

    // ── Layout ────────────────────────────────────────────────

    static int columns(double width) {
        int columns = 1;
        for (int i = 1; i < COLUMNS_FROM.length; i++) if (width >= COLUMNS_FROM[i]) columns = i + 1;
        return columns;
    }

    /** As many columns as the page is wide enough for, and no more than leave every card the room it needs. */
    static int columns(double width, List<Card> cards) {
        double least = cards.stream().mapToDouble(Card::leastWidth).max().orElse(0);
        int fitting = (int) Math.floor((width + GAP) / (least + GAP));
        return Math.max(1, Math.min(Math.min(columns(width), fitting), cards.size()));
    }

    static List<List<Card>> shared(List<Card> cards, int count) {
        List<List<Card>> columns = new ArrayList<>();
        double[] heights = new double[count];
        for (int i = 0; i < count; i++) columns.add(new ArrayList<>());
        for (Card card : cards) {
            int shortest = 0;
            for (int i = 1; i < count; i++) if (heights[i] < heights[shortest] - 1) shortest = i;
            columns.get(shortest).add(card);
            heights[shortest] += card.usualHeight() + GAP;
        }
        return columns;
    }

    private double inside(double width) {
        return width - snappedLeftInset() - snappedRightInset();
    }

    private static double columnWidth(double inside, int count) {
        return Math.floor((inside - GAP * (count - 1)) / count);
    }

    private static double height(List<Card> column, double width) {
        double height = GAP * Math.max(0, column.size() - 1);
        for (Card card : column) height += Math.ceil(card.prefHeight(width));
        return height;
    }

    /**
     * Shares out what is left below a column, so that columns of nearly the same height end alike. No card grows into a
     * half empty box, and one that has nothing to say stays small.
     */
    private static double[] extra(List<Card> column, double spare) {
        double[] extra = new double[column.size()];
        List<Integer> takers = new ArrayList<>();
        for (int i = 0; i < extra.length; i++) if (!column.get(i).quiet()) takers.add(i);
        for (int k = 0; k < takers.size(); k++) {
            double share = Math.min(MOST_EXTRA, Math.floor(spare / (takers.size() - k)));
            extra[takers.get(k)] = share;
            spare -= share;
        }
        return extra;
    }

    @Override public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override protected double computePrefHeight(double width) {
        if (cards.isEmpty()) return snappedTopInset() + snappedBottomInset();
        double inside = inside(width > 0 ? width : getWidth());
        int count = columns(inside, cards);
        double each = columnWidth(inside, count);
        return shared(cards, count).stream().mapToDouble(column -> height(column, each)).max().orElse(0) + snappedTopInset() + snappedBottomInset();
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    @Override protected void layoutChildren() {
        double inside = inside(getWidth());
        List<List<Card>> columns = shared(cards, columns(inside, cards));
        double width = columnWidth(inside, columns.size());
        double tallest = columns.stream().mapToDouble(column -> height(column, width)).max().orElse(0);
        double x = snappedLeftInset();
        for (List<Card> column : columns) {
            double[] extra = extra(column, Math.max(0, tallest - height(column, width)));
            double y = snappedTopInset();
            for (int i = 0; i < column.size(); i++) {
                Card card = column.get(i);
                double height = Math.ceil(card.prefHeight(width)) + extra[i];
                card.resizeRelocate(snapPositionX(x), snapPositionY(y), width, snapSizeY(height));
                y += height + GAP;
            }
            x += width + GAP;
        }
    }
}
