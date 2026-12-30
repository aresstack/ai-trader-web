package demo.ui.fx.research.finder;

import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.research.finder.ComparisonSheet.Cell;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.StyleSwitch;
import demo.ui.fx.ui.Terms;
import demo.ui.fx.ui.TextWidths;
import demo.ui.fx.ui.Ui;
import javafx.animation.PauseTransition;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * Products beside each other: a column for each, headed by its name below a bar in the colour of its line in the
 * picture, and a line for every question. The names of the products and of the questions stay in view while the rest is
 * scrolled. A click or the arrow keys choose a product.
 */
final class ComparisonTable extends Region {
    private static final double LEAST = 122, MOST = 210, ROW = 23, BAR = 3, PAD = 8, EDGE = 26, CROSS = 14, MARK = 12, TURNING = 14;
    /** Where a column would get narrower than this because of the share itself, the share leaves. */
    private static final double EASY = 140;
    /** So many lines are written at once, the others a few with every picture that follows: the window never stops for them. */
    private static final int AT_ONCE = 14, THEN = 4;
    private static final Duration NEXT = Duration.millis(16);

    /**
     * @param slot    its colour, see {@link Compared}
     * @param kind    what it is, e.g. "Call"
     * @param figures what tells it from others of its kind, e.g. "130 bis 18.09.26"
     * @param number  what it is found by at any broker
     * @param how     how it came here, where that needs saying; it leaves where there is no room for both
     * @param tip     the same at length
     * @param doubts  what speaks against it; empty when it fits and keeps the rules of thumb, or while nobody knows
     * @param unfit   it does not fit the expectation at all
     * @param leaves  whether it can be taken away
     * @param note    why it has no figures; empty when it has, or while they are being worked out
     */
    record Column(String key, int slot, String kind, String figures, String number, String how, String tip, String doubts, boolean unfit, boolean leaves, String note) {
        /** What it is called in a sentence. */
        String name() {
            return slot == Compared.SHARE ? figures : figures.isEmpty() ? kind : kind + " " + figures;
        }
    }

    /** What the user does here. */
    interface Wishes {
        void choose(String key);

        void remove(String key);

        /** Something more is to be compared; what there is to choose from opens below the node. */
        void add(Node below);

        /** The product was clicked twice. */
        void open(String key);
    }

    private final Wishes wishes;
    private final Region chosenHead = new Region(), chosenColumn = new Region(), hovered = new Region(), hoveredName = new Region(), rule = new Region();
    private final Pane heads = new Pane(chosenHead), names = new Pane(hoveredName), content = new Pane(chosenColumn, hovered);
    private final ScrollPane body = new ScrollPane(content);
    private final IconButton add = new IconButton(Icons.PLUS, "Produkt hinzufügen");
    /** What was built once stays: the next share gets the same lines and heads with other words in them. */
    private final List<Head> headed = new ArrayList<>();
    private final Map<String, Row> built = new HashMap<>();
    private final PauseTransition rest = new PauseTransition(NEXT);
    /** The lines as far as they are written. */
    private List<Row> rows = List.of();
    private List<Column> columns = List.of();
    private ComparisonSheet sheet = ComparisonSheet.EMPTY;
    private String chosen = "", pointed = "";
    private ContextMenu menu;
    private double nameWidth, columnWidth, headHeight;
    /** How many of the columns there is room for; the last one is the share itself. */
    private int seen;

    ComparisonTable(Wishes wishes) {
        this.wishes = wishes;
        setId("comparison-table");
        getStyleClass().add("comparison");
        setFocusTraversable(true);
        setAccessibleText("Produkte nebeneinander");
        chosenHead.getStyleClass().add("chosen-column");
        chosenColumn.getStyleClass().add("chosen-column");
        hovered.getStyleClass().add("hovered-line");
        hoveredName.getStyleClass().add("hovered-line");
        names.getStyleClass().add("names");
        rule.getStyleClass().add("rule");
        for (Region part : List.of(chosenHead, chosenColumn, hovered, hoveredName)) {
            part.setManaged(false);
            part.setMouseTransparent(true);
        }
        names.setManaged(false);
        content.getChildren().add(names);
        body.setFitToWidth(true);
        body.setFocusTraversable(false);
        body.getStyleClass().add("edge-to-edge");
        body.viewportBoundsProperty().addListener((observable, before, now) -> follow());
        Ui.clipToBounds(heads);
        add.setId("comparison-add");
        add.setOnAction(event -> wishes.add(add));
        AdvisorMay.press(add);
        getChildren().addAll(heads, rule, add, body);
        content.addEventHandler(MouseEvent.MOUSE_MOVED, event -> hover(event.getY()));
        content.addEventHandler(MouseEvent.MOUSE_EXITED, event -> hover(-1));
        // A click on the name of a question chooses no product.
        content.addEventHandler(MouseEvent.MOUSE_PRESSED, event -> pressed(event, event.getX() < names.getLayoutX() + nameWidth ? -1 : event.getX() - nameWidth));
        heads.addEventHandler(MouseEvent.MOUSE_PRESSED, event -> pressed(event, event.getX() - offset()));
        addEventHandler(KeyEvent.KEY_PRESSED, this::key);
        rest.setOnFinished(event -> write(rows.size() + THEN));
        hover(-1);
    }

    /** What a right click on a product offers. */
    void setMenu(ContextMenu menu) {
        this.menu = menu;
        setOnContextMenuRequested(event -> {
            if (!chosen.isEmpty()) menu.show(this, event.getScreenX(), event.getScreenY());
            event.consume();
        });
        addEventHandler(MouseEvent.MOUSE_PRESSED, event -> menu.hide());
    }

    // ── What it shows ───────────────────────────────────────────

    /** The products from left to right. What was said about them stays until {@link #fill} says something else. */
    void show(List<Column> next, String front) {
        if (next.equals(columns) && front.equals(chosen)) return;
        columns = List.copyOf(next);
        chosen = front;
        while (headed.size() < columns.size()) {
            Head head = new Head();
            headed.add(head);
            heads.getChildren().add(head);
        }
        for (int i = 0; i < columns.size(); i++) headed.get(i).show(columns.get(i));
        write(rows.size());
    }

    /** What is said about the products. */
    void fill(ComparisonSheet next) {
        if (next.equals(sheet)) return;
        sheet = next;
        write(AT_ONCE);
    }

    /** @param many so many lines at least; those that were built before cost nothing and are all there at once */
    private void write(int many) {
        seen = seen(getWidth());
        List<Row> after = new ArrayList<>();
        for (ComparisonSheet.Line line : sheet.lines()) {
            Row row = built.get(line.name());
            if (row == null) {
                if (after.size() >= many) break;
                built.put(line.name(), row = new Row(line));
            }
            row.show(line);
            after.add(row);
        }
        for (Row row : rows) if (!after.contains(row)) row.hide();
        rows = after;
        for (Head head : headed) head.look();
        if (rows.size() < sheet.lines().size()) rest.playFromStart();
        requestLayout();
    }

    private int place(String key) {
        for (int i = 0; i < columns.size(); i++) if (columns.get(i).key().equals(key)) return i;
        return -1;
    }

    // ── What the user does ──────────────────────────────────────

    private void pressed(MouseEvent event, double x) {
        requestFocus();
        pointed = "";
        int at = x < 0 ? -1 : (int) (x / columnWidth);
        if (at < 0 || at >= seen) return;
        String key = columns.get(at).key();
        pointed = key;
        if (!key.equals(chosen)) wishes.choose(key);
        else if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2) wishes.open(key);
    }

    /** Where a product is dragged to from here. @param product for the key of the product the mouse is on, or an empty one */
    void setOnDrag(Function<String, Optional<InstrumentTransfer>> product) {
        for (Node part : List.of(heads, content)) InstrumentDrag.source(part, () -> product.apply(pointed));
    }

    private void key(KeyEvent event) {
        int at = place(chosen);
        switch (event.getCode()) {
            case LEFT -> step(event, at - 1);
            case RIGHT -> step(event, at + 1);
            case HOME -> step(event, 0);
            case END -> step(event, seen - 1);
            case UP -> scroll(event, -ROW);
            case DOWN -> scroll(event, ROW);
            case PAGE_UP -> scroll(event, -body.getViewportBounds().getHeight());
            case PAGE_DOWN -> scroll(event, body.getViewportBounds().getHeight());
            case DELETE -> {
                if (at >= 0 && columns.get(at).leaves()) wishes.remove(chosen);
                event.consume();
            }
            default -> { }
        }
    }

    private void step(KeyEvent event, int to) {
        event.consume();
        if (to < 0 || to >= seen) return;
        wishes.choose(columns.get(to).key());
        reveal(chosen, "");
    }

    private void scroll(KeyEvent event, double by) {
        event.consume();
        double hidden = content.getHeight() - body.getViewportBounds().getHeight();
        if (hidden > 0) body.setVvalue(Math.max(0, Math.min(1, body.getVvalue() + by / hidden)));
    }

    private void hover(double y) {
        int row = y < 0 ? -1 : (int) (y / ROW);
        boolean on = row >= 0 && row < sheet.lines().size() && !sheet.lines().get(row).heading();
        hovered.setVisible(on);
        hoveredName.setVisible(on);
        if (!on) return;
        hovered.resizeRelocate(0, row * ROW, content.getWidth(), ROW);
        hoveredName.resizeRelocate(0, row * ROW, nameWidth, ROW);
    }

    // ── Room ────────────────────────────────────────────────────

    /** How far the columns are pushed to the left; zero or less. */
    private double offset() {
        return Math.min(0, body.getViewportBounds().getMinX());
    }

    /** The names of the products go along sideways, those of the questions stay. */
    private void follow() {
        double moved = offset();
        for (int i = 0; i < headed.size(); i++) headed.get(i).setLayoutX(i * columnWidth + moved);
        chosenHead.setLayoutX(place(chosen) * columnWidth + moved);
        names.setLayoutX(-moved);
    }

    /** What so many products need so that nothing has to be scrolled sideways. */
    double wholeWidth(int products) {
        return namesNeed(true) + products * LEAST + EDGE;
    }

    /** @param all false for the questions alone, without the names of the technical figures below them */
    private double namesNeed(boolean all) {
        if (rows.isEmpty()) return 100 + 2 * PAD;
        double need = 0;
        for (ComparisonSheet.Line line : sheet.lines()) {
            if (!all && line.heading()) break;
            need = Math.max(need, TextWidths.of(line.name(), rows.getFirst().name.getFont()));
        }
        return need + 1 + 2 * PAD;
    }

    /** The share itself is there only to measure the products by; in a narrow window they need the room. */
    private int seen(double width) {
        int all = columns.size();
        boolean share = all > 1 && columns.getLast().slot() == Compared.SHARE && !columns.getLast().key().equals(chosen);
        return share && width < namesNeed(true) + all * EASY + EDGE ? all - 1 : all;
    }

    @Override protected void layoutChildren() {
        double width = getWidth(), height = getHeight();
        int count = seen(width);
        if (count != seen) {
            seen = count;
            rows.forEach(Row::fill);
        }
        for (int i = 0; i < headed.size(); i++) headed.get(i).seen(i < count);
        // What is cut stands in the tooltip.
        nameWidth = width >= wholeWidth(count) ? namesNeed(true) : namesNeed(false);
        columnWidth = count == 0 ? LEAST : Math.floor(Math.max(LEAST, Math.min(MOST, (width - nameWidth - EDGE) / count)));
        headHeight = 0;
        for (int i = 0; i < count; i++) headHeight = Math.max(headHeight, Math.ceil(headed.get(i).prefHeight(columnWidth)));
        double needed = nameWidth + count * columnWidth, tall = sheet.lines().size() * ROW;
        if (content.getMinWidth() != needed) content.setMinWidth(needed);
        if (content.getPrefHeight() != tall) {
            content.setMinHeight(tall);
            content.setPrefHeight(tall);
        }
        heads.resizeRelocate(nameWidth, 0, Math.max(0, width - nameWidth - EDGE), headHeight);
        for (Head head : headed) head.resize(columnWidth, headHeight);
        add.resizeRelocate(width - EDGE + 1, BAR, Ui.CONTROL_HEIGHT, Ui.CONTROL_HEIGHT);
        rule.resizeRelocate(0, headHeight, width, 1);
        body.resizeRelocate(0, headHeight + 1, width, Math.max(0, height - headHeight - 1));
        names.resize(nameWidth, tall);
        boolean more = roomForMore();
        for (int i = 0; i < rows.size(); i++) rows.get(i).place(i * ROW, more);
        for (int i = 0; i < count; i++) headed.get(i).placeBelow(nameWidth + i * columnWidth);
        int at = place(chosen);
        chosenHead.setVisible(at >= 0);
        chosenColumn.setVisible(at >= 0);
        chosenHead.resize(columnWidth, headHeight);
        chosenColumn.resizeRelocate(nameWidth + Math.max(0, at) * columnWidth, 0, columnWidth, tall);
        follow();
    }

    /** Whether everything that is said another way fits beside the figure itself. */
    private boolean roomForMore() {
        double widest = 0;
        for (Row row : rows) for (Entry entry : row.entries) widest = Math.max(widest, entry.whole());
        return widest <= columnWidth - 2 * PAD;
    }

    @Override protected double computePrefWidth(double height) {
        return wholeWidth(Math.max(3, columns.size()));
    }

    @Override protected double computePrefHeight(double width) {
        return 80 + sheet.lines().size() * ROW;
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    @Override protected double computeMinHeight(double width) {
        return 0;
    }

    // ── Pointing at something ───────────────────────────────────

    List<Column> columns() {
        return columns;
    }

    ComparisonSheet sheet() {
        return sheet;
    }

    /** Scrolls a product, a question or the answer of one to the other into view. */
    void reveal(String key, String question) {
        layout();
        Bounds view = body.getViewportBounds();
        int column = place(key), row = row(question);
        double wide = content.getWidth() - view.getWidth(), tall = content.getHeight() - view.getHeight();
        if (column >= 0 && wide > 0) {
            double from = column * columnWidth + offset(), room = view.getWidth() - nameWidth;
            if (from < 0) body.setHvalue(column * columnWidth / wide);
            else if (from + columnWidth > room) body.setHvalue(((column + 1) * columnWidth - room) / wide);
        }
        if (row >= 0 && tall > 0) {
            double top = row * ROW + view.getMinY();
            if (top < 0) body.setVvalue(row * ROW / tall);
            else if (top + ROW > view.getHeight()) body.setVvalue(((row + 1) * ROW - view.getHeight()) / tall);
        }
    }

    private int row(String question) {
        for (int i = 0; i < sheet.lines().size(); i++) if (sheet.lines().get(i).name().equals(question)) return i;
        return -1;
    }

    /** Where a product, a question or the answer of one to the other stands, in the coordinates of this table; null while it is out of view. */
    Bounds area(String key, String question) {
        int column = place(key), row = row(question);
        if (!key.isEmpty() && (column < 0 || column >= seen) || !question.isEmpty() && row < 0) return null;
        double left = key.isEmpty() ? 0 : nameWidth + column * columnWidth + offset(), right = key.isEmpty() ? Math.min(getWidth() - EDGE, nameWidth + seen * columnWidth) : left + columnWidth;
        double top = question.isEmpty() ? 0 : headHeight + 1 + row * ROW + body.getViewportBounds().getMinY();
        double bottom = question.isEmpty() ? Math.min(getHeight(), headHeight + 1 + sheet.lines().size() * ROW) : top + ROW;
        if (!key.isEmpty() && left < nameWidth - 1 || right > getWidth() + 1 || !question.isEmpty() && (top < headHeight || bottom > getHeight() + 1)) return null;
        return new BoundingBox(left, top, right - left, bottom - top);
    }

    // ── The parts ───────────────────────────────────────────────

    /** The name of a product above its column. */
    private final class Head extends Region {
        private final Region bar = new Region();
        private final Node doubtful = Icons.of(Icons.ALERT, MARK);
        private final Label kind = new Label(), figures = new Label(), number = new Label(), how = new Label();
        private final Button away = new Button(null, Icons.of(Icons.CLOSE, 8));
        /** Below the name instead of figures: why there are none, or that they are being worked out. */
        private final Label remark = new Label();
        private final ProgressIndicator turning = new ProgressIndicator();
        private Column column;

        Head() {
            getStyleClass().add("comparison-head");
            bar.getStyleClass().add("bar");
            doubtful.getStyleClass().add("doubtful");
            kind.getStyleClass().add("kind");
            kind.setGraphicTextGap(4);
            figures.getStyleClass().add("name");
            figures.setWrapText(true);
            number.getStyleClass().add("caption");
            how.getStyleClass().add("caption");
            away.getStyleClass().add("away");
            away.setFocusTraversable(false);
            away.setTooltip(new Tooltip("Aus dem Vergleich nehmen"));
            away.setOnAction(event -> wishes.remove(column.key()));
            AdvisorMay.press(away);
            remark.getStyleClass().add("remark");
            remark.setWrapText(true);
            for (Node part : List.of(bar, kind, figures, number, how, away, remark, turning)) part.setManaged(false);
            getChildren().addAll(bar, kind, figures, number, how, away);
            content.getChildren().addAll(content.getChildren().indexOf(names), List.of(remark, turning));
            setManaged(false);
        }

        /** Whether there are figures below the name. */
        void look() {
            boolean told = column == null || sheet.lines().stream().anyMatch(line -> line.cells().containsKey(column.key()));
            remark.setText(told ? "" : column.note());
            remark.setVisible(isVisible() && !remark.getText().isEmpty());
            turning.setVisible(isVisible() && !told && remark.getText().isEmpty());
        }

        void seen(boolean value) {
            if (isVisible() == value) return;
            setVisible(value);
            look();
        }

        void placeBelow(double x) {
            double room = columnWidth - 2 * PAD;
            remark.resizeRelocate(x + PAD, 4, room, remark.prefHeight(room));
            turning.resizeRelocate(x + PAD, 5, TURNING, TURNING);
        }

        void show(Column next) {
            if (next.equals(column)) return;
            column = next;
            StyleSwitch.choose(bar, PayoffChart.slot(next.slot()), "slot-0", "slot-1", "slot-2", "slot-3", "slot-4", "slot-share");
            StyleSwitch.set(this, "unfit", next.unfit());
            kind.setText(next.kind());
            kind.setGraphic(next.doubts().isEmpty() ? null : doubtful);
            figures.setText(next.figures());
            number.setText(next.number());
            how.setText(next.how());
            String tip = next.doubts().isEmpty() ? next.tip() : next.tip() + "\n" + next.doubts();
            for (Label part : List.of(kind, figures, number, how)) tip(part, tip);
            away.setVisible(next.leaves());
            away.setId("comparison-away-" + next.key());
            requestLayout();
        }

        @Override public javafx.geometry.Orientation getContentBias() {
            return javafx.geometry.Orientation.HORIZONTAL;
        }

        @Override protected double computePrefHeight(double width) {
            double room = width - 2 * PAD;
            return BAR + 4 + kind.prefHeight(-1) + (figures.getText().isEmpty() ? 0 : figures.prefHeight(room)) + number.prefHeight(-1) + 4;
        }

        @Override protected void layoutChildren() {
            double room = getWidth() - 2 * PAD, y = BAR + 4, first = kind.prefHeight(-1);
            // A gap between the bars keeps neighbours apart.
            bar.resizeRelocate(0, 0, getWidth() - 2, BAR);
            kind.resizeRelocate(PAD, y, Math.max(0, room - (away.isVisible() ? CROSS : 0)), first);
            away.resizeRelocate(getWidth() - CROSS - 5, y + Math.round((first - CROSS) / 2), CROSS, CROSS);
            double second = figures.getText().isEmpty() ? 0 : figures.prefHeight(room);
            figures.resizeRelocate(PAD, y + first, Math.max(0, room), second);
            double third = y + first + second, high = number.prefHeight(-1), wide = Math.ceil(number.prefWidth(-1)), left = number.getText().isEmpty() ? 0 : wide + 8, rest = Math.ceil(how.prefWidth(-1));
            number.resizeRelocate(PAD, third, Math.max(0, Math.min(room, wide)), high);
            how.setVisible(left + rest <= room);
            how.resizeRelocate(PAD + left, third, rest, high);
        }
    }

    /** A question with the answers of all products. */
    private final class Row {
        private final Label name;
        private final Region hairline = new Region();
        private final List<Entry> entries = new ArrayList<>();
        private final boolean stake;
        private ComparisonSheet.Line line;

        Row(ComparisonSheet.Line line) {
            name = new Label(line.name());
            name.setManaged(false);
            name.getStyleClass().add(line.heading() ? "heading" : "question");
            if (!line.explanation().isEmpty()) tip(name, line.explanation());
            else if (!line.heading()) Terms.explain(name, line.name());
            stake = line.name().equals(Question.INVESTED.label());
            hairline.setManaged(false);
            hairline.setMouseTransparent(true);
            hairline.getStyleClass().add("hairline");
            names.getChildren().add(name);
            content.getChildren().add(hairline);
        }

        void show(ComparisonSheet.Line next) {
            line = next;
            name.setVisible(true);
            hairline.setVisible(true);
            fill();
        }

        void hide() {
            line = null;
            name.setVisible(false);
            hairline.setVisible(false);
            entries.forEach(entry -> entry.show(null, null));
        }

        /** An answer for every column there is room for. */
        void fill() {
            for (int i = 0; i < Math.max(seen, entries.size()); i++) {
                Column column = i < seen ? columns.get(i) : null;
                Cell cell = column == null ? null : line.cells().get(column.key());
                if (i == entries.size()) entries.add(new Entry(stake));
                entries.get(i).show(cell, column);
            }
        }

        void place(double y, boolean more) {
            name.resizeRelocate(PAD, y, Math.max(0, nameWidth - 2 * PAD), ROW);
            hairline.resizeRelocate(0, y + ROW - 1, Math.max(content.getWidth(), content.getMinWidth()), 1);
            for (int i = 0; i < seen; i++) entries.get(i).place(nameWidth + i * columnWidth, y, more);
        }
    }

    /** The answer of a product to a question. */
    private final class Entry {
        private final boolean stake;
        private final Label figure;
        /** The same another way; made when there is something to say. */
        private Label more;
        private String tip = "";

        /** @param stake whether it tells how much the user puts into a trade */
        Entry(boolean stake) {
            this.stake = stake;
            figure = label("figure");
            // A window of its own for every figure would be much for what one of them needs now and then.
            figure.addEventHandler(MouseEvent.MOUSE_ENTERED, event -> tip(figure, tip));
        }

        private Label label(String look) {
            Label label = new Label();
            label.setManaged(false);
            label.getStyleClass().add(look);
            if (stake) Confidential.stake(label);
            // Behind the names of the questions, which cover what is scrolled below them.
            content.getChildren().add(content.getChildren().indexOf(names), label);
            return label;
        }

        /** @param column null when there is no such product any more, or no room for it */
        void show(Cell cell, Column column) {
            figure.setVisible(cell != null);
            figure.setText(cell == null ? "" : cell.text());
            if (more == null && cell != null && !cell.more().isEmpty()) more = label("more");
            if (more != null) more.setText(cell == null ? "" : cell.more());
            tip = cell == null ? "" : !cell.tip().isEmpty() ? cell.tip() : cell.more().isEmpty() ? "" : cell.whole();
            if (figure.getTooltip() != null) tip(figure, tip);
            if (cell == null) return;
            StyleSwitch.set(figure, "best", cell.best());
            StyleSwitch.choose(figure, column.slot() == Compared.SHARE ? "share" : column.unfit() ? "unfit" : null, "share", "unfit");
        }

        /** What figure and addition need beside each other; zero where there is no addition. */
        double whole() {
            return more == null || more.getText().isEmpty() ? 0 : Math.ceil(figure.prefWidth(-1)) + 6 + Math.ceil(more.prefWidth(-1));
        }

        void place(double x, double y, boolean both) {
            double room = Math.max(0, columnWidth - 2 * PAD), first = Math.min(room, Math.ceil(figure.prefWidth(-1)));
            figure.resizeRelocate(x + PAD, y, first, ROW);
            if (more == null) return;
            more.setVisible(both && !more.getText().isEmpty());
            more.resizeRelocate(x + PAD + first + 6, y, Math.max(0, room - first - 6), ROW);
        }
    }

    private static void tip(Label label, String text) {
        if (text.isBlank()) {
            label.setTooltip(null);
            return;
        }
        if (label.getTooltip() != null && label.getTooltip().getText().equals(text)) return;
        Tooltip tip = new Tooltip(text);
        tip.setWrapText(true);
        tip.setMaxWidth(380);
        label.setTooltip(tip);
    }

    ContextMenu menu() {
        return menu;
    }

    /** The key of the product in the foreground. */
    String chosen() {
        return chosen;
    }

    Optional<Cell> cell(String key, Question question) {
        return sheet.lines().stream().filter(line -> line.name().equals(question.label())).findFirst().map(line -> line.cells().get(key));
    }
}
