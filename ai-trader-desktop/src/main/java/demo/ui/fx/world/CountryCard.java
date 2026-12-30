package demo.ui.fx.world;

import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.HoverIntent;
import demo.ui.fx.ui.IconButton;
import javafx.animation.Animation;
import javafx.animation.Interpolator;
import javafx.animation.RotateTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Arc;
import javafx.scene.shape.ArcType;
import javafx.scene.shape.Circle;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The card of the chosen country on the globe: its name with the arrow that folds the card up, and below it what is known
 * about the country. In a small window it says only the most important, and the mouse resting on it shows it whole.
 *
 * <p>What it is to show is compared with what it shows before anything is touched: a line that stays keeps its node, one
 * of the same kind in the same place takes the new text, and only the rest is built. The card is never empty in between.
 */
final class CountryCard extends VBox {
    /** One line of the card as plain values; two lines that are equal look the same. */
    sealed interface Line {
        /** What a click on the line opens, told to whoever listens; empty for a line that only says something. */
        default String id() {
            return "";
        }
    }

    /** The small title above lines that belong together. @param about more about them, for its tooltip; empty for nothing */
    record Heading(String text, String about) implements Line {
    }

    record Note(String text) implements Line {
    }

    /** A trading place. @param time the time of day there */
    record Place(String name, String session, String time, Color dot) implements Line {
    }

    /** @param note smaller second line; empty for none */
    record Row(String text, String note, String id) implements Line {
        Row(String text, String note) {
            this(text, note, "");
        }
    }

    /**
     * Something with its weight, an industry of the country.
     *
     * @param icon   path of its sign; empty for none
     * @param fill   length of the bar, 0 to 1
     * @param strong what stands out here, or what the user has chosen
     * @param about  how the weight comes about, for the tooltip
     */
    record Bar(String icon, String text, String value, double fill, boolean strong, String about, String id) implements Line {
    }

    /**
     * A company on one line.
     *
     * @param detail    what it does; gives way where there is no room
     * @param move      what its share did today; empty when that is not known
     * @param direction 1 up, -1 down, 0 neither
     */
    record Share(String name, String detail, String move, int direction, String about, String id) implements Line {
    }

    /** Lines that belong together. @param about more about them for the tooltip of the heading */
    record Section(String heading, String about, List<? extends Line> lines) {
        Section(String heading, List<? extends Line> lines) {
            this(heading, "", lines);
        }
    }

    /** Smaller than this the card says only the most important, so the globe itself stays in sight. */
    private static final double ROOM = 700, HEIGHT = 260;
    private static final double WIDTH = 300, LEAST = 150;
    private static final String FOLD = "Zuklappen, damit die Kugel frei ist", UNFOLD = "Aufklappen";

    private final Runnable changed;
    private final Label title = new Label();
    private final IconButton arrow = new IconButton(Icons.CHEVRON_UP, FOLD);
    private final VBox rows = new VBox(6);
    private final ScrollPane body = new ScrollPane(rows) {
        // Asked for its height without a width, it would answer for lines that do not wrap.
        @Override protected double computePrefHeight(double width) {
            double inner = CountryCard.this.getPrefWidth() - CountryCard.this.snappedLeftInset() - CountryCard.this.snappedRightInset();
            return Math.ceil(rows.prefHeight(inner > 0 ? inner : -1));
        }
    };
    /** While the card is folded, or says only the most important, the mouse resting on it shows it whole. */
    private final HoverIntent peek = new HoverIntent(this::fit, this::fit);
    /** The user has folded the card up; it stays so for every other country until the user opens it. */
    private boolean folded;
    private boolean brief;
    private double globeWidth, globeHeight;
    private Consumer<Boolean> onFold = value -> {
    };
    private Consumer<String> onRow = id -> {
    };
    /** What it shows, line by line, and what shows it. */
    private List<Line> shown = List.of();
    private List<Strip> strips = List.of();

    /** @param changed the card got another size or place, or may say more or less than before */
    CountryCard(Runnable changed) {
        super(2);
        this.changed = changed;
        title.getStyleClass().add("globe-card-title");
        title.setWrapText(true);
        title.setMinWidth(0);
        title.setMinHeight(USE_PREF_SIZE);
        title.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(title, Priority.ALWAYS);
        HBox head = new HBox(6, title, arrow);
        head.setAlignment(Pos.TOP_LEFT);
        AdvisorMay.press(arrow).setOnAction(event -> {
            fold(!folded);
            onFold.accept(folded);
        });
        body.getStyleClass().add("globe-card-body");
        body.setFitToWidth(true);
        body.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        body.setFocusTraversable(false);
        body.setMinHeight(0);
        getChildren().addAll(head, body);
        getStyleClass().addAll("globe-hud", "globe-card");
        setPrefWidth(WIDTH);
        setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
        setVisible(false);
        setManaged(false);
        peek.opens(this);
        rows.setOnMouseClicked(event -> {
            if (event.getButton() != MouseButton.PRIMARY || !event.isStillSincePress()) return;
            for (Node node = event.getPickResult().getIntersectedNode(); node != null && node != rows; node = node.getParent()) {
                if (!node.getStyleClass().contains("globe-card-link")) continue;
                onRow.accept((String) node.getUserData());
                return;
            }
        });
    }

    /** Told when the user folds the card up or opens it. */
    void onFold(Consumer<Boolean> listener) {
        onFold = listener;
    }

    /** Told the id of a line the user has clicked. */
    void onRow(Consumer<String> listener) {
        onRow = listener;
    }

    /** Folds the card up to its name, or opens it for good; without telling who listens. */
    void fold(boolean wanted) {
        folded = wanted;
        arrow.setIcon(wanted ? Icons.CHEVRON_DOWN : Icons.CHEVRON_UP);
        arrow.setTooltipText(wanted ? UNFOLD : FOLD);
        // The mouse is still on the arrow: what it has just folded up must not come back by itself.
        peek.shut();
        fit();
    }

    boolean folded() {
        return folded;
    }

    /** The globe has got another size. */
    void fit(double width, double height) {
        globeWidth = width;
        globeHeight = height;
        fit();
    }

    /** In a small window the globe comes first, so the card says less there; folded up it is as small as its name. */
    private void fit() {
        boolean open = !folded || peek.isOpen();
        boolean less = brief();
        boolean narrow = globeWidth > 0 && globeWidth < ROOM;
        double edge = narrow ? 6 : GlobeView.EDGE;
        double width = open && !less ? Math.max(LEAST, Math.min(WIDTH, globeWidth - 2 * edge)) : USE_COMPUTED_SIZE;
        Insets margin = new Insets(edge);
        if (body.isManaged() == open && getPrefWidth() == width && brief == less && margin.equals(StackPane.getMargin(this))) return;
        body.setVisible(open);
        body.setManaged(open);
        brief = less;
        setPrefWidth(width);
        StackPane.setMargin(this, margin);
        changed.run();
    }

    /** There is only room for the most important, unless the mouse rests on the card. */
    boolean brief() {
        return globeWidth > 0 && globeHeight > 0 && (globeWidth < ROOM || globeHeight < HEIGHT) && !peek.isOpen();
    }

    /** No country is chosen. */
    void clear() {
        if (!isVisible()) return;
        setVisible(false);
        setManaged(false);
    }

    void show(String name, List<Line> lines) {
        if (!name.equals(title.getText())) title.setText(name);
        if (!lines.equals(shown)) {
            List<Strip> next = new ArrayList<>();
            boolean[] used = new boolean[strips.size()];
            for (int row = 0; row < lines.size(); row++) next.add(strip(lines, row, used));
            List<Region> nodes = next.stream().map(Strip::node).toList();
            // All lines change places in one step; where every line stays or only takes another text nothing moves.
            if (!rows.getChildren().equals(nodes)) rows.getChildren().setAll(nodes);
            strips = next;
            shown = List.copyOf(lines);
        }
        if (isVisible()) return;
        setVisible(true);
        setManaged(true);
    }

    /** What shows a line: its old node, one of the same kind in the same place, or a new one. */
    private Strip strip(List<Line> lines, int row, boolean[] used) {
        Line line = lines.get(row);
        for (int old = 0; old < shown.size(); old++) {
            if (used[old] || !shown.get(old).equals(line)) continue;
            used[old] = true;
            return strips.get(old);
        }
        if (row < shown.size() && !used[row] && strips.get(row).fits(line) && !lines.contains(shown.get(row))) {
            used[row] = true;
            strips.get(row).put(line);
            return strips.get(row);
        }
        Strip built = switch (line) {
            case Heading heading -> new Words(true);
            case Note note -> new Words(false);
            case Place place -> new PlaceStrip();
            case Row text -> new RowStrip(!text.note().isEmpty());
            case Bar bar -> new BarStrip();
            case Share share -> new ShareStrip();
        };
        built.put(line);
        return built;
    }

    // ── How the lines look ──────────────────────────────────────

    /** What stands in the card for one line; it can take another line of its kind. */
    private abstract static class Strip {
        abstract Region node();

        abstract boolean fits(Line line);

        abstract void put(Line line);

        /** A line that opens something looks like it, and says what when it was clicked. */
        final void link(String id) {
            Node node = node();
            node.setUserData(id);
            if (id.isEmpty()) node.getStyleClass().remove("globe-card-link");
            else if (!node.getStyleClass().contains("globe-card-link")) node.getStyleClass().add("globe-card-link");
        }
    }

    private static final class Words extends Strip {
        private final boolean heading;
        private final Label text;
        private final Hint hint;

        Words(boolean heading) {
            this.heading = heading;
            text = label(heading ? "globe-card-heading" : "globe-card-note", !heading);
            hint = new Hint(text);
        }

        @Override Region node() {
            return text;
        }

        @Override boolean fits(Line line) {
            return heading ? line instanceof Heading : line instanceof Note;
        }

        @Override void put(Line line) {
            write(text, line instanceof Heading title ? title.text() : ((Note) line).text());
            hint.say(line instanceof Heading title ? title.about() : "");
        }
    }

    private static final class PlaceStrip extends Strip {
        private final Label name = label("globe-card-place", false);
        private final Label session = label("globe-card-session", true);
        private final Label time = label("globe-card-note", true);
        private final Circle dot = new Circle(4);
        private final VBox box = lines(name, session, time);

        PlaceStrip() {
            name.setGraphic(dot);
            name.setGraphicTextGap(7);
        }

        @Override Region node() {
            return box;
        }

        @Override boolean fits(Line line) {
            return line instanceof Place;
        }

        @Override void put(Line line) {
            Place place = (Place) line;
            name.setText(place.name());
            write(session, place.session());
            write(time, place.time());
            if (!place.dot().equals(dot.getFill())) dot.setFill(place.dot());
        }
    }

    private static final class RowStrip extends Strip {
        private final Label text = label("globe-card-headline", true);
        private final Label note;
        private final VBox box;

        RowStrip(boolean two) {
            note = two ? label("globe-card-note", true) : null;
            box = two ? lines(text, note) : lines(text);
        }

        @Override Region node() {
            return box;
        }

        @Override boolean fits(Line line) {
            return line instanceof Row row && row.note().isEmpty() == (note == null);
        }

        @Override void put(Line line) {
            Row row = (Row) line;
            write(text, row.text());
            if (note != null) write(note, row.note());
            link(row.id());
        }
    }

    private static final class BarStrip extends Strip {
        private static final double TRACK = 48, SIGN = 13;
        private final StackPane sign = new StackPane();
        private final Label name = label("globe-card-headline", false);
        private final Region bar = new Region();
        private final Label value = label("globe-card-value", false);
        private final HBox box;
        private final Hint hint;
        private String icon = "";

        BarStrip() {
            sign.setMinWidth(SIGN + 3);
            sign.setPrefWidth(SIGN + 3);
            name.setMinWidth(0);
            name.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(name, Priority.ALWAYS);
            bar.getStyleClass().add("globe-card-bar");
            bar.setMinHeight(5);
            bar.setMaxHeight(5);
            HBox track = new HBox(bar);
            track.setAlignment(Pos.CENTER_LEFT);
            track.setMinWidth(TRACK);
            track.setPrefWidth(TRACK);
            value.setMinWidth(36);
            value.setAlignment(Pos.CENTER_RIGHT);
            box = new HBox(5, sign, name, track, value);
            box.setAlignment(Pos.CENTER_LEFT);
            box.getStyleClass().add("globe-card-line");
            hint = new Hint(box);
        }

        @Override Region node() {
            return box;
        }

        @Override boolean fits(Line line) {
            return line instanceof Bar;
        }

        @Override void put(Line line) {
            Bar shown = (Bar) line;
            if (!shown.icon().equals(icon)) {
                icon = shown.icon();
                if (icon.isEmpty()) sign.getChildren().clear();
                else sign.getChildren().setAll(Icons.of(icon, SIGN));
            }
            name.setText(shown.text());
            value.setText(shown.value());
            double width = Math.max(1.5, TRACK * Math.min(1, shown.fill()));
            bar.setMinWidth(width);
            bar.setPrefWidth(width);
            bar.setMaxWidth(width);
            box.getStyleClass().remove("strong");
            if (shown.strong()) box.getStyleClass().add("strong");
            hint.say(shown.about());
            link(shown.id());
        }
    }

    private static final class ShareStrip extends Strip {
        private final Label name = label("globe-card-headline", false);
        private final Label detail = label("globe-card-note", false);
        private final Label move = label("globe-card-value", false);
        private final HBox box;
        private final Hint hint;

        ShareStrip() {
            name.setMinWidth(USE_PREF_SIZE);
            detail.setMinWidth(0);
            detail.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(detail, Priority.ALWAYS);
            move.setMinWidth(USE_PREF_SIZE);
            box = new HBox(6, name, detail, move);
            box.setAlignment(Pos.BASELINE_LEFT);
            box.getStyleClass().add("globe-card-line");
            hint = new Hint(box);
        }

        @Override Region node() {
            return box;
        }

        @Override boolean fits(Line line) {
            return line instanceof Share;
        }

        @Override void put(Line line) {
            Share share = (Share) line;
            name.setText(share.name());
            detail.setText(share.detail());
            move.setText(share.move());
            move.getStyleClass().removeAll("up", "down");
            if (share.direction() != 0) move.getStyleClass().add(share.direction() > 0 ? "up" : "down");
            hint.say(share.about());
            link(share.id());
        }
    }

    /** The tooltip of a line that has more to say; without a text there is none. */
    private static final class Hint {
        private final Node owner;
        private Tooltip tooltip;

        Hint(Node owner) {
            this.owner = owner;
        }

        void say(String text) {
            if (text.isEmpty()) {
                if (tooltip != null) Tooltip.uninstall(owner, tooltip);
                tooltip = null;
                return;
            }
            if (tooltip == null) {
                tooltip = new Tooltip();
                tooltip.setWrapText(true);
                tooltip.setMaxWidth(340);
                Tooltip.install(owner, tooltip);
            }
            tooltip.setText(text);
        }
    }

    private static VBox lines(Label... labels) {
        VBox box = new VBox(1, labels);
        box.getStyleClass().add("globe-card-row");
        return box;
    }

    // ── Something is still being read ───────────────────────────

    /** How a line of the card ends that only says that something is still being read. */
    static final String WAITING = "geladen …";
    private static final String TURNING = "globe-waiting-sign";

    private static Label label(String styleClass, boolean wrap) {
        Label label = new Label();
        label.getStyleClass().add(styleClass);
        label.setWrapText(wrap);
        // A line may stand in the card before it is in a window; its sign turns only while it is shown.
        label.sceneProperty().addListener((observable, before, scene) -> {
            if (label.getProperties().get(TURNING) instanceof Animation turning) {
                if (scene == null) turning.stop();
                else turning.play();
            }
        });
        return label;
    }

    /** Only what differs is touched. A number and its unit stay on one line. */
    private static void write(Label label, String wanted) {
        String text = wanted.replace(" %", "\u00a0%");
        if (text.equals(label.getText())) return;
        label.setText(text);
        showWaiting(label);
    }

    /**
     * A line that says something is still being read gets a small turning sign before its text, so that it
     * is plain that the program is at work; any other text takes the sign away again and stops it.
     */
    private static void showWaiting(Label label) {
        boolean waiting = label.getText().endsWith(WAITING);
        Object turning = label.getProperties().get(TURNING);
        if (waiting == (turning != null)) return;
        if (!waiting) {
            ((Animation) turning).stop();
            label.getProperties().remove(TURNING);
            label.setGraphic(null);
            return;
        }
        Arc arc = new Arc(0, 0, 4.5, 4.5, 0, 270);
        arc.setType(ArcType.OPEN);
        arc.setFill(null);
        arc.setStrokeWidth(1.5);
        arc.getStyleClass().add("globe-waiting");
        // The arc alone would wobble while turning, because its bounds are not round; the unseen circle holds them.
        Circle hold = new Circle(5.5, Color.TRANSPARENT);
        Group sign = new Group(hold, arc);
        RotateTransition turn = new RotateTransition(Duration.millis(900), arc);
        turn.setByAngle(360);
        turn.setInterpolator(Interpolator.LINEAR);
        turn.setCycleCount(Animation.INDEFINITE);
        label.setGraphic(sign);
        label.setGraphicTextGap(6);
        label.getProperties().put(TURNING, turn);
        if (label.getScene() != null) turn.play();
    }
}
