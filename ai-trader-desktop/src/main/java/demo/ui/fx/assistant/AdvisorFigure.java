package demo.ui.fx.assistant;

import com.aresstack.aitrader.adapter.avatar.AvatarStage;
import com.aresstack.aitrader.adapter.avatar.AvatarUnavailableException;
import com.aresstack.aitrader.adapter.avatar.Performance;
import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelBuffer;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.Region;

import java.nio.ByteBuffer;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * An advisor as a three-dimensional figure, head and shoulders, on a transparent ground so that it stands in
 * front of whatever lies behind it. It takes any size: the figure is fitted in and stands on the lower edge.
 *
 * <p>The figure moves only in a conversation ({@link #mood(Mood)}) and its mouth only with the sound of its
 * voice ({@link #sounds}). At rest the last picture stays and nothing is
 * drawn any more, so a figure that just stands there costs nothing. Where this computer cannot draw it, or the
 * advisor has no figure yet, the node stays empty and {@link #showing()} stays false: show the still portrait
 * then.</p>
 */
public final class AdvisorFigure extends Region implements AdvisorPresence {
    private static final Logger LOG = Logger.getLogger(AdvisorFigure.class.getName());
    /** Width to height of the picture: square, like the portrait whose place it takes. */
    private static final double SHAPE = (double) AvatarStage.WIDTH / AvatarStage.HEIGHT;
    /** Once drawing has failed on this computer it is not tried again before the next start. */
    private static volatile boolean impossible;
    /** Starting and ending the drawing take a moment and happen one after the other, away from the UI thread. */
    private static final java.util.concurrent.ExecutorService BACKSTAGE =
            java.util.concurrent.Executors.newSingleThreadExecutor(task -> {
                Thread thread = new Thread(task, "advisor-figure");
                thread.setDaemon(true);
                return thread;
            });

    private final String model;
    private final Performance performance = new Performance();
    private final ImageView picture = new ImageView();
    private final ReadOnlyBooleanWrapper showing = new ReadOnlyBooleanWrapper(false);

    private final Object handOver = new Object();
    private ByteBuffer arrived;
    private int arrivedWidth;
    private int arrivedHeight;
    private final AtomicBoolean told = new AtomicBoolean();

    private PixelBuffer<ByteBuffer> shown;
    /** The running drawing; only touched on the FX thread. */
    private AvatarStage stage;
    private boolean opening;
    private boolean disposed;

    public AdvisorFigure(Advisor advisor) {
        this.model = model(advisor);
        picture.setPreserveRatio(true);
        picture.setSmooth(true);
        picture.setManaged(false);
        getChildren().add(picture);
        setMinSize(0, 0);
        // The first picture, at rest, as soon as the figure is on screen.
        sceneProperty().addListener((property, before, now) -> {
            if (now != null && !showing.get()) draw();
        });
    }

    /** Whether an advisor has a figure and this computer can be expected to draw it. */
    public static boolean available(Advisor advisor) {
        // On macOS the engine's window system insists on the first thread of the program, which JavaFX holds.
        boolean mac = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");
        // A figure that is not yet good enough can stay behind its portrait: -Daitrader.advisor.figure.without=forschung
        // (ids, comma separated). None is held back by default.
        boolean held = java.util.Arrays.asList(System.getProperty("aitrader.advisor.figure.without", "").split(","))
                .contains(advisor.id());
        return !impossible && !mac && !held && AdvisorFigure.class.getClassLoader().getResource(model(advisor)) != null;
    }

    private static String model(Advisor advisor) {
        return "avatars/" + advisor.id() + ".glb";
    }

    /**
     * Registers the figures as the advisors' presence in the conversation view. Once, at start. The view asks for
     * a figure when a call with the advisor begins.
     */
    public static void install() {
        AdvisorPresence.install(advisor -> available(advisor) ? new AdvisorFigure(advisor) : null);
    }

    /** Ends the engine behind all figures, when the program ends. */
    public static void shutdown() {
        AvatarStage.shutdown();
    }

    @Override
    public javafx.scene.Node node() {
        return this;
    }

    /** True once a picture of the figure is on screen. */
    @Override
    public ReadOnlyBooleanProperty showing() {
        return showing.getReadOnlyProperty();
    }

    /** What the figure is doing in the conversation; {@link Mood#REST} when there is none. */
    @Override
    public void mood(Mood mood) {
        performance.mood(switch (mood) {
            case REST -> com.aresstack.aitrader.adapter.avatar.Mood.REST;
            case LISTENING -> com.aresstack.aitrader.adapter.avatar.Mood.LISTENING;
            case THINKING -> com.aresstack.aitrader.adapter.avatar.Mood.THINKING;
            case SPEAKING -> com.aresstack.aitrader.adapter.avatar.Mood.SPEAKING;
        });
        if (mood != Mood.REST) draw();
    }

    /** A sentence begins to sound: the mouth moves with it. On the thread of the voice. */
    @Override
    public void sounds(String sentence, AdvisorVoice.Sound sound) {
        if (sound == null) return;
        performance.sounds(sentence, new com.aresstack.aitrader.adapter.avatar.Sound(sound.rate(), sound.samples()));
        // A figure that had come to rest is drawn again while it speaks.
        Platform.runLater(this::draw);
    }

    /** The sound is over: the mouth closes. On the thread of the voice. */
    @Override
    public void silent() {
        performance.silent();
    }

    /** Stops drawing for good, e.g. when the window closes. */
    @Override
    public void dispose() {
        disposed = true;
        rest();
    }

    /** True while nothing is being drawn: the figure stands as a still picture. */
    boolean resting() {
        return !opening && (stage == null || !stage.isOpen());
    }

    /** Starts the drawing unless it runs. */
    private void draw() {
        if (stage != null && !stage.isOpen()) stage = null; // another figure took the drawing over
        if (stage != null || opening || disposed || impossible
                || AdvisorFigure.class.getClassLoader().getResource(model) == null) return;
        opening = true;
        BACKSTAGE.execute(() -> {
            AvatarStage opened = null;
            try {
                opened = AvatarStage.open(model, performance, this::arrived);
            } catch (AvatarUnavailableException failure) {
                impossible = true;
                LOG.log(Level.WARNING, "Der Berater erscheint als Standbild: {0}", failure.getMessage());
            }
            AvatarStage running = opened;
            Platform.runLater(() -> {
                opening = false;
                if (running == null) return;
                if (disposed) BACKSTAGE.execute(running::close);
                else stage = running;
            });
        });
    }

    /** Ends the drawing; the last picture stays. */
    private void rest() {
        if (stage == null) return;
        BACKSTAGE.execute(stage::close);
        stage = null;
    }

    /** On the engine's thread: keeps the newest picture and tells the FX thread once. */
    private void arrived(ByteBuffer bgra, int width, int height) {
        synchronized (handOver) {
            if (arrived == null || arrivedWidth != width || arrivedHeight != height) {
                arrived = ByteBuffer.allocateDirect(width * height * 4);
                arrivedWidth = width;
                arrivedHeight = height;
            }
            arrived.clear();
            arrived.put(bgra);
            arrived.flip();
        }
        if (told.compareAndSet(false, true)) Platform.runLater(this::show);
    }

    private void show() {
        told.set(false);
        synchronized (handOver) {
            if (arrived == null) return;
            if (shown == null || shown.getWidth() != arrivedWidth || shown.getHeight() != arrivedHeight) {
                shown = new PixelBuffer<>(arrivedWidth, arrivedHeight,
                        ByteBuffer.allocateDirect(arrivedWidth * arrivedHeight * 4),
                        PixelFormat.getByteBgraPreInstance());
                picture.setImage(new WritableImage(shown));
                requestLayout();
            }
            ByteBuffer target = shown.getBuffer();
            target.clear();
            target.put(arrived);
            target.clear();
            arrived.rewind();
        }
        shown.updateBuffer(buffer -> null);
        showing.set(true);
        if (performance.still()) rest();
    }

    @Override
    protected void layoutChildren() {
        double width = getWidth();
        double height = getHeight();
        double fitted = Math.min(width, height * SHAPE);
        picture.setFitWidth(fitted);
        picture.setFitHeight(fitted / SHAPE);
        picture.setX((width - fitted) / 2);
        picture.setY(height - fitted / SHAPE);
    }

    @Override protected double computePrefWidth(double height) {
        return height < 0 ? 240 : height * SHAPE;
    }

    @Override protected double computePrefHeight(double width) {
        return width < 0 ? 300 : width / SHAPE;
    }
}
