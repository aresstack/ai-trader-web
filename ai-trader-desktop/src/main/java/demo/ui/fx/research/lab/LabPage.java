package demo.ui.fx.research.lab;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorAttachment;
import com.aresstack.aitrader.application.python.Calculation;
import com.aresstack.aitrader.application.python.CalculationText;
import com.aresstack.aitrader.application.python.PythonReport;
import demo.ui.fx.assistant.AdvisorComposer;
import demo.ui.fx.assistant.Suggestions;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.ui.Ui;
import javafx.beans.binding.Bindings;
import javafx.geometry.Bounds;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import javafx.scene.text.Text;

import java.io.ByteArrayInputStream;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.IntConsumer;
import java.util.regex.Pattern;

/**
 * A result as the user reads it: texts, tables and charts below each other, in the order in which the script showed them.
 * What a script says first is its answer and stands out.
 */
final class LabPage extends ScrollPane implements Presentable {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy, HH:mm");
    /** Charts are drawn with two dots per unit of the screen, so that they stay sharp on a fine one. */
    private static final double DOTS = 2;
    /** So much larger than drawn a chart may become when its window gets wider, and up to this width. */
    private static final double LARGEST = 1.5, WIDE = 900;
    private static final int ORIGINS = 4;
    /** Lines whose words stand apart to be below those of the next line, or that rule off a table. */
    private static final Pattern COLUMNS = Pattern.compile("(?m)^\\s*\\S+( \\S+)* {3,}\\S.*\\R.*\\S {3,}\\S|^[=\\-]{20,}$");
    private static final double LETTERS = 12, SMALLEST_LETTERS = 9.5;
    /** Several lines with gaps wider than between words: laid out by hand, so every letter has to be equally wide. */
    private static final Pattern LAID_OUT = Pattern.compile("(?m)^ {2,}\\S|\\S {2,}\\S|\\t");
    private static final Pattern BLANK_LINES = Pattern.compile("\\R(?:[ \\t]*\\R)+");
    /** Longer than this it is a report and no answer. */
    private static final int ANSWER_LINES = 3, ANSWER_LETTERS = 420;
    /** Letters of a name that still fit the advisor's input field. */
    private static final int NAME = 40;

    /** Its fixed letter width keeps printed columns below each other. */
    private static final String FIXED = Font.font("Consolas").getFamily().equals("Consolas") ? "Consolas" : "Monospaced";
    static final String MONO = "-fx-font-family: \"" + FIXED + "\";";

    private record Shown(Item item, Node node) {
    }

    private final VBox page = new VBox();
    private final List<Shown> shown = new ArrayList<>();
    private Calculation calculation;

    /** @param widened told how wide a chart may be whenever that changes */
    LabPage(IntConsumer widened) {
        page.getStyleClass().add("lab-page");
        page.widthProperty().addListener((property, before, width) -> widened.accept((int) room()));
        // A chart follows the page's width, so it must not hold the page at the width it has.
        page.setMinWidth(0);
        getStyleClass().add("lab-scroll");
        setFitToWidth(true);
        setHbarPolicy(ScrollBarPolicy.NEVER);
        setContent(page);
    }

    /** The charts as pictures to draw. Takes its time, so not on the JavaFX thread. */
    static Map<PythonReport.Picture, Image> decode(Calculation calculation) {
        Map<PythonReport.Picture, Image> images = new IdentityHashMap<>();
        for (PythonReport.Part part : calculation.report().parts()) {
            if (part instanceof PythonReport.Picture picture) images.put(picture, new Image(new ByteArrayInputStream(picture.png())));
        }
        return images;
    }

    void show(Calculation calculation, Map<PythonReport.Picture, Image> images) {
        PythonReport report = calculation.report();
        this.calculation = calculation;
        shown.clear();
        page.getChildren().clear();
        // For everything on the page that has no menu of its own.
        setContextMenu(new ContextMenu(ask(null)));
        if (!report.ok()) page.getChildren().addAll(problem(report));
        boolean alone = report.parts().size() == 1 && report.parts().get(0) instanceof PythonReport.Table;
        setFitToHeight(alone);
        for (PythonReport.Part part : report.parts()) {
            switch (part) {
                case PythonReport.Text text -> add("Text", text.text().strip(), text(text, report.ok() && shown.isEmpty()));
                case PythonReport.Table table -> table(table, alone);
                case PythonReport.Picture picture -> add("Diagramm" + (picture.title().isEmpty() ? "" : " „" + picture.title() + "“"),
                        picture.about(), picture(picture, images.get(picture)));
            }
        }
        if (report.ok() && report.parts().isEmpty()) page.getChildren().add(line("Das Skript hat gerechnet, aber nichts gezeigt.", "lab-note"));
        if (report.cut()) page.getChildren().add(line("Es war mehr, als hier Platz hat. Ein Teil fehlt.", "lab-note"));
        page.getChildren().add(origin(calculation));
        setVvalue(0);
    }

    /** Hands the result to the advisor whose work it is to calculate; the others can be chosen there. */
    private MenuItem ask(PythonReport.Part clicked) {
        Calculation asked = calculation;
        MenuItem ask = new MenuItem("Berater fragen");
        ask.setOnAction(event -> AdvisorComposer.get().attach(attachment(asked, clicked), Advisor.RESEARCH));
        return ask;
    }

    /** @param clicked the table, chart or text the question is about; null for the result as a whole */
    static AdvisorAttachment attachment(Calculation calculation, PythonReport.Part clicked) {
        String name = switch (clicked) {
            case PythonReport.Table table when !table.title().isBlank() -> table.title();
            case PythonReport.Picture picture when !picture.title().isBlank() -> picture.title();
            case null, default -> calculation.title();
        };
        return new AdvisorAttachment(calculation.report().ok() ? Suggestions.CALCULATION : Suggestions.FAILED_CALCULATION,
                name.length() <= NAME ? name : name.substring(0, NAME - 2).replaceFirst("[\\s,;.:]+$", "") + "…", CalculationText.asked(calculation, clicked));
    }

    private void add(String kind, String about, Node node) {
        shown.add(new Shown(new Item("teil-" + (shown.size() + 1), about.isEmpty() ? kind : kind + ": " + about), node));
        page.getChildren().add(node);
    }

    private void table(PythonReport.Table table, boolean alone) {
        if (!table.title().isEmpty()) page.getChildren().add(line(table.title(), "lab-heading"));
        LabTable view = new LabTable(table);
        view.getContextMenu().getItems().addAll(0, List.of(ask(table), new SeparatorMenuItem()));
        if (alone) {
            view.alone();
            VBox.setVgrow(view, Priority.ALWAYS);
        }
        add("Tabelle" + (table.title().isEmpty() ? "" : " „" + table.title() + "“"),
                String.join(", ", table.columns().stream().map(column -> LabWords.heading(column.name())).filter(name -> !name.isEmpty()).toList()), view);
        List<String> more = new ArrayList<>();
        if (table.moreRows() > 0) more.add(String.format(Locale.GERMANY, "%,d weitere Zeilen", table.moreRows()));
        if (table.moreColumns() > 0) more.add(String.format(Locale.GERMANY, "%,d weitere Spalten", table.moreColumns()));
        if (!more.isEmpty()) page.getChildren().add(line("Nicht gezeigt: " + String.join(" und ", more), "lab-note"));
    }

    /** @param first whether nothing stands above it, so that its first sentences are the answer */
    private Node text(PythonReport.Text part, boolean first) {
        String text = part.text();
        MenuItem copy = new MenuItem("Text kopieren");
        copy.setOnAction(event -> LabFiles.copy(text));
        ContextMenu menu = new ContextMenu(ask(part), new SeparatorMenuItem(), copy);
        VBox blocks = new VBox();
        blocks.getStyleClass().add("lab-blocks");
        for (String block : blocks(text)) {
            boolean columns = COLUMNS.matcher(block).find(), fixed = columns || laidOut(block);
            boolean answer = first && !fixed && blocks.getChildren().isEmpty() && block.length() <= ANSWER_LETTERS && block.lines().count() <= ANSWER_LINES;
            Label label = line(fixed ? block : Ui.unitsKept(block), answer ? "lab-answer" : fixed ? "lab-text" : "lab-prose");
            if (fixed) label.setStyle(MONO);
            label.setContextMenu(menu);
            blocks.getChildren().add(columns ? columns(label) : label);
        }
        return blocks;
    }

    /** The paragraphs of a text. What is laid out by hand stays together, however many empty lines are in it. */
    private static List<String> blocks(String text) {
        List<String> blocks = new ArrayList<>();
        boolean fixed = false;
        for (String block : BLANK_LINES.split(text.stripTrailing().replaceFirst("^(?:[ \\t]*\\R)+", ""))) {
            boolean laidOut = COLUMNS.matcher(block).find() || laidOut(block);
            if (laidOut && fixed) blocks.add(blocks.removeLast() + "\n\n" + block);
            else blocks.add(block);
            fixed = laidOut;
        }
        return blocks;
    }

    private static boolean laidOut(String block) {
        return block.lines().count() > 1 && LAID_OUT.matcher(block).find();
    }

    /** Text laid out in columns is unreadable once its lines break: it gets smaller letters, and what is still too wide is scrolled to. */
    private Node columns(Label label) {
        Text ruler = new Text(label.getText());
        ruler.setFont(Font.font(FIXED, LETTERS));
        double needed = ruler.getLayoutBounds().getWidth() + 2;
        label.setWrapText(false);
        label.setMinWidth(USE_PREF_SIZE);
        label.styleProperty().bind(Bindings.createStringBinding(() -> MONO + "-fx-font-size: "
                + Math.max(SMALLEST_LETTERS, Math.min(LETTERS, Math.floor(LETTERS * room() / needed * 4) / 4)) + "px;", page.widthProperty(), page.insetsProperty()));
        return new Sideways(label);
    }

    /** As high as its text, and the bar at the bottom where the width asks for one. */
    private static final class Sideways extends ScrollPane {
        /** As {@code aitrader.css} has it. */
        private static final double BAR = 9;
        private final Label text;

        Sideways(Label text) {
            super(text);
            this.text = text;
            getStyleClass().add("lab-scroll");
            setVbarPolicy(ScrollBarPolicy.NEVER);
            setFocusTraversable(false);
            setMinWidth(0);
        }

        @Override public Orientation getContentBias() {
            return Orientation.HORIZONTAL;
        }

        @Override protected double computePrefHeight(double width) {
            double room = width - snappedLeftInset() - snappedRightInset();
            return snappedTopInset() + Math.ceil(text.prefHeight(-1)) + snappedBottomInset() + (width >= 0 && text.prefWidth(-1) > room ? BAR : 0);
        }

        @Override protected double computeMinHeight(double width) {
            return computePrefHeight(width);
        }
    }

    private Node picture(PythonReport.Picture picture, Image image) {
        ImageView view = new ImageView(image);
        view.getStyleClass().add("lab-picture");
        view.setPreserveRatio(true);
        view.setSmooth(true);
        view.setAccessibleText(picture.title());
        double drawn = image == null ? 0 : image.getWidth() / DOTS;
        double most = Math.max(drawn, Math.min(WIDE, drawn * LARGEST));
        view.fitWidthProperty().bind(Bindings.createDoubleBinding(() -> Math.max(80, Math.min(most, room())),
                page.widthProperty(), page.insetsProperty()));
        MenuItem copy = new MenuItem("Diagramm kopieren");
        copy.setOnAction(event -> LabFiles.copy(picture.png()));
        MenuItem save = new MenuItem("Diagramm speichern …");
        save.setOnAction(event -> LabFiles.savePicture(view, picture.title(), picture.png()));
        ContextMenu menu = new ContextMenu(ask(picture), new SeparatorMenuItem(), copy, save);
        view.setOnContextMenuRequested(event -> {
            menu.show(view, event.getScreenX(), event.getScreenY());
            event.consume();
        });
        return view;
    }

    private double room() {
        return page.getWidth() - page.snappedLeftInset() - page.snappedRightInset();
    }

    private static List<Node> problem(PythonReport report) {
        List<Node> nodes = new ArrayList<>();
        nodes.add(line(CalculationText.problem(report), "lab-problem"));
        if (!report.place().isEmpty()) {
            Label place = line(String.join("\n", report.place()), "lab-text");
            place.setStyle(MONO);
            nodes.add(place);
        }
        return nodes;
    }

    /** When, by whom and from which data: one quiet line, all of it in its tooltip. */
    private static Node origin(Calculation calculation) {
        PythonReport report = calculation.report();
        List<String> parts = new ArrayList<>();
        parts.add(TIME.format(calculation.at().atZone(ZoneId.systemDefault())));
        if (!calculation.by().isEmpty()) parts.add(calculation.by());
        if (report.seconds() >= 0.1) parts.add(String.format(Locale.GERMANY, "%.1f s", report.seconds()));
        List<String> origins = report.origins();
        String data = String.join("; ", origins.stream().limit(ORIGINS).toList())
                + (origins.size() > ORIGINS ? " und " + (origins.size() - ORIGINS) + " weitere" : "");
        if (!origins.isEmpty()) parts.add("Daten: " + data);
        Label label = line(String.join(" · ", parts), "lab-origin");
        List<String> whole = new ArrayList<>();
        if (origins.size() > ORIGINS) whole.add("Daten:\n" + String.join("\n", origins));
        if (!report.notes().isEmpty()) whole.add("Hinweise der Rechenpakete:\n" + String.join("\n", report.notes()));
        if (!whole.isEmpty()) {
            Tooltip tip = new Tooltip(String.join("\n\n", whole));
            tip.setWrapText(true);
            tip.setMaxWidth(560);
            label.setTooltip(tip);
        }
        return label;
    }

    private static Label line(String text, String style) {
        Label label = new Label(text);
        label.getStyleClass().add(style);
        label.setWrapText(true);
        label.setMinHeight(USE_PREF_SIZE);
        return label;
    }

    // ── What an advisor names and points at ────────────────────

    @Override public String heading() {
        return "Ergebnis";
    }

    @Override public List<Item> items() {
        return shown.stream().map(Shown::item).toList();
    }

    @Override public Optional<Spot> show(String id) {
        return shown.stream().filter(one -> one.item().id().equals(id)).findFirst().map(one -> {
            bringIn(one.node());
            return new Spot(one.node(), () -> onScreen(one.node()));
        });
    }

    @Override public void release() {
        // Nothing of the page was changed to show something.
    }

    private void bringIn(Node node) {
        double hidden = page.getHeight() - getViewportBounds().getHeight();
        if (hidden > 0) setVvalue(Math.min(1, Math.max(0, (node.getBoundsInParent().getMinY() - 8) / hidden)));
    }

    /** The part of the node that is within the window; null when it is scrolled away. */
    private Bounds onScreen(Node node) {
        Bounds all = node.getBoundsInLocal(), view = node.sceneToLocal(localToScene(getBoundsInLocal()));
        if (view == null || !all.intersects(view)) return null;
        double left = Math.max(all.getMinX(), view.getMinX()), top = Math.max(all.getMinY(), view.getMinY());
        return new javafx.geometry.BoundingBox(left, top, Math.min(all.getMaxX(), view.getMaxX()) - left, Math.min(all.getMaxY(), view.getMaxY()) - top);
    }
}
