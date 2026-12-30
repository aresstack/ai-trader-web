package demo.ui.fx.research.daily;

import com.aresstack.aitrader.domain.briefing.daily.DailyFact;
import com.aresstack.aitrader.domain.briefing.daily.DailySentence;
import javafx.geometry.Bounds;
import javafx.geometry.Orientation;
import javafx.geometry.Point2D;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Region;
import javafx.scene.shape.Path;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;

/**
 * The sentences of one part as flowing text. The names in it stand out and lead to their window, the sentence being read
 * is marked, and a double click on a sentence says where to read on.
 */
final class ReportText extends Region {
    /** A name in the text and the statement it is taken from. */
    private record Name(int from, int to, DailyFact fact) {
    }

    private final TextFlow flow = new TextFlow();
    private final Path mark = new Path();
    private final StringBuilder text = new StringBuilder();
    /** Where each sentence begins and ends. */
    private final int[] begins;
    private final int[] ends;
    private int marked = -1;

    /**
     * @param paragraphs the sentences in the order they are read
     * @param facts      the statements of the report, by id
     * @param open       a name was clicked
     * @param begin      the number of the sentence to read from
     */
    ReportText(List<List<DailySentence>> paragraphs, Function<String, Optional<DailyFact>> facts, Consumer<DailyFact> open, IntConsumer begin) {
        getStyleClass().add("report-text");
        setMinWidth(0);
        flow.getStyleClass().add("report-flow");
        mark.getStyleClass().add("reading-now");
        mark.setStroke(null);
        mark.setManaged(false);
        mark.setMouseTransparent(true);
        int count = paragraphs.stream().mapToInt(List::size).sum();
        begins = new int[count];
        ends = new int[count];
        int at = 0;
        for (List<DailySentence> paragraph : paragraphs) {
            if (at > 0) gap();
            for (int i = 0; i < paragraph.size(); i++) {
                DailySentence sentence = paragraph.get(i);
                begins[at] = text.length();
                int from = 0;
                for (Name name : names(sentence, facts)) {
                    add(plain(sentence.text().substring(from, name.from())));
                    add(link(sentence.text().substring(name.from(), name.to()), name.fact(), open));
                    from = name.to();
                }
                add(plain(sentence.text().substring(from)));
                ends[at++] = text.length();
                if (i < paragraph.size() - 1) add(plain(" "));
            }
        }
        getChildren().addAll(mark, flow);
        flow.setOnMouseClicked(event -> {
            if (event.getButton() != MouseButton.PRIMARY || event.getClickCount() != 2) return;
            int sentence = sentenceAt(new Point2D(event.getX(), event.getY()));
            if (sentence >= 0) begin.accept(sentence);
        });
    }

    private void add(Text letters) {
        if (letters.getText().isEmpty()) return;
        flow.getChildren().add(letters);
        text.append(letters.getText());
    }

    /** The end of a line and a low empty one, which is what sets two paragraphs apart. */
    private void gap() {
        add(plain("\n"));
        Text low = new Text("\n");
        low.getStyleClass().add("report-gap");
        add(low);
    }

    private static Text plain(String words) {
        Text letters = new Text(words);
        letters.getStyleClass().add("report-letters");
        return letters;
    }

    private static Text link(String words, DailyFact fact, Consumer<DailyFact> open) {
        Text name = new Text(words);
        name.getStyleClass().addAll("report-letters", "report-name");
        if (fact.place() == null) return name;
        name.getStyleClass().add("report-link");
        name.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 1 && event.isStillSincePress()) open.accept(fact);
        });
        return name;
    }

    /** Every subject of the sentence once, where it is named first; of two that overlap the longer one. */
    private static List<Name> names(DailySentence sentence, Function<String, Optional<DailyFact>> facts) {
        List<Name> found = new ArrayList<>();
        for (String id : sentence.facts()) {
            DailyFact fact = facts.apply(id).orElse(null);
            if (fact == null) continue;
            fact.names().stream().sorted(Comparator.comparingInt(String::length).reversed()).map(name -> place(sentence.text(), name, fact)).filter(Objects::nonNull).findFirst()
                    .ifPresent(found::add);
        }
        found.sort(Comparator.comparingInt((Name name) -> name.from() - name.to()));
        List<Name> kept = new ArrayList<>();
        for (Name name : found) if (kept.stream().noneMatch(other -> name.from() < other.to() && other.from() < name.to())) kept.add(name);
        kept.sort(Comparator.comparingInt(Name::from));
        return kept;
    }

    private static Name place(String sentence, String name, DailyFact fact) {
        for (int at = sentence.indexOf(name); at >= 0; at = sentence.indexOf(name, at + 1)) {
            // The second half of "US-Werte" is no name.
            boolean begins = at == 0 || !Character.isLetterOrDigit(sentence.charAt(at - 1)) && sentence.charAt(at - 1) != '-';
            int end = at + name.length();
            if (begins && (end == sentence.length() || !Character.isLetterOrDigit(sentence.charAt(end)))) return new Name(at, end, fact);
        }
        return null;
    }

    /** The whole text, for copying and for tests. */
    String text() {
        return text.toString();
    }

    /** Marks the sentence that is being read; -1 takes the mark away. */
    void mark(int sentence) {
        if (marked == sentence) return;
        marked = sentence;
        requestLayout();
    }

    int marked() {
        return marked;
    }

    /** Where a sentence lies in this node, for scrolling to it. */
    Bounds place(int sentence) {
        if (sentence < 0 || sentence >= begins.length) return getLayoutBounds();
        Path shape = new Path(flow.rangeShape(begins[sentence], ends[sentence]));
        return flow.localToParent(shape.getLayoutBounds());
    }

    /** The number of the sentence under this point of the scene; -1 beside the text. */
    int sentenceAt(double sceneX, double sceneY) {
        Point2D point = flow.sceneToLocal(sceneX, sceneY);
        return point == null || !flow.contains(point) ? -1 : sentenceAt(point);
    }

    private int sentenceAt(Point2D point) {
        int letter = flow.hitTest(point).getCharIndex();
        for (int at = begins.length - 1; at >= 0; at--) if (letter >= begins[at]) return at;
        return -1;
    }

    @Override public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computePrefWidth(double height) {
        return 420;
    }

    @Override protected double computePrefHeight(double width) {
        return Math.ceil(flow.prefHeight(width < 0 ? (getWidth() > 0 ? getWidth() : 420) : width));
    }

    @Override protected void layoutChildren() {
        flow.resizeRelocate(0, 0, getWidth(), getHeight());
        if (marked >= 0 && marked < begins.length) mark.getElements().setAll(flow.rangeShape(begins[marked], ends[marked]));
        else mark.getElements().clear();
    }
}
