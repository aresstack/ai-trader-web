package demo.ui.fx.research.today;

import com.aresstack.aitrader.application.today.TodayContent;
import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.today.TodayOverview;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** A card with its lines, or with one sentence when there is nothing to list. */
final class CardView extends CardFrame {
    /** So many lines a card takes whose content is not there yet. */
    private static final int EXPECTED = 5;
    /** Below this width a day line would take the room the words need. */
    private static final double COURSE_FROM = 400;

    private final Host host;
    private final HeadView head;
    private final List<LineView> lines = new ArrayList<>();
    private final Label sentence = new Label();
    private final List<Region> bones = new ArrayList<>();
    private int count;
    private double line = 40;

    CardView(Host host) {
        super(host, "today-list");
        this.host = host;
        head = new HeadView(host);
        head.setVisible(false);
        sentence.getStyleClass().add("nothing");
        sentence.setWrapText(true);
        sentence.setVisible(false);
        getChildren().addAll(head, sentence);
    }

    @Override void update(TodayOverview.Shown shown) {
        TodayContent content = shown.content();
        boolean waiting = !content.visible();
        head.setVisible(content.head() != null);
        if (content.head() != null) head.show(content.head());
        count = content.lines().size();
        while (lines.size() < count) {
            LineView view = new LineView(host);
            lines.add(view);
            getChildren().add(view);
        }
        long own = content.lines().stream().filter(TodayLine::own).count();
        for (int i = 0; i < lines.size(); i++) {
            LineView view = lines.get(i);
            view.setVisible(i < count);
            if (i >= count) continue;
            view.show(content.lines().get(i));
            view.own(content.lines().get(i).own() && own < count);
        }
        sentence.setText(content.empty());
        sentence.setVisible(count == 0 && !content.empty().isEmpty());
        bones(waiting ? EXPECTED : 0);
    }

    /** Grey bars where the lines will stand, so that the page keeps its shape while it fills. */
    private void bones(int wanted) {
        while (bones.size() < wanted) {
            Region bone = new Region();
            bone.getStyleClass().add("bone");
            bone.setMouseTransparent(true);
            bones.add(bone);
            getChildren().add(bone);
        }
        while (bones.size() > wanted) getChildren().remove(bones.removeLast());
    }

    /** How many lines the page has to keep room for. */
    int height() {
        return Math.max(2, bones.size() + (head.isVisible() ? 1 : 0) + count);
    }

    void line(double height) {
        if (line == height) return;
        line = height;
        requestLayout();
    }

    /** The place on the card that shows this line. */
    Optional<Lead> place(String key) {
        if (head.isVisible() && head.line().key().equals(key)) return Optional.of(head);
        return lines.stream().filter(view -> view.isVisible() && view.line().key().equals(key)).map(Lead.class::cast).findFirst();
    }

    @Override protected void layoutChildren() {
        super.layoutChildren();
        double width = getWidth();
        double y = PageFit.TITLE;
        if (head.isVisible()) {
            head.resizeRelocate(0, y, width, line);
            y += line;
        }
        double leads = 0;
        double numbers = 0;
        boolean drawn = false;
        for (int i = 0; i < count; i++) {
            leads = Math.max(leads, lines.get(i).leadWidth());
            numbers = Math.max(numbers, lines.get(i).numberWidth());
            drawn |= lines.get(i).drawn();
        }
        double courses = drawn && width >= COURSE_FROM ? Math.min(130, Math.floor(width * 0.2)) : 0;
        for (int i = 0; i < count; i++) {
            lines.get(i).columns(leads, courses, numbers);
            lines.get(i).resizeRelocate(0, y, width, line);
            y += line;
        }
        if (sentence.isVisible()) {
            double room = width - 2 * PageFit.SIDE;
            sentence.resizeRelocate(PageFit.SIDE, y + 4, room, Math.min(Math.ceil(sentence.prefHeight(room)), Math.max(0, getHeight() - y - 8)));
        }
        for (int i = 0; i < bones.size(); i++) {
            // Of different lengths, as words are.
            double length = (width - 2 * PageFit.SIDE) * (0.82 - 0.13 * (i * 2 % 5));
            bones.get(i).resizeRelocate(PageFit.SIDE, snapPositionY(y + line / 2 - 5), Math.floor(length), 10);
            y += line;
        }
    }
}
