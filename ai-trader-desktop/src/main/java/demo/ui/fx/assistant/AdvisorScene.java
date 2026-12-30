package demo.ui.fx.assistant;

import com.aresstack.aitrader.application.advisors.Advisor;
import demo.ui.fx.setup.report.Confidential;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundFill;
import javafx.scene.layout.BackgroundImage;
import javafx.scene.layout.BackgroundPosition;
import javafx.scene.layout.BackgroundRepeat;
import javafx.scene.layout.BackgroundSize;
import javafx.scene.layout.CornerRadii;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.Rectangle;

import java.util.HashMap;
import java.util.Map;

/**
 * The advisor where one meets it: large in the window, in front of its own surroundings, and what it says in a
 * half transparent speech bubble below the face, never over it. Three things are exchangeable without touching
 * this class:
 * <ul>
 *   <li>the figure: a moving one from {@link AdvisorPresence} when somebody draws figures, the still portrait
 *       otherwise and whenever the moving one has nothing to show;</li>
 *   <li>the surroundings: a picture {@code <id>-scene.jpg} or {@code .png} beside the portraits, a calm area in
 *       the advisor's colour until there is one;</li>
 *   <li>what is in the bubble: the caller sets it.</li>
 * </ul>
 * For reading, {@link #setReading} lets figure and surroundings fade so far that a text in front of them is easy
 * to read while they can still be made out. In a very low window the figure gives way and the bubble stays.
 */
public final class AdvisorScene extends Pane {
    private static final double MARGIN = 12;
    /** Below this edge length a figure is not worth showing. */
    private static final double SMALLEST_FIGURE = 96;
    /** The share of the figure's height, from its lower edge, that the bubble may cover: chest, not face. */
    private static final double COVERED = 0.30;

    private final Region backdrop = new Region();
    private final ImageView portrait = new ImageView();
    private final StackPane figure = new StackPane(portrait);
    private final Region veil = new Region();
    private final MarkedText words = new MarkedText("advisor-words-text");
    private final ScrollPane wordsScroll = new ScrollPane(words);
    private final StackPane bubble = new StackPane(wordsScroll);
    private final Map<String, AdvisorPresence> presences = new HashMap<>();
    private AdvisorPresence presence;
    /** The figure of the advisor on the phone, for the voice's own thread; null outside a call or without one. */
    private volatile AdvisorPresence onThePhone;
    private Advisor advisor;
    private boolean reading;
    private java.util.function.IntConsumer onSentence;
    /** The whole answer the bubble stands for, for copying. */
    private String copyText = "";

    public AdvisorScene() {
        getStyleClass().add("advisor-scene");
        setMinSize(0, 0);
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(widthProperty());
        clip.heightProperty().bind(heightProperty());
        setClip(clip);

        portrait.setPreserveRatio(true);
        portrait.setSmooth(true);
        figure.setId("advisor-figure");
        figure.setAlignment(Pos.BOTTOM_CENTER);
        figure.setMouseTransparent(true);
        veil.getStyleClass().add("advisor-veil");
        veil.setMouseTransparent(true);
        veil.setVisible(false);

        words.setId("advisor-words");
        Confidential.mark(words);
        wordsScroll.setFitToWidth(true);
        wordsScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        wordsScroll.getStyleClass().add("advisor-speech-scroll");
        wordsScroll.setMinHeight(0);
        bubble.setId("advisor-speech");
        bubble.getStyleClass().add("advisor-speech");
        bubble.setVisible(false);
        MenuItem copy = new MenuItem("Kopieren");
        copy.setOnAction(event -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(copyText);
            Clipboard.getSystemClipboard().setContent(content);
        });
        ContextMenu menu = new ContextMenu(copy);
        bubble.setOnContextMenuRequested(event -> menu.show(bubble, event.getScreenX(), event.getScreenY()));
        words.setOnMouseClicked(event -> {
            if (event.getClickCount() != 2 || onSentence == null) return;
            int letter = words.charAt(event.getSceneX(), event.getSceneY());
            if (letter >= 0) onSentence.accept(letter);
        });

        getChildren().addAll(backdrop, figure, veil, bubble);
    }

    /** The advisor on the phone, by id; null outside a call. Only that advisor appears as a moving figure. */
    private String onCall;

    /**
     * A call with this advisor has begun (its id) or ended (null). During the call the advisor stands there as a
     * moving figure, before and after it as its portrait. Where the figure cannot be drawn the portrait stays.
     */
    public void onCall(String advisorId) {
        if (java.util.Objects.equals(onCall, advisorId)) return;
        onCall = advisorId;
        leave();
        // After the call nothing is drawn any more; the next call starts the figure anew.
        if (advisorId == null) dispose();
        if (advisor != null) arrive(advisor);
    }

    /** Takes the moving figure of the advisor on show off the scene; the portrait stands again. */
    private void leave() {
        if (presence == null) return;
        presence.mood(AdvisorPresence.Mood.REST);
        Node moving = presence.node();
        moving.visibleProperty().unbind();
        figure.getChildren().remove(moving);
        portrait.visibleProperty().unbind();
        portrait.setVisible(true);
        presence = null;
    }

    /** Puts the advisor's moving figure on the scene where there is one; the portrait otherwise. */
    private void arrive(Advisor shown) {
        // A figure is asked for once per advisor and kept, so a change of advisor does not start it anew.
        if (shown.id().equals(onCall) && !presences.containsKey(shown.id())) {
            presences.put(shown.id(), AdvisorPresence.of(shown));
        }
        presence = shown.id().equals(onCall) ? presences.get(shown.id()) : null;
        if (shown.id().equals(onCall)) onThePhone = presence;
        if (presence != null) {
            Node moving = presence.node();
            moving.visibleProperty().bind(presence.showing());
            portrait.visibleProperty().bind(presence.showing().not());
            figure.getChildren().add(moving);
        } else {
            portrait.setVisible(true);
        }
        requestLayout();
    }

    /** Shows this advisor: its surroundings, its figure, an empty bubble. */
    public void show(Advisor shown) {
        if (shown == advisor) return;
        advisor = shown;
        backdrop.setBackground(surroundings(shown));
        Image still = AdvisorPortrait.large(shown);
        portrait.setImage(still);
        leave();
        arrive(shown);
        say(null, null, false);
        requestLayout();
    }

    /**
     * Puts what the advisor says into the bubble.
     *
     * @param text    the words, or null or empty for no bubble
     * @param whole   the whole answer the words belong to, which "Kopieren" takes; null for the words themselves
     * @param details whether there is more to read than the words; the window marks its switch to the text view
     */
    public void say(String text, String whole, boolean details) {
        boolean any = text != null && !text.isBlank();
        String before = words.getText();
        words.setText(any ? text.strip() : "");
        // An answer that is being written is followed to its end; a finished one is read from its beginning.
        boolean growing = any && !before.isEmpty() && words.getText().length() > before.length()
                && words.getText().startsWith(before);
        copyText = whole == null ? words.getText() : whole;
        bubble.setVisible(any && !reading);
        wordsScroll.setVvalue(growing ? 1 : 0);
        requestLayout();
    }

    /** Marks a stretch of the words in the bubble, the sentence being read aloud; a negative begin unmarks. */
    public void mark(int begin, int end) {
        words.mark(begin, end);
    }

    /** @param chosen told the place in the bubble's words on which the user double-clicked */
    public void setOnSentence(java.util.function.IntConsumer chosen) {
        onSentence = chosen;
    }

    /** What the advisor is doing, for a moving figure; a still portrait does not change. */
    public void mood(AdvisorPresence.Mood mood) {
        if (presence != null) presence.mood(mood);
    }

    /**
     * A sentence of the advisor on the phone begins to sound as this returns: its figure moves the mouth with
     * the sound. From the thread of the voice, so that nothing comes between sound and mouth.
     */
    public void sounds(String sentence, com.aresstack.aitrader.application.advisors.AdvisorVoice.Sound sound) {
        AdvisorPresence speaking = onThePhone;
        if (speaking != null) speaking.sounds(sentence, sound);
    }

    /** The voice of the advisor on the phone has fallen silent: the mouth closes. From the thread of the voice. */
    public void silent() {
        AdvisorPresence speaking = onThePhone;
        if (speaking != null) speaking.silent();
    }

    /** True: a text lies in front; figure and surroundings fade and the bubble goes. False: the conversation. */
    public void setReading(boolean on) {
        reading = on;
        veil.setVisible(on);
        bubble.setVisible(!on && !words.getText().isEmpty());
        requestLayout();
    }

    public boolean reading() {
        return reading;
    }

    /** Frees the moving figures. */
    public void dispose() {
        presences.values().forEach(each -> {
            if (each != null) each.dispose();
        });
        presences.clear();
        presence = null;
        onThePhone = null;
    }

    /** The advisor's surroundings: its picture when there is one, a calm area in its colour otherwise. */
    private static Background surroundings(Advisor advisor) {
        Color colour = AdvisorPortrait.backdrop(advisor);
        BackgroundFill area = new BackgroundFill(new LinearGradient(0, 0, 0, 1, true, CycleMethod.NO_CYCLE,
                new Stop(0, colour.deriveColor(0, 1, 1.12, 1)), new Stop(0.55, colour),
                new Stop(1, colour.deriveColor(0, 1.05, 0.55, 1))), CornerRadii.EMPTY, Insets.EMPTY);
        Image picture = AdvisorPortrait.scene(advisor);
        if (picture == null) return new Background(area);
        BackgroundImage scene = new BackgroundImage(picture, BackgroundRepeat.NO_REPEAT, BackgroundRepeat.NO_REPEAT,
                BackgroundPosition.CENTER, new BackgroundSize(1, 1, true, true, false, true));
        return new Background(java.util.List.of(area), java.util.List.of(scene));
    }

    @Override protected void layoutChildren() {
        double width = getWidth(), height = getHeight();
        backdrop.resizeRelocate(0, 0, width, height);
        veil.resizeRelocate(0, 0, width, height);

        double bubbleWidth = Math.max(0, Math.min(width - 2 * MARGIN, 560));
        double bubbleHeight = 0, bubbleTop = height;
        if (bubble.isVisible()) {
            // The words get at most the lower part of the window; a longer text scrolls inside the bubble.
            // A scroll pane does not ask for the height of its content, so the words are measured themselves.
            Insets inside = bubble.getInsets();
            double textWidth = bubbleWidth - inside.getLeft() - inside.getRight() - 12;
            double wanted = words.prefHeight(textWidth) + inside.getTop() + inside.getBottom() + 4;
            bubbleHeight = Math.min(wanted, Math.max(Math.min(64, height - 2 * MARGIN), height * 0.44));
            bubbleTop = height - MARGIN - bubbleHeight;
            bubble.resizeRelocate((width - bubbleWidth) / 2, bubbleTop, bubbleWidth, bubbleHeight);
        }

        // The figure stands on the lower edge; with a bubble it is lifted so far that the bubble covers its
        // chest only. Where that leaves too little room, the figure gives way and the words stay.
        double covered = bubble.isVisible() ? height - bubbleTop : 0;
        double size = Math.min(width, height - Math.max(0, covered - COVERED * Math.min(width, height)));
        size = Math.min(size, height);
        boolean room = size >= SMALLEST_FIGURE;
        figure.setVisible(room);
        if (room) {
            double bottom = bubble.isVisible() ? Math.min(height, bubbleTop + COVERED * size) : height;
            portrait.setFitWidth(size);
            portrait.setFitHeight(size);
            figure.resizeRelocate((width - size) / 2, Math.max(0, bottom - size), size, size);
            figure.setOpacity(reading ? 0.85 : 1);
        }
    }
}
