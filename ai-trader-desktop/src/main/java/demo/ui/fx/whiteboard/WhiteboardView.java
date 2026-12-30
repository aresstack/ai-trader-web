package demo.ui.fx.whiteboard;

import com.aresstack.aitrader.application.whiteboard.BoardElement;
import com.aresstack.aitrader.application.whiteboard.SvgReader;
import com.aresstack.aitrader.application.whiteboard.Whiteboard;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.ToggleIconButton;
import demo.ui.fx.ui.Toolbar;
import demo.ui.fx.ui.Ui;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Pane;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.Shape;
import javafx.scene.transform.Scale;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The whiteboard's window: the sheet, fitted into the window like a slide, and one row of tools above it. The
 * user draws freehand, arrows, boxes, ellipses and text, moves and deletes any element and undoes any change;
 * SVG comes in from the clipboard or as a dropped file. What an advisor draws appears as it is drawn.
 */
public final class WhiteboardView extends BorderPane implements Presentable {
    /** What the mouse does on the sheet. */
    enum Tool { SELECT, PEN, ARROW, BOX, ELLIPSE, TEXT }

    static final String SELECT_ICON = "M5 3 V18 L9 14.5 L12 21 L14.2 20 L11.2 13.6 H16.5 Z";
    static final String PEN_ICON = "M4 20 L5 15.5 L16 4.5 L19.5 8 L8.5 19 Z M14 6.5 L17.5 10";
    static final String ARROW_ICON = "M5 19 L19 5 M11 5 H19 V13";
    static final String BOX_ICON = "M4 6 H20 V18 H4 Z";
    static final String ELLIPSE_ICON = "M12 5 A8 7 0 1 0 12 19 A8 7 0 1 0 12 5 Z";
    static final String TEXT_ICON = "M5 7 V5 H19 V7 M12 5 V19 M9.5 19 H14.5";
    static final String UNDO_ICON = "M8 6 L3.5 10.5 L8 15 M3.5 10.5 H14.5 A5 5 0 0 1 14.5 20.5 H9";
    static final String REDO_ICON = "M16 6 L20.5 10.5 L16 15 M20.5 10.5 H9.5 A5 5 0 0 0 9.5 20.5 H15";
    static final String TRASH_ICON = "M5 7 H19 M9 7 V4.5 H15 V7 M7 7 L8 20 H16 L17 7 M10.5 10.5 V16.5 M13.5 10.5 V16.5";
    static final String WIPE_ICON = "M4 20 H20 M9 20 L4.5 15.5 L14 6 L20 12 L12 20 M9.5 10.5 L15.5 16.5";

    /** The colours the user draws in; the first is the sheet's ink, which follows the theme. */
    private static final String[][] COLOURS = {{"Tinte", "currentColor"}, {"Rot", "#e06464"}, {"Grün", "#35b88a"},
            {"Blau", "#528bdb"}, {"Gelb", "#e0a84a"}};
    private static final double PEN_WIDTH = 4, TEXT_SIZE = 34;

    private final Whiteboard board;
    private final Pane surface = new Pane();
    private final Group sheet = new Group();
    private final Scale fit = new Scale(1, 1, 0, 0);
    private final Group drawn = new Group();
    private final Group overlay = new Group();
    private final Rectangle frame = new Rectangle();
    private final Map<String, Node> nodes = new LinkedHashMap<>();
    private final ToggleGroup tools = AdvisorMay.name(new ToggleGroup(), "Werkzeug");
    private final IconButton undo = new IconButton(UNDO_ICON, "Rückgängig", "Strg+Z");
    private final IconButton redo = new IconButton(REDO_ICON, "Wiederherstellen", "Strg+Y");
    private final IconButton delete = new IconButton(TRASH_ICON, "Ausgewähltes Element löschen", "Entf");
    private final IconButton wipe = new IconButton(WIPE_ICON, "Alles wegwischen");
    private final IconButton colourButton = new IconButton(Icons.MORE, "Farbe");
    private final ProgressIndicator busy = new ProgressIndicator();
    private final Runnable unlisten;
    private final AtomicBoolean renderQueued = new AtomicBoolean();

    private Tool tool = Tool.SELECT;
    private String colour = COLOURS[0][1];
    private String selected;
    private Point2D pressed;
    private boolean moving;
    private Shape preview;
    private final List<Double> stroke = new ArrayList<>();
    private TextField editor;

    public WhiteboardView(Whiteboard board) {
        this.board = board;
        getStyleClass().add("whiteboard");
        Confidential.mark(sheet);

        Toolbar bar = new Toolbar(toolButton(Tool.SELECT, SELECT_ICON, "Auswählen und verschieben"),
                toolButton(Tool.PEN, PEN_ICON, "Freihand zeichnen"),
                toolButton(Tool.ARROW, ARROW_ICON, "Pfeil"),
                toolButton(Tool.BOX, BOX_ICON, "Kasten"),
                toolButton(Tool.ELLIPSE, ELLIPSE_ICON, "Ellipse"),
                toolButton(Tool.TEXT, TEXT_ICON, "Text"));
        tools.selectToggle(tools.getToggles().get(0));
        // A tool stays chosen: a click on the chosen one does not leave the sheet without any.
        tools.selectedToggleProperty().addListener((observable, before, now) -> {
            if (now == null) tools.selectToggle(before);
            else choose((Tool) now.getUserData());
        });
        colourButton.setId("whiteboard-colour");
        demo.ui.fx.present.AdvisorMay.open(colourButton, () -> colours().getItems())
                .setOnAction(event -> colours().show(colourButton, javafx.geometry.Side.BOTTOM, 0, 2));
        swatch();
        bar.separator();
        bar.getChildren().add(colourButton);
        bar.separator();
        bar.getChildren().addAll(undo, redo, delete, wipe);
        bar.spacer();
        busy.setPrefSize(16, 16);
        busy.setMaxSize(16, 16);
        busy.setMinSize(16, 16);
        Tooltip.install(busy, new Tooltip("Der Berater zeichnet gerade"));
        busy.setId("whiteboard-busy");
        bar.getChildren().add(busy);
        bar.setPadding(new javafx.geometry.Insets(0, Ui.PADDING, 0, Ui.PADDING));
        Ui.clipToBounds(bar);
        setTop(bar);
        undo.setOnAction(event -> board.undo());
        redo.setOnAction(event -> board.redo());
        delete.setOnAction(event -> deleteSelected());
        wipe.setOnAction(event -> {
            select(null);
            board.clear(BoardElement.Author.USER);
        });

        Rectangle paper = new Rectangle(Whiteboard.WIDTH, Whiteboard.HEIGHT);
        paper.getStyleClass().add("board-paper");
        frame.getStyleClass().add("board-selection");
        frame.setMouseTransparent(true);
        frame.setVisible(false);
        overlay.getChildren().add(frame);
        overlay.setMouseTransparent(true);
        sheet.getChildren().addAll(paper, drawn, overlay);
        sheet.getTransforms().add(fit);
        sheet.setManaged(false);
        surface.getStyleClass().add("whiteboard-surface");
        surface.getChildren().add(sheet);
        surface.setMinSize(0, 0);
        Ui.clipToBounds(surface);
        surface.widthProperty().addListener(observable -> fit());
        surface.heightProperty().addListener(observable -> fit());
        surface.setFocusTraversable(true);
        surface.setOnMousePressed(this::press);
        surface.setOnMouseDragged(this::drag);
        surface.setOnMouseReleased(this::release);
        surface.setOnKeyPressed(this::key);
        surface.setOnDragOver(event -> {
            if (event.getDragboard().hasFiles() || event.getDragboard().hasString()) event.acceptTransferModes(TransferMode.COPY);
            event.consume();
        });
        surface.setOnDragDropped(event -> {
            boolean taken = false;
            try {
                if (event.getDragboard().hasFiles()) {
                    for (java.io.File file : event.getDragboard().getFiles()) {
                        if (file.length() < 5_000_000) taken |= take(Files.readString(file.toPath(), StandardCharsets.UTF_8));
                    }
                } else if (event.getDragboard().hasString()) {
                    taken = take(event.getDragboard().getString());
                }
            } catch (java.io.IOException | RuntimeException unreadable) {
                taken = false;
            }
            event.setDropCompleted(taken);
            event.consume();
        });
        setCenter(surface);

        unlisten = board.listen(() -> {
            if (renderQueued.compareAndSet(false, true)) Platform.runLater(this::render);
        });
        render();
    }

    // ── What the window offers beyond the sheet ────────────────

    /** Entries for the window's menu: SVG in and out. */
    public List<MenuItem> options() {
        MenuItem paste = new MenuItem("SVG aus der Zwischenablage einfügen");
        paste.setOnAction(event -> paste());
        MenuItem copy = new MenuItem("Als SVG kopieren");
        copy.setOnAction(event -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(board.svg(false));
            Clipboard.getSystemClipboard().setContent(content);
        });
        MenuItem save = new MenuItem("Als SVG speichern …");
        save.setOnAction(event -> {
            javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
            chooser.setInitialFileName("whiteboard.svg");
            chooser.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("SVG", "*.svg"));
            java.io.File file = chooser.showSaveDialog(getScene() == null ? null : getScene().getWindow());
            if (file == null) return;
            try {
                Files.writeString(file.toPath(), board.svg(false), StandardCharsets.UTF_8);
            } catch (java.io.IOException failure) {
                demo.ui.fx.ui.Dialogs.decorate(new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.ERROR,
                        "Die Datei ließ sich nicht schreiben: " + failure.getMessage())).showAndWait();
            }
        });
        return List.of(paste, copy, save);
    }

    /** Puts SVG text on the board as the user's; false when it holds nothing to draw. */
    boolean take(String svg) {
        try {
            SvgReader.Drawing drawing = SvgReader.read(svg, BoardElement.Author.USER, false).fitted(Whiteboard.WIDTH, Whiteboard.HEIGHT);
            return !board.draw(drawing.elements(), BoardElement.Author.USER).isEmpty();
        } catch (IllegalArgumentException notSvg) {
            return false;
        }
    }

    private void paste() {
        String text = Clipboard.getSystemClipboard().getString();
        if (text != null && !text.isBlank()) take(text);
    }

    public void close() {
        unlisten.run();
    }

    // ── Presentable: an advisor names and frames single elements ──

    @Override public String heading() {
        return "Elemente auf dem Whiteboard";
    }

    @Override public List<Item> items() {
        List<Item> items = new ArrayList<>();
        List<BoardElement> elements = board.elements();
        // Words first: they are what an advisor talks about; shapes follow while there is room.
        for (BoardElement element : elements) {
            if (element.tag().equals("text") && items.size() < 80) items.add(new Item(element.id(), describe(element)));
        }
        for (BoardElement element : elements) {
            if (!element.tag().equals("text") && items.size() < 120) items.add(new Item(element.id(), describe(element)));
        }
        return items;
    }

    @Override public Optional<Spot> show(String id) {
        Node node = nodes.get(id);
        return node == null ? Optional.empty() : Optional.of(new Spot(node, node::getBoundsInLocal));
    }

    @Override public void release() {
    }

    @Override public boolean loading() {
        return board.drawing();
    }

    static String describe(BoardElement element) {
        String who = element.author() == BoardElement.Author.USER ? "vom Nutzer" : "vom Berater";
        String what = switch (element.tag()) {
            case "text" -> "Text „" + element.text().replace('\n', ' ') + "“";
            case "rect" -> "Kasten";
            case "circle" -> "Kreis";
            case "ellipse" -> "Ellipse";
            case "line" -> element.attribute("marker-end").isEmpty() ? "Linie" : "Pfeil";
            case "polygon" -> "Vieleck";
            default -> element.attribute("marker-end").isEmpty() ? "Linienzug" : "Pfeil";
        };
        return what + ", " + who;
    }

    // ── Drawing what the board holds ───────────────────────────

    private void fit() {
        double width = surface.getWidth(), height = surface.getHeight();
        if (width <= 0 || height <= 0) return;
        double margin = 6;
        double scale = Math.max(0.01, Math.min((width - 2 * margin) / Whiteboard.WIDTH, (height - 2 * margin) / Whiteboard.HEIGHT));
        fit.setX(scale);
        fit.setY(scale);
        sheet.setLayoutX(Math.round((width - Whiteboard.WIDTH * scale) / 2));
        sheet.setLayoutY(Math.round((height - Whiteboard.HEIGHT * scale) / 2));
    }

    private void render() {
        renderQueued.set(false);
        nodes.clear();
        List<Node> children = new ArrayList<>();
        for (BoardElement element : board.elements()) {
            Node node = BoardShapes.node(element);
            nodes.put(element.id(), node);
            children.add(node);
        }
        drawn.getChildren().setAll(children);
        if (selected != null && !nodes.containsKey(selected)) selected = null;
        undo.setDisable(!board.canUndo());
        redo.setDisable(!board.canRedo());
        wipe.setDisable(board.elements().isEmpty());
        busy.setVisible(board.drawing());
        mark();
    }

    /** Draws the frame around the selected element, where it is right now. */
    private void mark() {
        Node node = selected == null ? null : nodes.get(selected);
        delete.setDisable(node == null);
        frame.setVisible(node != null);
        if (node == null) return;
        Bounds bounds = node.getBoundsInParent();
        frame.setX(bounds.getMinX() - 6);
        frame.setY(bounds.getMinY() - 6);
        frame.setWidth(bounds.getWidth() + 12);
        frame.setHeight(bounds.getHeight() + 12);
    }

    private void select(String id) {
        selected = id;
        mark();
    }

    /** The id of the selected element, or null; for tests. */
    String selected() {
        return selected;
    }

    private void deleteSelected() {
        if (selected == null) return;
        String id = selected;
        select(null);
        board.erase(List.of(id), BoardElement.Author.USER);
    }

    // ── Tools ──────────────────────────────────────────────────

    private ToggleIconButton toolButton(Tool which, String icon, String tooltip) {
        ToggleIconButton button = new ToggleIconButton(icon, tooltip);
        button.setUserData(which);
        button.setToggleGroup(tools);
        button.setId("whiteboard-tool-" + which.name().toLowerCase(java.util.Locale.ROOT));
        return button;
    }

    void choose(Tool which) {
        commitText();
        tool = which;
        if (which != Tool.SELECT) select(null);
        surface.setCursor(which == Tool.SELECT ? javafx.scene.Cursor.DEFAULT : which == Tool.TEXT ? javafx.scene.Cursor.TEXT
                : javafx.scene.Cursor.CROSSHAIR);
        for (javafx.scene.control.Toggle toggle : tools.getToggles()) {
            if (toggle.getUserData() == which && tools.getSelectedToggle() != toggle) tools.selectToggle(toggle);
        }
    }

    private ContextMenu colours() {
        ContextMenu menu = new ContextMenu();
        for (String[] choice : COLOURS) {
            MenuItem item = new MenuItem(choice[0], dot(choice[1]));
            item.setOnAction(event -> {
                colour = choice[1];
                swatch();
                // The selected element takes the colour too, as in any drawing program.
                if (selected != null) board.element(selected).ifPresent(element -> board.replace(recoloured(element, colour)));
            });
            menu.getItems().add(item);
        }
        return menu;
    }

    private void swatch() {
        colourButton.setGraphic(dot(colour));
    }

    private static Node dot(String colour) {
        Circle dot = new Circle(5);
        if (colour.equals("currentColor")) dot.getStyleClass().add("board-ink-fill");
        else dot.setFill(javafx.scene.paint.Color.web(colour));
        return dot;
    }

    private static BoardElement recoloured(BoardElement element, String colour) {
        boolean filled = element.tag().equals("text") || !element.attribute("fill").isEmpty() && !element.attribute("fill").equals("none");
        BoardElement changed = filled ? element.with("fill", colour) : element;
        return !element.attribute("stroke").isEmpty() && !element.attribute("stroke").equals("none") || !filled
                ? changed.with("stroke", colour) : changed;
    }

    // ── Mouse and keys ─────────────────────────────────────────

    private Point2D onSheet(MouseEvent event) {
        return sheet.parentToLocal(event.getX(), event.getY());
    }

    private void press(MouseEvent event) {
        if (event.getButton() != MouseButton.PRIMARY) return;
        commitText();
        surface.requestFocus();
        Point2D point = onSheet(event);
        pressed = point;
        moving = false;
        switch (tool) {
            case SELECT -> {
                String hit = hit(point);
                select(hit);
                if (hit != null && event.getClickCount() == 2) {
                    board.element(hit).filter(element -> element.tag().equals("text")).ifPresent(this::edit);
                    pressed = null;
                }
            }
            case TEXT -> {
                write(point, null);
                pressed = null;
            }
            case PEN -> {
                stroke.clear();
                stroke.add(point.getX());
                stroke.add(point.getY());
                preview(new javafx.scene.shape.Polyline());
            }
            case ARROW -> preview(new javafx.scene.shape.Line(point.getX(), point.getY(), point.getX(), point.getY()));
            case BOX -> preview(new Rectangle(point.getX(), point.getY(), 0, 0));
            case ELLIPSE -> preview(new javafx.scene.shape.Ellipse(point.getX(), point.getY(), 0, 0));
        }
        event.consume();
    }

    private void drag(MouseEvent event) {
        if (pressed == null) return;
        Point2D point = onSheet(event);
        switch (tool) {
            case SELECT -> {
                Node node = selected == null ? null : nodes.get(selected);
                if (node == null) return;
                moving = true;
                node.setTranslateX(point.getX() - pressed.getX());
                node.setTranslateY(point.getY() - pressed.getY());
                mark();
            }
            case PEN -> {
                int size = stroke.size();
                if (Math.hypot(point.getX() - stroke.get(size - 2), point.getY() - stroke.get(size - 1)) < 2.5) return;
                stroke.add(point.getX());
                stroke.add(point.getY());
                ((javafx.scene.shape.Polyline) preview).getPoints().setAll(stroke);
            }
            case ARROW -> {
                ((javafx.scene.shape.Line) preview).setEndX(point.getX());
                ((javafx.scene.shape.Line) preview).setEndY(point.getY());
            }
            case BOX -> {
                Rectangle box = (Rectangle) preview;
                box.setX(Math.min(pressed.getX(), point.getX()));
                box.setY(Math.min(pressed.getY(), point.getY()));
                box.setWidth(Math.abs(point.getX() - pressed.getX()));
                box.setHeight(Math.abs(point.getY() - pressed.getY()));
            }
            case ELLIPSE -> {
                javafx.scene.shape.Ellipse ellipse = (javafx.scene.shape.Ellipse) preview;
                ellipse.setCenterX((pressed.getX() + point.getX()) / 2);
                ellipse.setCenterY((pressed.getY() + point.getY()) / 2);
                ellipse.setRadiusX(Math.abs(point.getX() - pressed.getX()) / 2);
                ellipse.setRadiusY(Math.abs(point.getY() - pressed.getY()) / 2);
            }
            default -> { }
        }
        event.consume();
    }

    private void release(MouseEvent event) {
        if (pressed == null) return;
        Point2D point = onSheet(event);
        Point2D from = pressed;
        pressed = null;
        if (preview != null) {
            overlay.getChildren().remove(preview);
            preview = null;
        }
        Map<String, String> look = new LinkedHashMap<>();
        switch (tool) {
            case SELECT -> {
                if (moving && selected != null) {
                    String id = selected;
                    board.element(id).ifPresent(element -> board.replace(element.moved(point.getX() - from.getX(), point.getY() - from.getY())));
                }
                moving = false;
            }
            case PEN -> {
                if (stroke.size() < 4) return;
                StringBuilder d = new StringBuilder();
                for (int i = 0; i < stroke.size(); i += 2) {
                    d.append(i == 0 ? "M" : " L").append(BoardElement.number(stroke.get(i))).append(' ').append(BoardElement.number(stroke.get(i + 1)));
                }
                look.put("d", d.toString());
                add("path", line(look), "");
            }
            case ARROW -> {
                if (from.distance(point) < 6) return;
                look.put("x1", BoardElement.number(from.getX()));
                look.put("y1", BoardElement.number(from.getY()));
                look.put("x2", BoardElement.number(point.getX()));
                look.put("y2", BoardElement.number(point.getY()));
                look.put("marker-end", "arrow");
                add("line", line(look), "");
            }
            case BOX -> {
                if (Math.abs(point.getX() - from.getX()) < 6 || Math.abs(point.getY() - from.getY()) < 6) return;
                look.put("x", BoardElement.number(Math.min(from.getX(), point.getX())));
                look.put("y", BoardElement.number(Math.min(from.getY(), point.getY())));
                look.put("width", BoardElement.number(Math.abs(point.getX() - from.getX())));
                look.put("height", BoardElement.number(Math.abs(point.getY() - from.getY())));
                look.put("rx", "8");
                add("rect", line(look), "");
            }
            case ELLIPSE -> {
                if (Math.abs(point.getX() - from.getX()) < 6 || Math.abs(point.getY() - from.getY()) < 6) return;
                look.put("cx", BoardElement.number((from.getX() + point.getX()) / 2));
                look.put("cy", BoardElement.number((from.getY() + point.getY()) / 2));
                look.put("rx", BoardElement.number(Math.abs(point.getX() - from.getX()) / 2));
                look.put("ry", BoardElement.number(Math.abs(point.getY() - from.getY()) / 2));
                add("ellipse", line(look), "");
            }
            default -> { }
        }
        event.consume();
    }

    private Map<String, String> line(Map<String, String> geometry) {
        geometry.put("fill", "none");
        geometry.put("stroke", colour);
        geometry.put("stroke-width", BoardElement.number(PEN_WIDTH));
        geometry.put("stroke-linecap", "round");
        geometry.put("stroke-linejoin", "round");
        return geometry;
    }

    private void add(String tag, Map<String, String> attributes, String text) {
        board.draw(List.of(new BoardElement("", BoardElement.Author.USER, tag, attributes, text)), BoardElement.Author.USER);
    }

    private void preview(Shape shape) {
        shape.setFill(null);
        if (colour.equals("currentColor")) shape.getStyleClass().add("board-ink-stroke");
        else shape.setStroke(javafx.scene.paint.Color.web(colour));
        shape.setStrokeWidth(PEN_WIDTH);
        shape.setStrokeLineCap(javafx.scene.shape.StrokeLineCap.ROUND);
        shape.setStrokeLineJoin(javafx.scene.shape.StrokeLineJoin.ROUND);
        preview = shape;
        overlay.getChildren().add(shape);
    }

    /** The topmost element under a point of the sheet; thin lines are caught a few units beside them too. */
    private String hit(Point2D point) {
        List<Node> children = drawn.getChildren();
        double reach = 7;
        double[][] around = {{0, 0}, {reach, 0}, {-reach, 0}, {0, reach}, {0, -reach}, {reach, reach}, {-reach, -reach}, {reach, -reach}, {-reach, reach}};
        for (int i = children.size() - 1; i >= 0; i--) {
            Node node = children.get(i);
            for (double[] offset : around) {
                try {
                    if (node.contains(node.parentToLocal(point.getX() + offset[0], point.getY() + offset[1]))) return (String) node.getUserData();
                } catch (RuntimeException notInvertible) {
                    break;
                }
            }
        }
        return null;
    }

    private void key(KeyEvent event) {
        if (editor != null) return;
        if (event.getCode() == KeyCode.DELETE || event.getCode() == KeyCode.BACK_SPACE) deleteSelected();
        else if (event.isShortcutDown() && event.getCode() == KeyCode.Z && event.isShiftDown()) board.redo();
        else if (event.isShortcutDown() && event.getCode() == KeyCode.Z) board.undo();
        else if (event.isShortcutDown() && event.getCode() == KeyCode.Y) board.redo();
        else if (event.isShortcutDown() && event.getCode() == KeyCode.V) paste();
        else if (event.getCode() == KeyCode.ESCAPE) select(null);
        else return;
        event.consume();
    }

    // ── Text ───────────────────────────────────────────────────

    private void edit(BoardElement element) {
        Node node = nodes.get(element.id());
        if (node == null) return;
        Bounds bounds = node.getBoundsInParent();
        write(new Point2D(bounds.getMinX(), bounds.getMinY() + bounds.getHeight() / 2), element);
    }

    /** Opens a field on the sheet; Enter or a click elsewhere puts its words on the board, Escape drops them. */
    private void write(Point2D at, BoardElement existing) {
        TextField field = new TextField(existing == null ? "" : existing.text().replace('\n', ' '));
        field.getStyleClass().add("whiteboard-editor");
        field.setId("whiteboard-editor");
        Point2D place = sheet.localToParent(at);
        field.setManaged(false);
        double height = 28;
        field.resizeRelocate(Math.max(0, Math.min(place.getX(), surface.getWidth() - 240)), Math.max(0, place.getY() - height / 2), 240, height);
        field.setUserData(new Object[]{at, existing});
        field.setOnAction(event -> commitText());
        field.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                surface.getChildren().remove(field);
                editor = null;
                event.consume();
            }
        });
        editor = field;
        surface.getChildren().add(field);
        field.requestFocus();
    }

    /** Takes the open text field's words onto the board; nothing when no field is open. */
    void commitText() {
        TextField field = editor;
        if (field == null) return;
        editor = null;
        surface.getChildren().remove(field);
        Object[] data = (Object[]) field.getUserData();
        Point2D at = (Point2D) data[0];
        BoardElement existing = (BoardElement) data[1];
        String words = field.getText() == null ? "" : field.getText().strip();
        if (existing != null) {
            if (words.isEmpty()) board.erase(List.of(existing.id()), BoardElement.Author.USER);
            else board.replace(existing.withText(words));
            return;
        }
        if (words.isEmpty()) return;
        Map<String, String> look = new LinkedHashMap<>();
        look.put("x", BoardElement.number(at.getX()));
        look.put("y", BoardElement.number(at.getY() + TEXT_SIZE * 0.35));
        look.put("font-size", BoardElement.number(TEXT_SIZE));
        look.put("fill", colour);
        add("text", look, words);
    }

    /** The open text field, or null; for tests. */
    TextField editor() {
        return editor;
    }

    Pane surface() {
        return surface;
    }

    Group sheet() {
        return sheet;
    }
}
