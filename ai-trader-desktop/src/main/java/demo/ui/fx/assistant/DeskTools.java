package demo.ui.fx.assistant;

import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.Discretion;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import demo.ui.fx.present.ViewTools;
import demo.ui.fx.workspace.FxPerspectives;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.SnapshotParameters;
import javafx.scene.control.Labeled;
import javafx.scene.control.TextInputControl;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import javafx.scene.text.Text;
import javafx.scene.transform.Transform;
import javafx.stage.Stage;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * The first tools of the desk: what it shows right now, as a picture and as facts. Both only
 * look; nothing here changes the workspace or touches an order.
 */
public final class DeskTools {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int DEFAULT_WIDTH = 1400;

    private DeskTools() {
    }

    public static DeskToolbox create(Stage stage, FxPerspectives perspectives) {
        DeskToolbox toolbox = new DeskToolbox();
        return toolbox
                .topic(ToolTopic.of("conversation", "what the user and you said on earlier days", "",
                        "gestern", "vorgestern", "letzte woche", "letztes mal", "letztens", "neulich", "damals", "vorhin", "wie besprochen", "besprochen",
                        "hatten wir", "hast du gesagt", "hattest du", "erinner"))
                .topic(ToolTopic.of("desk", "what is on the user's screen right now, as a picture and as a list of windows", ""))
                .topic(ToolTopic.of("advisor", "the user's conversation with an advisor, for somebody outside the program: read it and answer there", ""))
                .topic(ToolTopic.of("work", "tasks an advisor hands to somebody outside the program", ""))
                .register(new DeskTool("desk_screenshot",
                        "A picture of the application window as the user sees it right now.",
                        List.of(new DeskTool.Parameter("max_width",
                                "Widest picture in pixels; a wider window is scaled down. Default " + DEFAULT_WIDTH + ".",
                                DeskTool.Kind.NUMBER, false)),
                        arguments -> onFx(() -> screenshot(stage, width(arguments.get("max_width")), toolbox.discretion()))))
                .register(DeskTool.of("desk_state",
                        "The window, the perspectives and the panels of the active perspective with their place and "
                                + "selection, and the windows of other perspectives beside the main window, as JSON.",
                        arguments -> onFx(() -> DeskToolResult.text(state(stage, perspectives)))))
                .register(new DeskTool("advisor_say",
                        "Say something as one of the advisors in the assistant window, e.g. as the research "
                                + "advisor (id forschung). The user reads it in that advisor's tab.",
                        List.of(new DeskTool.Parameter("advisor", "Id of the advisor: politik, handel or forschung.",
                                        DeskTool.Kind.TEXT, true),
                                new DeskTool.Parameter("text", "What the advisor says, in the user's language.",
                                        DeskTool.Kind.TEXT, true)),
                        arguments -> DeskToolResult.text("gesagt als Nachricht " + Staff.desk().say(
                                String.valueOf(arguments.get("advisor")), String.valueOf(arguments.get("text"))).number())))
                .register(new DeskTool("advisor_asked",
                        "What the user wrote to an advisor in the assistant window, one line per message as "
                                + "'number: text'. Pass the number of the last message you have read to get only newer ones. "
                                + "With new messages comes the advisor's role: who it is and how it answers; "
                                + "answer in that role.",
                        List.of(new DeskTool.Parameter("advisor", "Id of the advisor: politik, handel or forschung.",
                                        DeskTool.Kind.TEXT, true),
                                new DeskTool.Parameter("after", "Number of the last message already read. Default 0.",
                                        DeskTool.Kind.NUMBER, false)),
                        arguments -> DeskToolResult.text(asked(String.valueOf(arguments.get("advisor")),
                                arguments.get("after")))))
                .register(new DeskTool("conversation_read",
                        "Earlier parts of the user's conversation with an advisor, which goes on for days and is "
                                + "kept. An advisor's model sees only the running part; read here when the user refers "
                                + "to something older. Without day and search: the days with messages and what was "
                                + "said on the last day before the running part. Lines are 'time speaker: text'.",
                        List.of(new DeskTool.Parameter("advisor", "Id of the advisor: politik, handel or forschung.",
                                        DeskTool.Kind.TEXT, true),
                                new DeskTool.Parameter("day", "Day to read, as 2026-12-24.", DeskTool.Kind.TEXT, false),
                                new DeskTool.Parameter("search", "Words that all have to stand in a message; the "
                                        + "newest matches come first.", DeskTool.Kind.TEXT, false)),
                        arguments -> DeskToolResult.text(earlier(String.valueOf(arguments.get("advisor")),
                                arguments.get("day"), arguments.get("search")))))
                .register(new DeskTool("work_wait",
                        "Wait for a task an advisor hands to you instead of to its large model (the user switched "
                                + "that on for the research advisor). Returns the task with its id and the "
                                + "conversation before it, or 'nichts' when none arrived in time. Answer it with "
                                + "work_done; the advisor waits about three minutes and then tells the user that "
                                + "nobody answered.",
                        List.of(new DeskTool.Parameter("wait_seconds", "How long to wait for a task, 0 to 85. Default 60.",
                                DeskTool.Kind.NUMBER, false)),
                        arguments -> DeskToolResult.text(work(arguments.get("wait_seconds")))))
                .register(new DeskTool("work_done",
                        "Answer a task fetched with work_done's counterpart work_wait. The advisor's fast model "
                                + "passes your result on to the user in its own short words, also aloud.",
                        List.of(new DeskTool.Parameter("id", "The task's id.", DeskTool.Kind.NUMBER, true),
                                new DeskTool.Parameter("text", "The result, in the user's language.",
                                        DeskTool.Kind.TEXT, true)),
                        arguments -> DeskToolResult.text(Staff.outsideWork().done(
                                (long) Double.parseDouble(String.valueOf(arguments.get("id"))),
                                String.valueOf(arguments.get("text")))
                                ? "angekommen" : "zu spät: auf diese Aufgabe wartet niemand mehr")));
    }

    private static String work(Object waitSeconds) {
        double seconds = waitSeconds instanceof Number number ? number.doubleValue()
                : waitSeconds == null || waitSeconds.toString().isBlank() ? 60 : Double.parseDouble(waitSeconds.toString());
        var task = Staff.outsideWork().next(java.time.Duration.ofMillis((long) (Math.max(0, Math.min(85, seconds)) * 1000)));
        if (task.isEmpty()) return "nichts";
        StringBuilder text = new StringBuilder("id: ").append(task.get().id()).append('\n')
                .append("berater: ").append(task.get().advisorId()).append('\n')
                .append("auftrag: ").append(task.get().task().replace('\n', ' ')).append('\n').append("gespraech:");
        var turns = task.get().conversation();
        for (var turn : turns.subList(Math.max(0, turns.size() - 8), turns.size())) {
            text.append("\n  ").append(turn.user() ? "Nutzer: " : "Berater: ").append(turn.text().replace('\n', ' '));
        }
        return text.toString();
    }

    private static String earlier(String advisor, Object day, Object search) {
        if (Staff.desk().advisor(advisor).isEmpty()) {
            throw new IllegalArgumentException("Kein Berater heißt „" + advisor + "“. Es gibt: " + String.join(", ",
                    Staff.desk().staff().stream().map(com.aresstack.aitrader.application.advisors.Advisor::id).toList()) + ".");
        }
        return com.aresstack.aitrader.application.advisors.AdvisorHistory.read(Staff.desk().conversation(advisor),
                java.time.ZoneId.systemDefault(), day == null ? null : day.toString(), search == null ? null : search.toString());
    }

    private static String asked(String advisor, Object after) {
        long number = after instanceof Number value ? value.longValue()
                : after == null || after.toString().isBlank() ? 0 : (long) Double.parseDouble(after.toString());
        if (Staff.desk().advisor(advisor).isEmpty()) {
            throw new IllegalArgumentException("Kein Berater heißt „" + advisor + "“. Es gibt: " + String.join(", ",
                    Staff.desk().staff().stream().map(com.aresstack.aitrader.application.advisors.Advisor::id).toList()) + ".");
        }
        StringBuilder lines = new StringBuilder();
        for (var message : Staff.desk().asked(advisor, number)) {
            lines.append(message.number()).append(": ").append(message.text().replace('\n', ' ')).append('\n');
        }
        if (lines.length() == 0) return "nichts Neues";
        // Whoever answers from outside plays the same advisor as the application's own models, and has all tools at once.
        var who = Staff.desk().advisor(advisor).orElseThrow();
        return lines.toString().stripTrailing() + "\n\nrolle (so antwortet dieser Berater, mit advisor_say):\n"
                + com.aresstack.aitrader.application.advisors.AdvisorBrief.of(who, java.time.LocalDate.now(), true) + Staff.guides();
    }

    private static int width(Object value) {
        double requested = value instanceof Number number ? number.doubleValue()
                : value == null || value.toString().isBlank() ? DEFAULT_WIDTH : Double.parseDouble(value.toString());
        return (int) Math.max(320, Math.min(4096, requested));
    }

    private static DeskToolResult screenshot(Stage stage, int maxWidth, Discretion discretion) throws Exception {
        if (stage.getScene() == null) throw new IllegalStateException("The window has no content yet");
        Parent root = stage.getScene().getRoot();
        double width = root.getLayoutBounds().getWidth();
        double height = root.getLayoutBounds().getHeight();
        if (width < 1 || height < 1) throw new IllegalStateException("The window is not laid out yet");
        double scale = Math.min(1, maxWidth / width);
        SnapshotParameters parameters = new SnapshotParameters();
        parameters.setTransform(Transform.scale(scale, scale));
        // The window alone, without what reaches beyond its edges.
        parameters.setViewport(new Rectangle2D(0, 0, width * scale, height * scale));
        parameters.setFill(Color.TRANSPARENT);
        WritableImage picture = root.snapshot(parameters, null);
        int pixelWidth = (int) picture.getWidth();
        int pixelHeight = (int) picture.getHeight();
        int[] pixels = new int[pixelWidth * pixelHeight];
        picture.getPixelReader().getPixels(0, 0, pixelWidth, pixelHeight, PixelFormat.getIntArgbInstance(), pixels, 0, pixelWidth);
        BufferedImage buffered = new BufferedImage(pixelWidth, pixelHeight, BufferedImage.TYPE_INT_ARGB);
        buffered.setRGB(0, 0, pixelWidth, pixelHeight, pixels, 0, pixelWidth);
        List<Bounds> kept = new ArrayList<>();
        saying(root, discretion, kept);
        Graphics2D over = buffered.createGraphics();
        over.setColor(java.awt.Color.GRAY);
        for (Bounds area : kept) {
            over.fillRect((int) Math.floor(area.getMinX() * scale), (int) Math.floor(area.getMinY() * scale),
                    (int) Math.ceil(area.getWidth() * scale) + 1, (int) Math.ceil(area.getHeight() * scale) + 1);
        }
        over.dispose();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(buffered, "png", bytes);
        return new DeskToolResult.Picture(bytes.toByteArray(),
                "Fenster " + (int) width + "×" + (int) height + " px, Bild " + pixelWidth + "×" + pixelHeight + " px"
                        + (kept.isEmpty() ? "" : ". Depotnummern sind grau abgedeckt"));
    }

    /** Where the window says something the tools keep to themselves; a label counts with all it would say if it had the room. */
    static void saying(Node node, Discretion discretion, List<Bounds> areas) {
        if (!node.isVisible()) return;
        String said = node instanceof Labeled label ? label.getText() : node instanceof Text text ? text.getText()
                : node instanceof TextInputControl field ? field.getText() : null;
        if (discretion.in(said)) areas.add(node.localToScene(node.getLayoutBounds()));
        else if (node instanceof Parent parent) for (Node child : parent.getChildrenUnmodifiable()) saying(child, discretion, areas);
    }

    private static String state(Stage stage, FxPerspectives perspectives) throws Exception {
        ObjectNode root = JSON.createObjectNode();
        root.put("time", OffsetDateTime.now().truncatedTo(ChronoUnit.SECONDS).toString());
        ObjectNode window = root.putObject("window");
        window.put("title", stage.getTitle());
        window.put("width", (int) stage.getWidth());
        window.put("height", (int) stage.getHeight());
        window.put("maximized", stage.isMaximized());
        window.put("focused", stage.isFocused());
        ArrayNode tabs = root.putArray("perspectives");
        for (FxPerspectives.Tab tab : perspectives.tabs()) {
            tabs.addObject().put("id", tab.id()).put("name", tab.name()).put("active", tab.id().equals(perspectives.activeId()));
        }
        WorkspaceState state = perspectives.active().state();
        ObjectNode active = root.putObject("active");
        active.put("id", state.perspectiveId());
        active.put("name", state.name());
        active.put("connection", String.valueOf(state.connection()));
        // The order ticket shows it; every other instrument on screen stands with its window.
        state.selection(WorkspaceState.DEFAULT_GROUP).ifPresent(selection -> describe(active.putObject("pickedInList"), selection));
        ArrayNode panels = active.putArray("panels");
        for (PanelState panel : state.panels()) describe(panels.addObject(), state, panel);
        for (WorkspaceState other : perspectives.alsoOnScreen()) {
            for (PanelState panel : other.outside()) describe(root.withArray("besideTheMainWindow").addObject().put("perspective", other.name()), other, panel);
        }
        return JSON.writerWithDefaultPrettyPrinter().writeValueAsString(root);
    }

    private static void describe(ObjectNode node, WorkspaceState state, PanelState panel) {
        node.put("id", panel.panelId());
        node.put("kind", panel.kind().id());
        node.put("label", panel.label());
        String slot = state.placement(panel.panelId());
        boolean center = state.inCenter(panel.panelId());
        node.put("place", center ? "center" : slot);
        node.put("shown", center ? !panel.minimized() : state.tools().isOpen(panel.panelId()));
        if (center) {
            node.put("maximized", panel.maximized());
            node.put("minimized", panel.minimized());
            node.put("undocked", panel.undocked());
            if (panel.bounds() != null) node.put("bounds", panel.bounds().toString());
        }
        if (panel.kind().linkable()) node.put("link", ViewTools.link(panel));
        String narrowed = state.scopeOf(panel).name();
        if (!narrowed.isEmpty()) node.put("narrowedTo", narrowed);
        state.subjectOf(panel.panelId()).ifPresent(selection -> describe(node.putObject("selection"), selection));
    }

    private static void describe(ObjectNode node, Selection selection) {
        node.put("instrument", selection.instrument().name());
        node.put("instrumentId", selection.instrument().id());
        if (selection.listing() != null) node.put("exchange", selection.listing().exchangeId());
    }

    /** Runs on the JavaFX thread and waits for the result; tools are called from server threads. */
    static <T> T onFx(Callable<T> task) throws Exception {
        if (Platform.isFxApplicationThread()) return task.call();
        CompletableFuture<T> result = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                result.complete(task.call());
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        });
        try {
            return result.get(15, TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException failure) {
            throw failure.getCause() instanceof Exception cause ? cause : failure;
        }
    }
}
