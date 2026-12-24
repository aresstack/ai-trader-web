package demo.ui.fx.tool;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorDesk;
import com.aresstack.aitrader.application.advisors.AdvisorMessage;
import demo.ui.fx.assistant.AdvisorPortrait;
import demo.ui.fx.assistant.Staff;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The staff: one tab per advisor, each with its picture, its field and its own conversation, as with the advisors
 * of a strategy game. What the user writes goes to the chosen advisor. An advisor without a model says so once
 * instead of staying silent; the development advisor is answered from outside the application through the desk's
 * tools and appears here like the others.
 */
public final class AssistantTool implements AutoCloseable {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY);

    private final BorderPane root = new BorderPane();
    private final AdvisorDesk desk;
    private final Map<String, ToggleButton> tabs = new LinkedHashMap<>();
    private final VBox transcript = new VBox(8);
    private final ScrollPane scroll = new ScrollPane(transcript);
    private final HBox heading = new HBox(10);
    private final TextField input = new TextField();
    private final AutoCloseable listening;
    private Advisor chosen;

    public AssistantTool(FxWorkspace workspace) {
        this(Staff.desk());
    }

    /** @param desk the conversations to show; tests and the design preview pass their own */
    public AssistantTool(AdvisorDesk desk) {
        this.desk = desk;
        root.getStyleClass().add("advisors");

        HBox tabBar = new HBox(4);
        tabBar.getStyleClass().add("advisor-tabs");
        ToggleGroup group = new ToggleGroup();
        for (Advisor advisor : desk.staff()) {
            ToggleButton tab = new ToggleButton(advisor.name(), AdvisorPortrait.of(advisor, 22));
            tab.getStyleClass().add("advisor-tab");
            tab.setToggleGroup(group);
            tab.setFocusTraversable(false);
            tab.setTooltip(new Tooltip(advisor.title() + " · " + advisor.field()));
            tab.setStyle("-advisor-colour: " + web(AdvisorPortrait.colour(advisor)) + ";");
            tab.setOnAction(event -> {
                // A toggle group lets the user switch the chosen one off; one advisor is always chosen.
                tab.setSelected(true);
                choose(advisor);
            });
            tabs.put(advisor.id(), tab);
            tabBar.getChildren().add(tab);
        }

        heading.getStyleClass().add("advisor-heading");
        heading.setAlignment(Pos.CENTER_LEFT);
        VBox top = new VBox(tabBar, heading);
        root.setTop(top);

        transcript.getStyleClass().add("advisor-transcript");
        transcript.setFillWidth(true);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("advisor-scroll");
        root.setCenter(scroll);

        input.setPromptText("Nachricht …");
        input.setOnAction(event -> send());
        HBox.setHgrow(input, Priority.ALWAYS);
        Button send = new Button();
        send.setGraphic(Icons.of(Icons.SEND, 14));
        send.getStyleClass().add("icon-button");
        send.setFocusTraversable(false);
        send.setOnAction(event -> send());
        HBox composer = new HBox(input, send);
        composer.getStyleClass().add("chat-composer");
        composer.setAlignment(Pos.CENTER_LEFT);
        BorderPane.setMargin(composer, new Insets(6, 8, 8, 8));
        root.setBottom(composer);

        listening = desk.onMessage(message -> Platform.runLater(() -> arrived(message)));
        choose(desk.staff().get(0));
    }

    /** Shows the advisor's picture, field and conversation. */
    private void choose(Advisor advisor) {
        chosen = advisor;
        tabs.forEach((id, tab) -> tab.setSelected(id.equals(advisor.id())));
        Label title = new Label(advisor.title());
        title.getStyleClass().add("advisor-title");
        Label field = new Label(advisor.field());
        field.getStyleClass().add("advisor-field");
        field.setWrapText(true);
        VBox words = new VBox(2, title, field);
        HBox.setHgrow(words, Priority.ALWAYS);
        heading.getChildren().setAll(AdvisorPortrait.of(advisor, 56), words);
        input.setPromptText("Frage an den " + advisor.title() + " …");
        transcript.getChildren().clear();
        for (AdvisorMessage message : desk.conversation(advisor.id())) transcript.getChildren().add(bubble(message));
        toEnd();
    }

    private void send() {
        String text = input.getText();
        if (text == null || text.isBlank() || chosen == null) return;
        input.clear();
        boolean first = desk.conversation(chosen.id()).stream()
                .noneMatch(message -> message.speaker() == AdvisorMessage.Speaker.USER);
        desk.ask(chosen.id(), text);
        // Nobody answers for this advisor yet. Say so once, in its own voice, rather than leave the question hanging.
        if (first && chosen.answer() == Advisor.Answer.MODEL) {
            desk.say(chosen.id(), "Ich habe noch kein Sprachmodell und kann dir nicht antworten. "
                    + "Deine Frage bleibt hier stehen.");
        }
    }

    private void arrived(AdvisorMessage message) {
        ToggleButton tab = tabs.get(message.advisorId());
        if (chosen != null && chosen.id().equals(message.advisorId())) {
            transcript.getChildren().add(bubble(message));
            toEnd();
        } else if (tab != null && message.speaker() == AdvisorMessage.Speaker.ADVISOR
                && !tab.getStyleClass().contains("unread")) {
            // The advisor said something while another one was on screen.
            tab.getStyleClass().add("unread");
        }
        if (tab != null && chosen != null && chosen.id().equals(message.advisorId())) tab.getStyleClass().remove("unread");
    }

    private Node bubble(AdvisorMessage message) {
        boolean user = message.speaker() == AdvisorMessage.Speaker.USER;
        Label text = new Label(message.text());
        text.setWrapText(true);
        Label time = new Label(TIME.format(message.time().atZone(ZoneId.systemDefault())));
        time.getStyleClass().add("advisor-time");
        VBox bubble = new VBox(2, text, time);
        bubble.getStyleClass().add("chat-bubble");
        if (user) bubble.getStyleClass().add("user");
        bubble.setMaxWidth(Region.USE_PREF_SIZE);
        Region gap = new Region();
        gap.setMinWidth(28);
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox row = user ? new HBox(gap, bubble) : new HBox(8, portrait(message), bubble, gap);
        row.setAlignment(Pos.TOP_LEFT);
        HBox.setHgrow(bubble, Priority.SOMETIMES);
        return row;
    }

    private Node portrait(AdvisorMessage message) {
        return desk.advisor(message.advisorId()).map(advisor -> AdvisorPortrait.of(advisor, 26)).orElseGet(Region::new);
    }

    private void toEnd() {
        tabs.get(chosen.id()).getStyleClass().remove("unread");
        // The new bubble has no height before the next layout pass; scroll after it.
        Platform.runLater(() -> scroll.setVvalue(1));
    }

    private static String web(Color colour) {
        return String.format(Locale.ROOT, "#%02x%02x%02x", Math.round(colour.getRed() * 255),
                Math.round(colour.getGreen() * 255), Math.round(colour.getBlue() * 255));
    }

    public Node node() {
        return root;
    }

    @Override public void close() {
        try {
            listening.close();
        } catch (Exception ignored) {
            // Removing a listener cannot fail.
        }
    }
}
