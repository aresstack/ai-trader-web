package demo.ui.fx.panel;

import com.aresstack.aitrader.application.depth.DepthPicture;
import com.aresstack.aitrader.application.depth.DepthPicture.Step;
import com.aresstack.aitrader.application.depth.DepthText;
import com.aresstack.aitrader.application.exchanges.QuoteText;
import com.aresstack.aitrader.domain.depth.BookSide;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.ui.StyleSwitch;
import javafx.geometry.BoundingBox;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;

import java.math.BigDecimal;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * The order book as a picture: buyers on the left, sellers on the right, their best prices beside each other in the middle.
 * A bar behind every number of pieces shows how much waits at that price, and a large order stands out. As many prices are
 * shown as the window has room for, the best ones first; what is switched on beside them leaves before anything is cut.
 */
final class DepthLadder extends Region implements Presentable {
    /** Lower than this a line cannot be read, higher than the other it looks lost. */
    private static final double LOW = 20, HIGH = 28, HEAD = 18, PAD = 9, GAP = 7, BAR = 54;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    /** What a line can say beside price and pieces; the last one leaves first where it gets tight. */
    enum Extra {
        SUM("Summe", "So viele Stück gibt es vom besten Preis bis zu diesem."),
        ORDERS("Aufträge", "So viele Aufträge warten zu diesem Preis."),
        TIME("Zeit", "Wann sich an diesem Preis zuletzt etwas geändert hat.");

        private final String caption, explained;

        Extra(String caption, String explained) {
            this.caption = caption;
            this.explained = explained;
        }

        String caption() {
            return caption;
        }

        private String text(Step step, ZoneId zone) {
            return switch (this) {
                case SUM -> QuoteText.volume(step.sum());
                case ORDERS -> step.orders().isPresent() ? QuoteText.pieces(BigDecimal.valueOf(step.orders().getAsInt())) : "";
                case TIME -> step.time().map(time -> DepthLadder.TIME.format(time.atZone(zone))).orElse("");
            };
        }
    }

    private final ZoneId zone;
    private final Map<BookSide, List<Line>> lines = new EnumMap<>(BookSide.class);
    private final Map<BookSide, Line> heads = new EnumMap<>(BookSide.class);
    private final Map<BookSide, Label> nobody = new EnumMap<>(BookSide.class);
    private final Region middle = new Region();
    private final Set<Extra> wanted = EnumSet.noneOf(Extra.class);
    private Set<Extra> fitting = EnumSet.noneOf(Extra.class);
    private final Map<Extra, Double> extraWidths = new EnumMap<>(Extra.class);
    private double priceWidth, barWidth;
    private DepthPicture picture;
    private String currency = "EUR";
    private Consumer<Step> onPrice = step -> { };
    private Step clicked, pointed;

    DepthLadder(ZoneId zone, ContextMenu menu) {
        this.zone = zone;
        setId("market-depth");
        setAccessibleText("Orderbuch");
        getStyleClass().add("depth-ladder");
        middle.getStyleClass().add("depth-middle");
        getChildren().add(middle);
        for (BookSide side : BookSide.values()) {
            Line head = new Line(side, true);
            head.price.setText(side.label());
            head.size.setText("Stück");
            for (Extra extra : Extra.values()) {
                head.extras.get(extra).setText(extra.caption);
                head.extras.get(extra).setTooltip(new Tooltip(extra.explained));
            }
            heads.put(side, head);
            lines.put(side, new ArrayList<>());
            Label none = new Label(side == BookSide.BID ? "Gerade kauft hier niemand." : "Gerade verkauft hier niemand.");
            none.getStyleClass().add("caption");
            none.setVisible(false);
            nobody.put(side, none);
            getChildren().addAll(head, none);
        }
        setOnContextMenuRequested(event -> {
            menu.show(this, event.getScreenX(), event.getScreenY());
            event.consume();
        });
        // The line under the mouse says so itself, right after this.
        addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            menu.hide();
            clicked = null;
        });
    }

    /** A click on a price; never called for orders without a limit. */
    void setOnPrice(Consumer<Step> handler) {
        onPrice = handler;
    }

    /** The step under the last right click; empty when it was beside all of them. */
    Optional<Step> clicked() {
        return Optional.ofNullable(clicked);
    }

    void want(Set<Extra> extras) {
        if (wanted.equals(extras)) return;
        wanted.clear();
        wanted.addAll(extras);
        requestLayout();
    }

    DepthPicture picture() {
        return picture;
    }

    /**
     * @param hint what a click does and what else belongs to a step, for its tooltip
     * @param mark what of the user's own stands at a step's price, e.g. an order or an alarm; empty when nothing does
     */
    void show(DepthPicture book, String currency, Function<Step, String> hint, Function<Step, Optional<String>> mark) {
        picture = book;
        this.currency = currency;
        // All prices of the book stand below each other, so they have the same number of decimals.
        int decimals = QuoteText.decimals(Stream.concat(book.bids().stream(), book.asks().stream()).flatMap(step -> step.price().stream()).toList());
        for (BookSide side : BookSide.values()) {
            List<Step> steps = book.side(side);
            List<Line> shown = lines.get(side);
            while (shown.size() < steps.size()) {
                Line line = new Line(side, false);
                shown.add(line);
                getChildren().add(line);
            }
            for (int k = 0; k < shown.size(); k++) shown.get(k).show(k < steps.size() ? steps.get(k) : null, decimals, hint, mark);
            nobody.get(side).setVisible(steps.isEmpty());
        }
        requestLayout();
    }

    @Override protected void layoutChildren() {
        double left = snappedLeftInset(), top = snappedTopInset(), width = getWidth() - left - snappedRightInset(), height = getHeight() - top - snappedBottomInset();
        double half = Math.floor((width - 1) / 2);
        int deep = picture == null ? 0 : Math.max(picture.bids().size(), picture.asks().size());
        int count = Math.max(1, Math.min(deep, (int) Math.floor((height - HEAD) / LOW)));
        double tall = Math.max(LOW, Math.min(HIGH, Math.floor((height - HEAD) / count)));
        measure(half);
        middle.resizeRelocate(left + half, top, 1, HEAD + (picture == null ? 0 : count * tall));
        for (BookSide side : BookSide.values()) {
            double x = side == BookSide.BID ? left : left + half + 1;
            heads.get(side).resizeRelocate(x, top, half, HEAD);
            List<Line> shown = lines.get(side);
            for (int k = 0; k < shown.size(); k++) {
                Line line = shown.get(k);
                line.setVisible(line.step != null && k < count);
                line.resizeRelocate(x, top + HEAD + k * tall, half, tall);
                line.requestLayout();
            }
            heads.get(side).requestLayout();
            Label none = nobody.get(side);
            double wide = Math.min(half, none.prefWidth(-1));
            none.resizeRelocate(snapPositionX(x + (half - wide) / 2), top + HEAD + 4, wide, none.prefHeight(-1));
        }
    }

    /** Both sides share the same widths, so that the picture stays mirrored. */
    private void measure(double half) {
        priceWidth = widest(line -> line.price);
        extraWidths.clear();
        double free = half - PAD - priceWidth - GAP - PAD - BAR;
        Set<Extra> fits = EnumSet.noneOf(Extra.class);
        for (Extra extra : Extra.values()) {
            if (!wanted.contains(extra)) continue;
            double needed = widest(line -> line.extras.get(extra)) + GAP + 3;
            if (needed > free) break;
            free -= needed;
            extraWidths.put(extra, needed - GAP - 3);
            fits.add(extra);
        }
        fitting = fits;
        barWidth = Math.max(0, free + BAR);
    }

    private double widest(Function<Line, Label> of) {
        return Stream.concat(heads.values().stream(), lines.values().stream().flatMap(List::stream).filter(line -> line.step != null))
                .mapToDouble(line -> Math.ceil(of.apply(line).prefWidth(-1))).max().orElse(0);
    }

    @Override protected double computePrefHeight(double width) {
        return HEAD + 10 * LOW;
    }

    @Override protected double computePrefWidth(double height) {
        return 420;
    }

    @Override protected double computeMinHeight(double width) {
        return HEAD + LOW;
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    /** One side of one line, laid out from the middle of the window outwards. */
    private final class Line extends Region {
        private final BookSide side;
        private final Label price = new Label(), size = new Label();
        private final Region bar = new Region(), own = new Region();
        private final Map<Extra, Label> extras = new EnumMap<>(Extra.class);
        private final Tooltip tip = new Tooltip();
        private Step step;

        private Line(BookSide side, boolean head) {
            this.side = side;
            getStyleClass().add(head ? "depth-head" : "depth-line");
            bar.getStyleClass().add("depth-bar");
            own.getStyleClass().add("depth-own");
            own.setVisible(false);
            price.getStyleClass().add("depth-price");
            price.setAlignment(Pos.CENTER_RIGHT);
            for (Extra extra : Extra.values()) {
                Label label = new Label();
                label.setAlignment(Pos.CENTER_RIGHT);
                label.getStyleClass().add("depth-extra");
                extras.put(extra, label);
            }
            if (head) {
                getChildren().addAll(price, size);
                for (Label label : Stream.concat(Stream.of(price, size), extras.values().stream()).toList()) label.getStyleClass().add("caption");
            } else {
                getChildren().addAll(bar, own, price, size);
                Tooltip.install(this, tip);
                setOnMouseClicked(event -> {
                    if (event.getButton() == MouseButton.PRIMARY && event.isStillSincePress() && step != null && step.price().isPresent()) onPrice.accept(step);
                });
                setOnMousePressed(event -> clicked = step);
            }
            getChildren().addAll(extras.values());
        }

        private void show(Step now, int decimals, Function<Step, String> hint, Function<Step, Optional<String>> mark) {
            step = now;
            if (now == null) return;
            price.setText(now.price().map(value -> QuoteText.price(value, decimals)).orElse(DepthText.NO_LIMIT));
            size.setText(QuoteText.volume(now.size()));
            extras.forEach((extra, label) -> label.setText(extra.text(now, zone)));
            StyleSwitch.set(this, "depth-large", now.large());
            Optional<String> belongs = mark.apply(now);
            own.setVisible(belongs.isPresent());
            tip.setText(belongs.map(text -> text + "\n").orElse("") + hint.apply(now));
            setCursor(now.price().isPresent() ? Cursor.HAND : Cursor.DEFAULT);
        }

        @Override protected void layoutChildren() {
            double height = getHeight(), at = PAD;
            place(own, 2, 5, 5, (height - 5) / 2);
            place(price, at, priceWidth);
            at += priceWidth + GAP;
            double length = step == null ? 0 : Math.max(2, snapSizeX(barWidth * step.share()));
            place(bar, at, length, height - 4, 2);
            size.setAlignment(side == BookSide.BID ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
            place(size, at + 5, Math.max(0, barWidth - 5));
            at += barWidth;
            for (Extra extra : Extra.values()) {
                Label label = extras.get(extra);
                boolean fits = fitting.contains(extra);
                label.setVisible(fits);
                if (!fits) continue;
                at += GAP + 3;
                place(label, at, extraWidths.get(extra));
                at += extraWidths.get(extra);
            }
        }

        private void place(Label label, double from, double width) {
            place(label, from, width, getHeight(), 0);
        }

        /** @param from distance from the middle of the window */
        private void place(Region node, double from, double width, double height, double y) {
            node.resizeRelocate(snapPositionX(side == BookSide.ASK ? from : getWidth() - from - width), snapPositionY(y), width, height);
        }
    }

    // ── For the advisors ───────────────────────────────────────

    @Override public String heading() {
        return "Orderbuch: was zu welchem Preis wartet";
    }

    @Override public List<Item> items() {
        return lines.values().stream().flatMap(List::stream).filter(line -> line.step != null && line.isVisible())
                .map(line -> new Item(id(line.step), DepthText.step(line.step, currency))).toList();
    }

    private static String id(Step step) {
        return step.side() + "-" + step.price().map(price -> price.stripTrailingZeros().toPlainString()).orElse("market");
    }

    @Override public Optional<Spot> show(String id) {
        release();
        return lines.values().stream().flatMap(List::stream).filter(line -> line.step != null && line.isVisible() && id(line.step).equals(id)).findFirst().map(line -> {
            pointed = line.step;
            line.getStyleClass().add("depth-pointed");
            return new Spot(line, () -> line.isVisible() ? new BoundingBox(0, 0, line.getWidth(), line.getHeight()) : null);
        });
    }

    @Override public void release() {
        if (pointed == null) return;
        pointed = null;
        lines.values().stream().flatMap(List::stream).forEach(line -> line.getStyleClass().remove("depth-pointed"));
    }
}
