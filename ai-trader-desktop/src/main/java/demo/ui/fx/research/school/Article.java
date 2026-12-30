package demo.ui.fx.research.school;

import com.aresstack.aitrader.domain.school.Source;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.KeyPage;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.TextAlignment;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/** A page of the school to read: a title, paragraphs, boxes and links, wrapped at a width that reads well. */
final class Article extends VBox {
    /** Longer lines are hard to follow from one to the next. */
    static final double WIDTH = 640;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.GERMAN);

    /** Something that leads on: a term, an instruction, a lesson. */
    record Link(String text, String icon, Runnable go) {
    }

    Article() {
        getStyleClass().add("article");
        setMaxWidth(WIDTH);
        setMinWidth(0);
    }

    Article title(String text) {
        return add(words(text, "article-title"));
    }

    /** A quiet line, e.g. the other names of a term below its title. */
    Article note(String text) {
        return text.isBlank() ? this : add(words(text, "article-note"));
    }

    /** Paragraphs, one per line of the text. */
    Article text(String text) {
        text.lines().map(String::strip).filter(line -> !line.isEmpty()).forEach(line -> add(words(line, "article-text")));
        return this;
    }

    /** One after the other: several lines become numbered steps, a single one stays a paragraph. */
    Article steps(String text) {
        List<String> lines = text.lines().map(String::strip).filter(line -> !line.isEmpty()).toList();
        if (lines.size() < 2) return text(text);
        VBox steps = new VBox();
        steps.getStyleClass().add("article-steps");
        int number = 0;
        for (String line : lines) {
            Label sign = new Label(Integer.toString(++number));
            sign.getStyleClass().add("step-number");
            Label step = words(line.replaceFirst("^\\d{1,2}[.)]\\s+", ""), "article-text");
            HBox.setHgrow(step, Priority.ALWAYS);
            HBox row = new HBox(sign, step);
            row.getStyleClass().add("article-step");
            row.setAlignment(Pos.TOP_LEFT);
            steps.getChildren().add(row);
        }
        return add(steps);
    }

    Article heading(String text) {
        return add(words(text, "article-heading"));
    }

    /** Something to look at apart from the running text: an example, a warning, the sentence to remember. */
    Article box(String heading, String text) {
        if (text.isBlank()) return this;
        VBox box = new VBox(words(heading, "box-heading"), words(text, "article-text"));
        box.getStyleClass().add("article-box");
        return add(box);
    }

    /** Names to go on to, beside each other. */
    Article links(String heading, List<Link> links) {
        return links.isEmpty() ? this : heading(heading).add(new ButtonRows(links.stream().map(Article::button).toArray(Node[]::new)));
    }

    /** Whole sentences to go on to, e.g. questions: one below the other, each easy to find. */
    Article list(String heading, List<Link> links) {
        if (links.isEmpty()) return this;
        VBox list = new VBox();
        list.getStyleClass().add("article-list");
        for (Link link : links) {
            Button button = button(link);
            button.setMaxWidth(Region.USE_PREF_SIZE);
            list.getChildren().add(button);
        }
        return heading(heading).add(list);
    }

    /** What can be done with this page, below its text. */
    Article actions(Node... actions) {
        ButtonRows row = new ButtonRows(actions);
        row.getStyleClass().add("article-actions");
        return add(row);
    }

    /** Where facts come from that change, and when they were checked. */
    Article sources(List<Source> sources, LocalDate asOf) {
        if (sources.isEmpty()) return this;
        VBox list = new VBox();
        list.getStyleClass().add("article-sources");
        list.getChildren().add(words(asOf == null ? "Quellen" : "Quellen, geprüft am " + DAY.format(asOf), "article-note"));
        for (Source source : sources) {
            Hyperlink link = new Hyperlink(source.title());
            link.setWrapText(true);
            link.setOnAction(event -> KeyPage.open(source.url()));
            list.getChildren().add(link);
        }
        return add(list);
    }

    Article add(Node node) {
        getChildren().add(node);
        return this;
    }

    static Button button(Link link) {
        Button button = new Button(link.text());
        button.getStyleClass().add("school-link");
        if (link.icon() != null) button.setGraphic(Icons.of(link.icon(), 13));
        button.setOnAction(event -> link.go().run());
        // In a narrow window a long one goes on below instead of being cut.
        button.setWrapText(true);
        button.setTextAlignment(TextAlignment.LEFT);
        button.setMinWidth(0);
        button.setMinHeight(Region.USE_PREF_SIZE);
        return button;
    }

    static Button primary(String text, String icon, Runnable run) {
        Button button = new Button(text);
        button.getStyleClass().add("primary");
        if (icon != null) button.setGraphic(Icons.of(icon, 14));
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setOnAction(event -> run.run());
        return button;
    }

    static Label words(String text, String style) {
        Label label = new Label(text);
        label.getStyleClass().add(style);
        label.setWrapText(true);
        label.setMinHeight(Region.USE_PREF_SIZE);
        label.setMinWidth(0);
        return label;
    }
}
