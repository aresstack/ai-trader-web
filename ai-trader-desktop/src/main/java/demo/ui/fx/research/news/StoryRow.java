package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.news.reaction.PriceReaction;
import com.aresstack.aitrader.application.news.story.NewsStory;
import com.aresstack.aitrader.application.news.story.StoryTimes;
import demo.ui.fx.research.news.StoryValues.Value;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;
import javafx.scene.shape.Circle;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * One story in the list. In a wide list it is a line: time, headline, the securities it concerns with what it did to their
 * price, and who reported it. In a narrow one the headline wraps, so it is never cut to a few words, and the rest stands
 * below it. A dot marks what came in since the user last looked, a small mark a notice the company had to publish at once.
 */
final class StoryRow extends Region {
    /** From this width on a story is one line. */
    static final double WIDE = 620;
    /** A headline longer than this many lines is cut; its tooltip and the article have the rest. */
    private static final int LINES = 3;
    private static final double SIDE = 8, DOT = 7, GAP = 8, TIME = 58, SOURCE = 116, PAD = 5;
    /** So much of a line the securities may take; what does not fit into it stands in the article. */
    private static final double SHARE = 0.36;

    /** What a row needs to know beyond its story. */
    interface Voice {
        /** The headline in the language the user reads. */
        String title(NewsStory story);

        /** The headline as it was written; empty when that is what {@link #title} says. */
        String original(NewsStory story);

        boolean isNew(NewsStory story);

        /** The securities it concerns, the most telling one first. */
        List<Value> values(NewsStory story);

        /** Whether the whole list is about this security, so that no row has to name it. */
        boolean own(Value value);

        /** What the price of the security made of the story; empty while nobody knows. */
        Optional<PriceReaction> reaction(NewsStory story, Value value);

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
    /** As many as a story ever had here; those the present one does not need are hidden. */
    private final List<ValueTag> tags = new ArrayList<>();
    private int valued;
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
        getChildren().addAll(dot, time, notice, title, line, source);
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
        valued = shown.size();
        while (tags.size() < valued) {
            ValueTag tag = new ValueTag(voice, true);
            tag.setVisible(false);
            tags.add(tag);
            getChildren().add(tag);
        }
        for (int k = 0; k < valued; k++) tags.get(k).show(story, shown.get(k));
        requestLayout();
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
        if (wide(width)) return Math.ceil(Math.max(line(), tagged())) + 2 * PAD;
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
            double shares = tag(room, width * SHARE, 0, height);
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
        double at = left + clock + (clock > 0 ? GAP : 0);
        if (notice.isVisible()) {
            double wide = Math.ceil(notice.prefWidth(-1)), high = Math.ceil(notice.prefHeight(-1));
            notice.resizeRelocate(at, y + Math.round((below - high) / 2), wide, high);
            at += wide + GAP;
        }
        double room = width - SIDE - at;
        // The securities say more than the name of an agency, so that one gives way first.
        double shares = tag(width - SIDE, room, y, below);
        double name = Math.max(0, shares > 0 ? room - shares - GAP : room);
        source.resizeRelocate(at, y, Math.min(Math.ceil(source.prefWidth(-1)), name), below);
    }

    /**
     * Puts as many securities as fit side by side, from the right edge on: the first one always stands there, so its
     * percentage is below that of the row above. None is ever cut.
     *
     * @return the room they take
     */
    private double tag(double right, double most, double y, double height) {
        double taken = 0;
        boolean full = false;
        for (int k = 0; k < tags.size(); k++) {
            ValueTag tag = tags.get(k);
            double width = k < valued ? Math.ceil(tag.prefWidth(-1)) : 0, next = taken + (taken > 0 ? GAP : 0) + width;
            full |= next > most;
            tag.setVisible(k < valued && !full);
            if (!tag.isVisible()) continue;
            tag.resizeRelocate(right - next, y, width, height);
            taken = next;
        }
        return taken;
    }

    private double tagged() {
        return valued == 0 ? 0 : tags.getFirst().prefHeight(-1);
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
        return Math.max(Math.max(time.prefHeight(-1), source.prefHeight(-1)), tagged());
    }

    private double titleHeight(double width) {
        double one = title.prefHeight(Double.MAX_VALUE);
        return Math.min(title.prefHeight(width), one * LINES);
    }
}
