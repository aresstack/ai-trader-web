package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.news.story.NewsStory;
import com.aresstack.aitrader.application.news.story.StoryTimes;
import demo.ui.fx.research.news.StoryValues.Value;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.shape.Circle;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

/**
 * One story in the list. In a wide list it is a line: time, headline, the securities it concerns and who reported it. In
 * a narrow one the headline wraps, so it is never cut to a few words, and the rest stands below it. A dot marks what
 * came in since the user last looked, a small mark a notice the company had to publish at once.
 */
final class StoryRow extends Region {
    /** From this width on a story is one line. */
    static final double WIDE = 620;
    /** A headline longer than this many lines is cut; its tooltip and the article have the rest. */
    private static final int LINES = 3;
    private static final double SIDE = 8, DOT = 7, GAP = 8, TIME = 58, SOURCE = 116, PAD = 5;

    /** What a row needs to know beyond its story. */
    interface Voice {
        /** The headline in the language the user reads. */
        String title(NewsStory story);

        /** The headline as it was written; empty when that is what {@link #title} says. */
        String original(NewsStory story);

        boolean isNew(NewsStory story);

        List<Value> values(NewsStory story);

        void open(Value value);

        void menu(Value value, Region owner, double x, double y);

        Instant now();

        ZoneId zone();
    }

    private final Voice voice;
    private final Circle dot = new Circle(DOT / 2);
    private final Label time = new Label();
    private final Label notice = notice();
    /** The headline over several lines, and the one that ends in an ellipsis where it is too long for its line. */
    private final Label title = new Label(), line = new Label();
    private final HBox values = new HBox(10);
    private final Label source = new Label();
    private NewsStory story;
    private boolean dated;

    StoryRow(Voice voice) {
        this.voice = voice;
        getStyleClass().add("story-row");
        dot.getStyleClass().add("story-new");
        dot.setManaged(false);
        time.getStyleClass().add("story-time");
        title.getStyleClass().add("story-title");
        line.getStyleClass().add("story-title");
        title.setWrapText(true);
        title.setAlignment(Pos.TOP_LEFT);
        source.getStyleClass().add("story-source");
        values.setAlignment(Pos.CENTER_RIGHT);
        getChildren().addAll(dot, time, notice, title, line, values, source);
    }

    /** The mark of a notice a company had to publish at once. */
    static Label notice() {
        Label label = new Label("Ad hoc");
        label.getStyleClass().add("story-notice");
        label.setMinWidth(Region.USE_PREF_SIZE);
        label.setTooltip(new Tooltip("Pflichtmitteilung: Das Unternehmen musste sie sofort veröffentlichen, weil sie den Kurs bewegen kann."));
        return label;
    }

    /** @param dated true when a caption above tells the day */
    void show(NewsStory shown, boolean dated) {
        story = shown;
        this.dated = dated;
        refresh();
    }

    /** Writes everything again, e.g. because a translation came in. */
    void refresh() {
        if (story == null) return;
        dot.setVisible(voice.isNew(story));
        notice.setVisible(story.mandatory());
        time.setText(dated ? StoryTimes.clock(story.time(), story.lead().precision(), voice.zone())
                : StoryTimes.brief(story.time(), story.lead().precision(), voice.now(), voice.zone()));
        String text = voice.title(story);
        Tooltip tip = new Tooltip(tip(story, text));
        for (Label label : List.of(title, line)) {
            label.setText(text);
            label.setTooltip(tip);
        }
        List<String> publishers = story.publishers();
        source.setText((story.rumour() ? "Gerücht · " : "") + (publishers.isEmpty() ? "" : publishers.size() == 1 ? publishers.getFirst() : publishers.size() + " Quellen"));
        source.setTooltip(publishers.size() < 2 ? null : new Tooltip(String.join(", ", publishers)));
        List<Value> shown = voice.values(story);
        if (!shown.equals(values.getUserData())) {
            values.setUserData(shown);
            values.getChildren().setAll(shown.stream().map(this::value).toList());
        }
        requestLayout();
    }

    private Label value(Value value) {
        Label label = new Label(value.name());
        label.getStyleClass().add("story-value");
        label.setMinWidth(Region.USE_PREF_SIZE);
        label.setTooltip(new Tooltip("Zeigt " + value.name() + " in den verbundenen Fenstern"));
        label.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY) voice.open(value);
            // The click was for the security, not for the story.
            event.consume();
        });
        label.setOnContextMenuRequested(event -> {
            voice.menu(value, label, event.getScreenX(), event.getScreenY());
            event.consume();
        });
        return label;
    }

    private String tip(NewsStory story, String text) {
        StringBuilder tip = new StringBuilder(text);
        String original = voice.original(story);
        if (!original.isEmpty()) tip.append("\nOriginal: ").append(original);
        if (!story.reasons().isEmpty()) tip.append("\n\n").append(story.important() ? "Wichtig: " : "").append(String.join(", ", story.reasons()));
        return tip.toString();
    }

    boolean wide(double width) {
        return width >= WIDE;
    }

    @Override public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    @Override protected double computePrefWidth(double height) {
        return 0;
    }

    @Override protected double computePrefHeight(double width) {
        if (wide(width)) return Math.ceil(Math.max(line(), values.prefHeight(-1))) + 2 * PAD;
        return Math.ceil(titleHeight(narrowTitle(width))) + 2 + Math.ceil(below()) + 2 * PAD;
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected void layoutChildren() {
        double width = getWidth(), height = getHeight();
        double left = SIDE + DOT + 6;
        title.setVisible(!wide(width));
        line.setVisible(wide(width));
        if (wide(width)) {
            dot.setCenterX(SIDE + DOT / 2);
            dot.setCenterY(height / 2);
            place(time, left, TIME, height);
            place(source, width - SIDE - SOURCE, SOURCE, height);
            double room = width - SIDE - SOURCE - GAP;
            double shares = Math.min(values.prefWidth(-1), width * 0.3);
            values.setVisible(true);
            values.resizeRelocate(room - shares, 0, shares, height);
            double from = left + TIME + GAP;
            if (notice.isVisible()) {
                place(notice, from, Math.ceil(notice.prefWidth(-1)), height);
                from += Math.ceil(notice.prefWidth(-1)) + GAP;
            }
            double end = shares > 0 ? room - shares - GAP : room;
            place(line, from, Math.max(0, end - from), height);
            return;
        }
        double inner = narrowTitle(width);
        double text = Math.ceil(titleHeight(inner));
        dot.setCenterX(SIDE + DOT / 2);
        dot.setCenterY(PAD + line() / 2);
        title.resizeRelocate(left, PAD, inner, text);
        double below = Math.ceil(below());
        double y = PAD + text + 2;
        double clock = Math.ceil(time.prefWidth(-1));
        time.resizeRelocate(left, y, clock, below);
        double shares = Math.ceil(values.prefWidth(-1));
        double at = left + clock + (clock > 0 ? GAP : 0);
        if (notice.isVisible()) {
            double wide = Math.ceil(notice.prefWidth(-1)), high = Math.ceil(notice.prefHeight(-1));
            notice.resizeRelocate(at, y + Math.round((below - high) / 2), wide, high);
            at += wide + GAP;
        }
        double room = width - SIDE - at;
        // The securities say more than the name of an agency, so that one gives way first.
        boolean fits = shares > 0 && shares <= room;
        values.setVisible(fits);
        values.resizeRelocate(width - SIDE - shares, y, shares, below);
        double name = Math.max(0, fits ? room - shares - GAP : room);
        source.resizeRelocate(at, y, Math.min(Math.ceil(source.prefWidth(-1)), name), below);
    }

    private static void place(Label label, double x, double width, double height) {
        double text = Math.ceil(label.prefHeight(-1));
        label.resizeRelocate(x, Math.round((height - text) / 2), width, text);
    }

    private double narrowTitle(double width) {
        return Math.max(40, width - 2 * SIDE - DOT - 6);
    }

    /** The height of one line of the headline. */
    private double line() {
        return Math.ceil(line.prefHeight(-1));
    }

    private double below() {
        return Math.max(Math.max(time.prefHeight(-1), source.prefHeight(-1)), values.prefHeight(-1));
    }

    private double titleHeight(double width) {
        double one = title.prefHeight(Double.MAX_VALUE);
        return Math.min(title.prefHeight(width), one * LINES);
    }
}
