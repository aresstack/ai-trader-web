package demo.ui.fx.world;

import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.domain.world.GeoPoint;
import com.aresstack.aitrader.domain.world.MarketCentre;
import com.aresstack.aitrader.domain.world.MarketRegion;
import com.aresstack.aitrader.domain.world.SunPosition;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.HoverIntent;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.OnScreen;
import javafx.animation.Animation;
import javafx.animation.AnimationTimer;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.RotateTransition;
import javafx.animation.Timeline;
import javafx.application.ConditionalFeature;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Point3D;
import javafx.geometry.Pos;
import javafx.scene.AmbientLight;
import javafx.scene.Cursor;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.PerspectiveCamera;
import javafx.scene.PointLight;
import javafx.scene.SceneAntialiasing;
import javafx.scene.SubScene;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.PhongMaterial;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.Arc;
import javafx.scene.shape.ArcType;
import javafx.scene.shape.Circle;
import javafx.scene.shape.CullFace;
import javafx.scene.shape.MeshView;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.Sphere;
import javafx.scene.shape.TriangleMesh;
import javafx.scene.shape.VertexFormat;
import javafx.scene.transform.Rotate;
import javafx.util.Duration;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The world as the centre of the desk: a globe that turns and zooms, lit where it is day, with
 * the trading places on it and what they are doing right now.
 *
 * <p>Drag turns it, the wheel zooms, a click picks a country or a trading place and tells whoever
 * listens. The chosen country has a card at the top right that folds up to its name.
 * Everything shown depends on one clock, so the same view can show any other moment.
 *
 * <p>Where the platform has no 3D scene, the same map is shown flat.
 */
public final class GlobeView extends StackPane implements AutoCloseable {
    private static final double RADIUS = 100;
    private static final double MIN_DISTANCE = 135;
    private static final double MAX_DISTANCE = 640;
    private static final double START_DISTANCE = 440;
    private static final double FIELD_OF_VIEW = 30;
    private static final int SURFACE_WIDTH = 4096;
    private static final int GLOW_WIDTH = 2048;
    /** Labels are placed in this order while they fit; open places always come first. */
    private static final List<String> LABEL_ORDER = List.of("frankfurt", "newyork", "tokyo", "london", "hongkong",
            "shanghai", "mumbai", "sydney", "saopaulo", "singapore", "toronto", "paris", "zurich", "seoul", "johannesburg");
    private static final Color OPEN = Color.web("#35b88a");
    private static final Color PAUSED = Color.web("#e0a84a");
    private static final Color CLOSED = Color.web("#7d8794");
    private static final double MARKER_RADIUS = 1.25;
    /** One beat of the ring around an open trading place, and how often it is redrawn within it. */
    private static final double PULSE_MILLIS = 2200;
    private static final double PULSE_STEP_MILLIS = 80;
    private static final Set<Cursor> RESIZE_CURSORS = Set.of(Cursor.N_RESIZE, Cursor.S_RESIZE, Cursor.E_RESIZE,
            Cursor.W_RESIZE, Cursor.NE_RESIZE, Cursor.NW_RESIZE, Cursor.SE_RESIZE, Cursor.SW_RESIZE);

    private final WorldShapes shapes;
    private final List<MarketCentre> centres;
    private final Supplier<Instant> clock;
    private final Executor worker;
    private final WorldTexture.Palette palette = WorldTexture.Palette.dark();
    private final boolean threeD = Platform.isSupported(ConditionalFeature.SCENE3D);

    /** Smaller than this the card of a country says only the most important, so the globe itself stays in sight. */
    private static final double ROOM_FOR_CARD = 700, HEIGHT_FOR_CARD = 260;
    private static final double CARD_WIDTH = 300, LEAST_CARD = 150;

    private final Rotate spin = new Rotate(0, Rotate.Y_AXIS);
    private final Rotate tilt = new Rotate(0, Rotate.X_AXIS);
    private final Group globe = new Group();
    private final PerspectiveCamera camera = new PerspectiveCamera(true);
    private final PhongMaterial surface = new PhongMaterial();
    private final PointLight sun = new PointLight(Color.WHITE);
    private final Map<String, Sphere> markers = new LinkedHashMap<>();
    /** The beat of an open trading place, drawn flat over the scene so the 3D picture rests while nothing turns. */
    private final Map<String, Circle> rings = new LinkedHashMap<>();
    private final Map<String, Label> labels = new LinkedHashMap<>();
    private final Circle halo = new Circle();
    private final Pane labelLayer = new Pane();
    private final Label hover = new Label();
    /** The moment shown while it is not now, written on the picture itself at the bottom left. */
    private final Label moment = new Label();
    /**
     * The scale of the map's colours, at the bottom right on the line of the moment. It carries no writing;
     * what the colours mean in the mode shown is said by its tooltip.
     */
    private final Region legendBar = new Region();
    private final Tooltip legendTip = new Tooltip();
    private final javafx.scene.layout.HBox legend = new javafx.scene.layout.HBox(legendBar);
    private static final double EDGE = 14;
    /** The chosen country: its name with the arrow that folds the card up, and below it what is known about the country. */
    private final Label cardTitle = new Label();
    private final IconButton foldButton = new IconButton(Icons.CHEVRON_UP, FOLD);
    private final VBox cardRows = new VBox(6);
    private final ScrollPane cardBody = new ScrollPane(cardRows) {
        // Asked for its height without a width, it would answer for lines that do not wrap.
        @Override protected double computePrefHeight(double width) {
            double inner = card.getPrefWidth() - card.snappedLeftInset() - card.snappedRightInset();
            return Math.ceil(cardRows.prefHeight(inner > 0 ? inner : -1));
        }
    };
    private final VBox card = new VBox(2, new HBox(6, cardTitle, foldButton), cardBody);
    private static final String FOLD = "Zuklappen, damit die Kugel frei ist", UNFOLD = "Aufklappen";
    /** The user has folded the card up; it stays so for every other country until the user opens it. */
    private boolean folded;
    private Consumer<Boolean> onFold = value -> {
    };
    /** While the card is folded, or says only the most important, the mouse resting on it shows it whole. */
    private final HoverIntent peek = new HoverIntent(this::fitOverlays, this::fitOverlays);
    private final ImageView flat = new ImageView();
    private final Timeline ticker;
    private final Timeline pulse;
    /** Says that this machine has no 3D; null where it has. */
    private Label notice;

    private MeshView earth;
    private Timeline flight;
    private String selectedKey;
    /** How many events each country is part of, by ISO code. */
    private Map<String, Integer> counts = Map.of();
    private Consumer<String> onCountry = code -> {
    };
    private Consumer<String> onRow = id -> {
    };
    /** The map mode's colour per country code. */
    private Function<String, java.awt.Color> colours = code -> null;
    /** What the panel knows about a country beyond its trading places. */
    private Function<String, List<CardSection>> facts = code -> List.of();
    /** Countries with running events carry their number on the globe, whatever the map is coloured by. */
    private final Map<String, Label> badges = new LinkedHashMap<>();
    private static final int MOST_BADGES = 14;
    /** The trading places that trade at the moment shown, and the order their names are placed in; kept by refresh(). */
    private final Set<String> open = new HashSet<>();
    private final Map<String, MarketCentre.Phase> phases = new HashMap<>();
    private List<MarketCentre> labelOrder = List.of();
    /** A name or a count got another style or text since the overlay was last placed, so its size is measured anew. */
    private boolean overlayRestyled = true;
    /** The turn and zoom the overlay was last placed for. */
    private double[] placedFor = {Double.NaN, Double.NaN, Double.NaN};
    /**
     * Places the overlay at the start of the next frame, before that frame is drawn: names and counts are
     * computed from the very turn the globe is drawn with. It does not go through a layout request, which
     * would lay out every pane up to the window for each step of a drag.
     */
    private final AnimationTimer nextFrame = new AnimationTimer() {
        @Override public void handle(long now) {
            stop();
            arrange();
        }
    };
    /** What the countries are painted with; the map is painted anew only when this changes. */
    private record Look(List<java.awt.Color> surface, List<java.awt.Color> glow, String selected) {
    }

    /** The look asked for last, the one a worker paints right now, and the one whose pictures are finished. */
    private Look wanted;
    private Look painting;
    private Look painted;
    private boolean paintAsked;
    /** Finished pictures the globe does not wear yet, because the hand is turning it. */
    private Image heldSurface;
    private Image heldGlow;
    private int surfacesPainted;
    private int surfacesWorn;
    /** What the card shows, row by row; a new state is compared with it before anything is touched. */
    private List<CardPart> cardShown = List.of();
    private boolean cardBrief;
    private boolean closed;
    private double pressX;
    private double pressY;
    private double lastX;
    private double lastY;
    /** A press on the globe itself is under way; drags that started elsewhere do not turn it. */
    private boolean pressed;
    private boolean dragging;

    public GlobeView(List<MarketCentre> centres, Supplier<Instant> clock, Executor worker) {
        this.shapes = WorldShapes.load();
        this.centres = List.copyOf(centres);
        this.clock = clock;
        this.worker = worker;
        getStyleClass().add("globe-view");
        getStylesheets().add(GlobeView.class.getResource("/demo/ui/fx/world.css").toExternalForm());
        setMinSize(0, 0);
        setPrefSize(900, 600);
        // Whatever is larger than the window (the globe zoomed in, its rim of light) ends at the window's edge.
        Rectangle frame = new Rectangle();
        frame.widthProperty().bind(widthProperty());
        frame.heightProperty().bind(heightProperty());
        setClip(frame);

        labelLayer.setMouseTransparent(true);
        hover.getStyleClass().add("globe-hover");
        hover.setVisible(false);
        hover.setManaged(false);
        if (threeD) {
            // A thin rim of light around the globe, drawn flat behind the scene.
            halo.setFill(new RadialGradient(0, 0, 0.5, 0.5, 0.5, true, CycleMethod.NO_CYCLE,
                    new Stop(0, Color.TRANSPARENT), new Stop(0.86, Color.TRANSPARENT),
                    new Stop(0.92, Color.web("#58b8e0", 0.28)), new Stop(1, Color.TRANSPARENT)));
            halo.setManaged(false);
            Pane haloLayer = new Pane(halo);
            haloLayer.setMouseTransparent(true);
            getChildren().addAll(haloLayer, buildScene());
        } else {
            flat.setPreserveRatio(true);
            // Unmanaged like the 3D scene, so the view can shrink below the picture's size.
            flat.setManaged(false);
            flat.fitWidthProperty().bind(widthProperty());
            flat.setOnMouseClicked(event -> {
                Bounds picture = flat.getBoundsInLocal();
                if (event.getButton() != MouseButton.PRIMARY || picture.getWidth() <= 0) return;
                pick(shapes.at(90 - event.getY() / picture.getHeight() * 180, event.getX() / picture.getWidth() * 360 - 180).orElse(null));
            });
            getChildren().add(flat);
        }
        labelLayer.getChildren().add(hover);
        buildCard();
        StackPane.setAlignment(card, Pos.TOP_RIGHT);
        StackPane.setMargin(card, new Insets(EDGE));
        moment.getStyleClass().addAll("globe-moment", "globe-date");
        moment.setMouseTransparent(true);
        moment.setVisible(false);
        moment.setManaged(false);
        StackPane.setAlignment(moment, Pos.BOTTOM_LEFT);
        StackPane.setMargin(moment, new Insets(EDGE));
        legendBar.getStyleClass().add("world-legend");
        legendBar.setMinSize(70, 8);
        legendBar.setMaxSize(70, 8);
        legendTip.setWrapText(true);
        legendTip.setMaxWidth(340);
        Tooltip.install(legendBar, legendTip);
        // The bar takes the mouse for its tooltip, but a drag or the wheel over it still moves the globe.
        legendBar.addEventHandler(MouseEvent.MOUSE_PRESSED, this::pressed);
        legendBar.addEventHandler(MouseEvent.MOUSE_DRAGGED, this::dragged);
        legendBar.addEventHandler(MouseEvent.MOUSE_RELEASED, event -> {
            pressed = false;
            dragging = false;
            wear();
        });
        legendBar.addEventHandler(ScrollEvent.SCROLL, this::scrolled);
        legend.setAlignment(Pos.CENTER);
        legend.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        legend.setVisible(false);
        legend.setManaged(false);
        StackPane.setAlignment(legend, Pos.BOTTOM_RIGHT);
        StackPane.setMargin(legend, new Insets(EDGE));
        // Below the card: a long card covers the legend, never the other way round.
        getChildren().addAll(labelLayer, legend, card, moment);
        if (!threeD) {
            // Something is wrong here, so it is said; how to use the globe stands on the card of the window's title.
            notice = new Label("3D steht auf diesem Rechner nicht zur Verfügung; die Karte wird flach gezeigt.");
            notice.getStyleClass().add("globe-hint");
            notice.setMouseTransparent(true);
            StackPane.setAlignment(notice, Pos.BOTTOM_LEFT);
            getChildren().add(notice);
        }

        widthProperty().addListener(observable -> fitOverlays());
        heightProperty().addListener(observable -> fitOverlays());
        // The overlay is placed once per frame, however many of these change within it.
        spin.angleProperty().addListener(observable -> placeOverlay());
        tilt.angleProperty().addListener(observable -> placeOverlay());
        camera.translateZProperty().addListener(observable -> placeOverlay());

        // The user's own part of the world faces the camera at the start.
        GeoPoint home = home();
        spin.setAngle(home.longitude());
        tilt.setAngle(home.latitude());
        paint();
        ticker = new Timeline(new KeyFrame(Duration.seconds(15), event -> refresh()));
        ticker.setCycleCount(Animation.INDEFINITE);
        ticker.play();
        pulse = new Timeline(new KeyFrame(Duration.millis(PULSE_STEP_MILLIS), event -> beat()));
        pulse.setCycleCount(Animation.INDEFINITE);
        sceneProperty().addListener(observable -> placeOverlay());
        // The rings beat twelve times a second. In a perspective in the background they would keep the whole window busy.
        OnScreen.follow(this, seen -> updatePulse());
        refresh();
    }

    @Override protected void layoutChildren() {
        // Moment and legend share one line; in a window too narrow for both the legend moves one line up.
        boolean both = moment.isVisible() && legend.isVisible();
        double line = Math.max(moment.prefHeight(-1), legend.prefHeight(-1));
        boolean narrow = both && moment.prefWidth(-1) + legend.prefWidth(-1) + 3 * EDGE > getWidth();
        Insets wanted = new Insets(EDGE, EDGE, narrow ? EDGE + line + 4 : EDGE, EDGE);
        if (!wanted.equals(StackPane.getMargin(legend))) StackPane.setMargin(legend, wanted);
        moment.setMinHeight(both ? line : Region.USE_COMPUTED_SIZE);
        legend.setMinHeight(both ? line : Region.USE_COMPUTED_SIZE);
        if (notice != null) {
            // The moment and the legend keep the lowest line.
            Insets above = new Insets(EDGE, EDGE, moment.isVisible() || legend.isVisible() ? EDGE + line + 6 : EDGE, EDGE);
            if (!above.equals(StackPane.getMargin(notice))) StackPane.setMargin(notice, above);
        }
        super.layoutChildren();
        layoutOverlay();
    }

    /** The card of a country is only its name and what its shares do, unless the mouse rests on it. */
    private boolean briefCard() {
        return getWidth() > 0 && getHeight() > 0 && (getWidth() < ROOM_FOR_CARD || getHeight() < HEIGHT_FOR_CARD) && !peek.isOpen();
    }

    /** The rows of the card are there: it is not folded up, or the mouse rests on it. */
    private boolean cardOpen() {
        return !folded || peek.isOpen();
    }

    /** In a small window the globe comes first, so the card says less there; folded up it is as small as its name. */
    private void fitOverlays() {
        boolean open = cardOpen();
        boolean brief = briefCard();
        double edge = getWidth() > 0 && getWidth() < ROOM_FOR_CARD ? 6 : EDGE;
        double width = open && !brief ? Math.max(LEAST_CARD, Math.min(CARD_WIDTH, getWidth() - 2 * edge)) : Region.USE_COMPUTED_SIZE;
        Insets margin = new Insets(edge);
        if (cardBody.isManaged() == open && card.getPrefWidth() == width && cardBrief == brief && margin.equals(StackPane.getMargin(card))) return;
        cardBody.setVisible(open);
        cardBody.setManaged(open);
        cardBrief = brief;
        card.setPrefWidth(width);
        StackPane.setMargin(card, margin);
        fillCard(clock.get());
        placeOverlay();
    }

    /** Folds the card up to its name, or opens it for good; without telling who listens. */
    void fold(boolean wanted) {
        folded = wanted;
        foldButton.setIcon(wanted ? Icons.CHEVRON_DOWN : Icons.CHEVRON_UP);
        foldButton.setTooltipText(wanted ? UNFOLD : FOLD);
        // The mouse is still on the arrow: what it has just folded up must not come back by itself.
        peek.shut();
        fitOverlays();
    }

    boolean folded() {
        return folded;
    }

    /** Told when the user folds the card up or opens it. */
    void onFold(Consumer<Boolean> listener) {
        onFold = listener;
    }

    /** Ask for the overlay to be placed with the next frame; without a window the next layout does it. */
    private void placeOverlay() {
        if (getScene() != null) nextFrame.start();
        else super.requestLayout();
    }

    /**
     * The globe arranges itself and does not wait for the window around it. A request for a layout pass travels
     * up through every pane to the window and can be lost on the way; then a card that was just made visible had
     * no size, a name no text and a box the size of its former text, until something else happened to lay the
     * window out. So whatever asks the globe for a layout also asks for the next frame, and that frame styles and
     * lays out the globe's own content before it is drawn.
     */
    @Override public void requestLayout() {
        super.requestLayout();
        // Also called while the parts of this view are still being put together.
        if (nextFrame != null && getScene() != null) nextFrame.start();
    }

    private void arrange() {
        if (closed || getScene() == null) return;
        applyCss();
        if (isNeedsLayout()) layout();
        else layoutOverlay();
        // The names, counts and the note are no managed children: each is laid out on its own.
        for (Node child : labelLayer.getChildren()) {
            if (child instanceof javafx.scene.Parent parent && child.isVisible()) parent.layout();
        }
    }

    // ── 3D scene ────────────────────────────────────────────────

    private SubScene buildScene() {
        GlobeGeometry.Mesh shape = GlobeGeometry.sphere(RADIUS, 96, 192);
        TriangleMesh mesh = new TriangleMesh(VertexFormat.POINT_NORMAL_TEXCOORD);
        mesh.getPoints().setAll(shape.points());
        mesh.getNormals().setAll(shape.normals());
        mesh.getTexCoords().setAll(shape.texCoords());
        mesh.getFaces().setAll(shape.faces());
        earth = new MeshView(mesh);
        // Until the map is painted the globe is a plain sea-coloured ball.
        surface.setDiffuseColor(fx(palette.sea()));
        earth.setMaterial(surface);
        // The normals are given, so lighting does not depend on the winding; the depth buffer hides the far side.
        earth.setCullFace(CullFace.NONE);

        globe.getTransforms().add(spin);
        globe.getChildren().add(earth);
        for (MarketCentre centre : centres) {
            Sphere marker = new Sphere(MARKER_RADIUS);
            double[] direction = GlobeGeometry.direction(centre.location().latitude(), centre.location().longitude());
            marker.setTranslateX(direction[0] * (RADIUS + 0.7));
            marker.setTranslateY(direction[1] * (RADIUS + 0.7));
            marker.setTranslateZ(direction[2] * (RADIUS + 0.7));
            marker.setMaterial(new PhongMaterial(CLOSED));
            marker.setUserData(centre);
            markers.put(centre.id(), marker);
            globe.getChildren().add(marker);
            Circle ring = new Circle();
            ring.setManaged(false);
            ring.setFill(null);
            ring.setStroke(OPEN);
            ring.setStrokeWidth(1.5);
            ring.setVisible(false);
            rings.put(centre.id(), ring);
            labelLayer.getChildren().add(ring);
            Label label = new Label(centre.city());
            label.getStyleClass().add("globe-label");
            label.setManaged(false);
            labels.put(centre.id(), label);
            labelLayer.getChildren().add(label);
        }
        // The sun turns with the globe, so the boundary between day and night stays where it is on earth.
        globe.getChildren().add(sun);
        sun.getScope().add(earth);
        AmbientLight night = new AmbientLight(Color.gray(0.42));
        night.getScope().add(earth);
        // The markers keep their full colour on the night side.
        AmbientLight markerLight = new AmbientLight(Color.WHITE);
        markerLight.getScope().addAll(markers.values());

        Group tilted = new Group(globe);
        tilted.getTransforms().add(tilt);
        // The camera is part of the scene graph, so its place is defined by its own translation.
        Group root = new Group(tilted, night, markerLight, camera);
        SubScene scene = new SubScene(root, 100, 100, true, SceneAntialiasing.BALANCED);
        scene.setFill(Color.TRANSPARENT);
        scene.setPickOnBounds(true);
        camera.setFieldOfView(FIELD_OF_VIEW);
        camera.setNearClip(1);
        camera.setFarClip(5000);
        camera.setTranslateZ(-START_DISTANCE);
        scene.setCamera(camera);
        // Unmanaged, or the stack could never shrink below the scene's current size.
        scene.setManaged(false);
        scene.widthProperty().bind(widthProperty());
        scene.heightProperty().bind(heightProperty());

        scene.addEventHandler(MouseEvent.MOUSE_PRESSED, this::pressed);
        scene.addEventHandler(MouseEvent.MOUSE_DRAGGED, this::dragged);
        scene.addEventHandler(MouseEvent.MOUSE_RELEASED, this::released);
        scene.addEventHandler(MouseEvent.MOUSE_MOVED, this::moved);
        scene.addEventHandler(MouseEvent.MOUSE_EXITED, event -> hover.setVisible(false));
        scene.addEventHandler(ScrollEvent.SCROLL, this::scrolled);
        return scene;
    }

    private void pressed(MouseEvent event) {
        if (event.getButton() != MouseButton.PRIMARY) return;
        // On the window's edge the press resizes the window; the globe must not turn along with it.
        pressed = !onResizeEdge();
        dragging = false;
        if (!pressed) return;
        if (flight != null) flight.stop();
        // Screen coordinates: they do not move when the window is resized or laid out anew under the pointer.
        pressX = lastX = event.getScreenX();
        pressY = lastY = event.getScreenY();
    }

    private void dragged(MouseEvent event) {
        if (event.getButton() != MouseButton.PRIMARY || !pressed) return;
        if (!dragging && Math.abs(event.getScreenX() - pressX) + Math.abs(event.getScreenY() - pressY) < 4) return;
        dragging = true;
        hover.setVisible(false);
        // Step by step from the last position, at the zoom and window size of this moment: a change of either
        // while the button is down no longer throws the globe to another place.
        double degreesPerPixel = GlobeGeometry.degreesPerPixel(scale(), RADIUS, distance());
        spin.setAngle(spin.getAngle() - (event.getScreenX() - lastX) * degreesPerPixel);
        tilt.setAngle(clamp(tilt.getAngle() + (event.getScreenY() - lastY) * degreesPerPixel, -85, 85));
        lastX = event.getScreenX();
        lastY = event.getScreenY();
    }

    /** The window frame shows a resize cursor while the pointer is on its edge. */
    private boolean onResizeEdge() {
        for (Node node = this; node != null; node = node.getParent()) {
            if (node.getCursor() != null && RESIZE_CURSORS.contains(node.getCursor())) return true;
        }
        return false;
    }

    /** For tests: how far the globe is turned, and the radius of its rim of light. */
    double[] turn() {
        return new double[] {spin.getAngle(), tilt.getAngle()};
    }

    /** For tests: the turn (spin, tilt) the names and counts were last placed for. */
    double[] overlayTurn() {
        return new double[] {placedFor[0], placedFor[1]};
    }

    /** For tests: how often the map was painted, and how often the globe put a new one on. */
    int[] surfaces() {
        return new int[] {surfacesPainted, surfacesWorn};
    }

    double haloRadius() {
        return halo.getRadius();
    }

    boolean threeD() {
        return threeD;
    }

    private double scale() {
        return GlobeGeometry.scale(getWidth(), getHeight(), FIELD_OF_VIEW);
    }

    private void released(MouseEvent event) {
        if (event.getButton() != MouseButton.PRIMARY) return;
        boolean click = pressed && !dragging;
        pressed = false;
        dragging = false;
        // A map that was finished while the hand turned the globe is put on now.
        wear();
        if (!click) return;
        Node hit = event.getPickResult().getIntersectedNode();
        if (hit != null && hit.getUserData() instanceof MarketCentre centre) {
            pick(shapes.byKey(centre.countryCode()).orElse(null));
            flyTo(centre.location().latitude(), centre.location().longitude());
            return;
        }
        pick(countryAt(event).orElse(null));
    }

    /** The user has clicked a country, or the sea. */
    private void pick(WorldShapes.Country country) {
        select(country == null ? null : country.key());
        onCountry.accept(country == null ? null : country.code());
    }

    /** Told the ISO code of a country the user has clicked; null for the sea. */
    void onCountry(Consumer<String> listener) {
        onCountry = listener;
    }

    /** Turn the globe to a country; the euro area is seen from its middle. An unknown code changes nothing. */
    void flyToCountry(String code) {
        if (HeadlinePlaces.EURO_AREA.equals(code)) {
            flyTo(48, 9);
            return;
        }
        shapes.byKey(code).ifPresent(country -> flyTo(country.anchor()[0], country.anchor()[1]));
    }

    void flyToRegion(MarketRegion region) {
        double[] view = view(region);
        flyTo(view[0], view[1]);
    }

    private void moved(MouseEvent event) {
        Node hit = event.getPickResult().getIntersectedNode();
        String text;
        if (hit != null && hit.getUserData() instanceof MarketCentre centre) {
            text = centre.city() + " · " + centre.exchange() + " — " + WorldText.session(centre, clock.get());
        } else {
            text = countryAt(event).map(WorldShapes.Country::name).orElse(null);
        }
        if (text == null) {
            hover.setVisible(false);
            return;
        }
        hover.setText(text);
        // Styled and laid out here and now: the box takes the size of this text, not of the one before.
        hover.applyCss();
        hover.autosize();
        hover.layout();
        double below = event.getY() + 14;
        hover.relocate(Math.min(event.getX() + 14, Math.max(0, getWidth() - hover.getWidth() - 4)),
                below + hover.getHeight() > getHeight() ? Math.max(0, event.getY() - hover.getHeight() - 6) : below);
        hover.setVisible(true);
    }

    private void scrolled(ScrollEvent event) {
        if (event.getDeltaY() == 0) return;
        // Zoom in steps relative to the height above the surface, so it stays fine close up.
        double height = (distance() - RADIUS) * Math.exp(-event.getDeltaY() * 0.0022);
        camera.setTranslateZ(-clamp(RADIUS + height, MIN_DISTANCE, MAX_DISTANCE));
        event.consume();
    }

    private Optional<WorldShapes.Country> countryAt(MouseEvent event) {
        if (event.getPickResult().getIntersectedNode() != earth) return Optional.empty();
        Point3D point = event.getPickResult().getIntersectedPoint();
        if (point == null) return Optional.empty();
        double[] place = GlobeGeometry.latLon(point.getX(), point.getY(), point.getZ());
        return shapes.at(place[0], place[1]);
    }

    /** Turn the globe so that the place faces the camera. */
    public void flyTo(double latitude, double longitude) {
        if (!threeD) return;
        if (flight != null) flight.stop();
        // The short way round: the spin angle is not limited to one turn.
        double targetSpin = spin.getAngle() + GeoPoint.normalizeLongitude(longitude - spin.getAngle());
        flight = new Timeline(new KeyFrame(Duration.millis(650),
                new KeyValue(spin.angleProperty(), targetSpin, Interpolator.EASE_BOTH),
                new KeyValue(tilt.angleProperty(), clamp(latitude, -85, 85), Interpolator.EASE_BOTH)));
        flight.play();
    }

    private double distance() {
        return -camera.getTranslateZ();
    }

    // ── Overlays ────────────────────────────────────────────────

    private void buildCard() {
        cardTitle.getStyleClass().add("globe-card-title");
        cardTitle.setWrapText(true);
        cardTitle.setMinWidth(0);
        cardTitle.setMinHeight(Region.USE_PREF_SIZE);
        cardTitle.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(cardTitle, Priority.ALWAYS);
        ((HBox) card.getChildren().get(0)).setAlignment(Pos.TOP_LEFT);
        AdvisorMay.press(foldButton).setOnAction(event -> {
            fold(!folded);
            onFold.accept(folded);
        });
        cardBody.getStyleClass().add("globe-card-body");
        cardBody.setFitToWidth(true);
        cardBody.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        cardBody.setFocusTraversable(false);
        cardBody.setMinHeight(0);
        card.getStyleClass().addAll("globe-hud", "globe-card");
        card.setPrefWidth(CARD_WIDTH);
        card.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        card.setVisible(false);
        card.setManaged(false);
        peek.opens(card);
        cardRows.setOnMouseClicked(event -> {
            if (event.getButton() != MouseButton.PRIMARY || !event.isStillSincePress()) return;
            for (Node node = event.getPickResult().getIntersectedNode(); node != null && node != cardRows; node = node.getParent()) {
                if (!node.getStyleClass().contains("globe-card-link")) continue;
                onRow.accept((String) node.getUserData());
                return;
            }
        });
    }

    /** The middle of a session's part of the world as latitude and longitude. */
    private static double[] view(MarketRegion region) {
        return switch (region) {
            case ASIA_PACIFIC -> new double[] {22, 118};
            case EUROPE_AFRICA -> new double[] {38, 12};
            case AMERICAS -> new double[] {25, -82};
        };
    }

    /** The trading place in the user's time zone, else Frankfurt's part of the world. */
    private GeoPoint home() {
        ZoneId here = ZoneId.systemDefault();
        return centres.stream().filter(centre -> centre.calendar().zone().equals(here)).findFirst()
                .map(centre -> new GeoPoint(Math.max(-60, Math.min(60, centre.location().latitude() - 12)), centre.location().longitude()))
                .orElse(new GeoPoint(38, 12));
    }

    /** How many running events each country is part of, by ISO code; the number stands on the country. */
    void showCounts(Map<String, Integer> byCode) {
        if (counts.equals(byCode)) return;
        counts = Map.copyOf(byCode);
        showBadges();
    }

    /**
     * One count per country with events, the countries with the most first. A count that stays keeps its
     * label and its place; only what changed is touched, so nothing disappears for a moment.
     */
    private void showBadges() {
        if (!threeD) return;
        Map<String, WorldShapes.Country> wantedCounts = new LinkedHashMap<>();
        Map<String, String> texts = new HashMap<>();
        counts.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .limit(MOST_BADGES).forEach(entry -> shapes.byKey(entry.getKey()).ifPresent(country -> {
                    wantedCounts.put(country.code(), country);
                    texts.put(country.code(), String.valueOf(entry.getValue()));
                }));
        boolean changed = false;
        for (var existing = badges.entrySet().iterator(); existing.hasNext(); ) {
            Map.Entry<String, Label> entry = existing.next();
            if (wantedCounts.containsKey(entry.getKey())) continue;
            labelLayer.getChildren().remove(entry.getValue());
            existing.remove();
            changed = true;
        }
        for (Map.Entry<String, WorldShapes.Country> entry : wantedCounts.entrySet()) {
            Label badge = badges.get(entry.getKey());
            String text = texts.get(entry.getKey());
            if (badge == null) {
                badge = new Label(text);
                badge.getStyleClass().add("globe-badge");
                badge.setManaged(false);
                badge.setVisible(false);
                badge.setUserData(entry.getValue().anchor());
                badges.put(entry.getKey(), badge);
                labelLayer.getChildren().add(badge);
                changed = true;
            } else if (!text.equals(badge.getText())) {
                badge.setText(text);
                changed = true;
            }
        }
        if (!changed) return;
        overlayRestyled = true;
        placeOverlay();
    }

    /**
     * A part of a country's card that the panel supplies, e.g. its index or its coming releases.
     *
     * @param heading small title above the rows
     */
    record CardSection(String heading, List<CardRow> rows) {
    }

    /**
     * @param note smaller second line; empty for none
     * @param id   what a click on the row opens, told to {@link #onRow}; empty for a row that only says something
     */
    record CardRow(String text, String note, String id) {
        CardRow(String text, String note) {
            this(text, note, "");
        }
    }

    /** Told the id of a row of the card the user has clicked. */
    void onRow(Consumer<String> listener) {
        onRow = listener;
    }

    /** @param byCode the map mode's colour per ISO code, null for a country the mode says nothing about */
    void showColours(Function<String, java.awt.Color> byCode) {
        colours = byCode == null ? code -> null : byCode;
        paint();
    }

    /** What a chosen country's card shows below its trading places. */
    void showFacts(Function<String, List<CardSection>> byCode) {
        facts = byCode == null ? code -> List.of() : byCode;
        fillCard(clock.get());
    }

    /** The moment the stage shows, written at the bottom left of the globe; empty while it shows now. */
    void showMoment(String text) {
        boolean shown = text != null && !text.isEmpty();
        if (shown && !text.equals(moment.getText())) moment.setText(text);
        if (moment.isVisible() == shown) return;
        moment.setVisible(shown);
        moment.setManaged(shown);
        placeOverlay();
    }

    /**
     * What the colours of the map mean.
     *
     * @param look    style class of the scale's colours
     * @param meaning what the two ends and the middle stand for in the mode shown, for the scale's tooltip
     */
    void showLegend(String look, String meaning) {
        if (!meaning.equals(legendTip.getText())) legendTip.setText(meaning);
        if (!legendBar.getStyleClass().contains(look)) {
            legendBar.getStyleClass().removeAll("moves", "heat");
            legendBar.getStyleClass().add(look);
        }
        if (legend.isVisible()) return;
        legend.setVisible(true);
        legend.setManaged(true);
        placeOverlay();
    }

    /** For tests: true when the globe wears the map of what it was last told to show. */
    boolean mapCurrent() {
        return painted != null && painted.equals(look()) && painting == null && heldSurface == null && heldGlow == null;
    }

    /** For tests: the colour the map mode gives a country, null for none. */
    java.awt.Color modeColour(String code) {
        return colours.apply(code);
    }

    /** For tests: the numbers on the countries. */
    Map<String, Integer> counts() {
        return counts;
    }

    /** The ISO code of the chosen country; empty for none. */
    String selected() {
        return shapes.byKey(selectedKey).map(WorldShapes.Country::code).orElse("");
    }

    /** For tests: the style class of the scale's colours. */
    String legendLook() {
        return legendBar.getStyleClass().contains("moves") ? "moves" : legendBar.getStyleClass().contains("heat") ? "heat" : "";
    }

    /** For tests: what the legend's tooltip says. */
    String legendMeaning() {
        return legendTip.getText();
    }

    /**
     * What an advisor can name and point at: every country with a running event and every trading place; showing one
     * turns to it and opens the country's card.
     */
    public demo.ui.fx.present.Presentable presentation() {
        return new demo.ui.fx.present.Presentable() {
            private boolean held;
            private String before;

            @Override public String heading() {
                return "Länder mit laufenden Vorgängen und Handelsplätze auf der Karte";
            }

            @Override public List<Item> items() {
                Instant now = clock.get();
                List<Item> items = new ArrayList<>();
                counts.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                        .forEach(entry -> shapes.byKey(entry.getKey()).ifPresent(country -> items.add(new Item("land-" + country.code(),
                                country.name() + " · " + WorldText.events(entry.getValue())))));
                for (MarketCentre centre : centres) {
                    String country = shapes.byKey(centre.countryCode()).map(WorldShapes.Country::name).orElse(centre.countryCode());
                    items.add(new Item(centre.id(), centre.city() + " · " + centre.exchange() + " · " + country + " · "
                            + WorldText.session(centre, now)));
                }
                return items;
            }

            @Override public Optional<Spot> show(String id) {
                if (id.toLowerCase(java.util.Locale.ROOT).startsWith("land-")) {
                    Optional<WorldShapes.Country> country = shapes.byKey(id.substring(5).toUpperCase(java.util.Locale.ROOT));
                    return country.map(found -> turnTo(found, found.anchor()[0], found.anchor()[1]));
                }
                for (MarketCentre centre : centres) {
                    if (!centre.id().equalsIgnoreCase(id)) continue;
                    return Optional.of(turnTo(shapes.byKey(centre.countryCode()).orElse(null), centre.location().latitude(), centre.location().longitude()));
                }
                return Optional.empty();
            }

            private Spot turnTo(WorldShapes.Country country, double latitude, double longitude) {
                if (!held) before = selectedKey;
                held = true;
                select(country == null ? null : country.key());
                flyTo(latitude, longitude);
                return new Spot(card, card::getLayoutBounds);
            }

            @Override public void release() {
                if (held) select(before);
                held = false;
            }
        };
    }

    /** Select a country by its key, or clear the selection with null. */
    public void select(String countryKey) {
        if (Objects.equals(selectedKey, countryKey)) return;
        selectedKey = countryKey;
        paint();
        refresh();
    }

    /** Bring everything that depends on the time up to date. */
    public void refresh() {
        if (closed) return;
        Instant now = clock.get();
        open.clear();
        for (MarketCentre centre : centres) {
            MarketCentre.Phase phase = centre.sessionAt(now).phase();
            if (phase == MarketCentre.Phase.OPEN) open.add(centre.id());
            if (!threeD || phases.put(centre.id(), phase) == phase) continue;
            ((PhongMaterial) markers.get(centre.id()).getMaterial()).setDiffuseColor(color(phase));
            Label label = labels.get(centre.id());
            label.getStyleClass().removeAll("open", "break", "closed");
            label.getStyleClass().add(switch (phase) {
                case OPEN -> "open";
                case BREAK -> "break";
                case CLOSED -> "closed";
            });
            overlayRestyled = true;
        }
        List<MarketCentre> order = new ArrayList<>(centres);
        order.sort(Comparator.<MarketCentre>comparingInt(centre -> open.contains(centre.id()) ? 0 : 1)
                .thenComparingInt(centre -> {
                    int rank = LABEL_ORDER.indexOf(centre.id());
                    return rank < 0 ? LABEL_ORDER.size() : rank;
                }));
        labelOrder = order;
        if (threeD) {
            GeoPoint zenith = SunPosition.subsolar(now);
            double[] direction = GlobeGeometry.direction(zenith.latitude(), zenith.longitude());
            sun.setTranslateX(direction[0] * RADIUS * 40);
            sun.setTranslateY(direction[1] * RADIUS * 40);
            sun.setTranslateZ(direction[2] * RADIUS * 40);
        }
        fillCard(now);
        updatePulse();
        placeOverlay();
    }

    /** The rings beat only while the globe is on screen and a trading place is open. */
    private void updatePulse() {
        boolean beating = threeD && !closed && OnScreen.seen(this) && !open.isEmpty();
        if (beating) {
            pulse.play();
        } else {
            pulse.stop();
            rings.values().forEach(ring -> ring.setVisible(false));
        }
    }

    /** One step of the rings: each grows out of its marker and fades. */
    private void beat() {
        double phase = (System.nanoTime() / 1e6 % PULSE_MILLIS) / PULSE_MILLIS;
        for (Circle ring : rings.values()) {
            if (!(ring.getUserData() instanceof Double base)) {
                ring.setVisible(false);
                continue;
            }
            ring.setRadius(base * (1.3 + 1.5 * phase));
            ring.setOpacity(0.75 * (1 - phase));
            ring.setVisible(true);
        }
    }

    /**
     * One row of the card as plain values.
     *
     * @param kind  what kind of row it is, which decides how it is built
     * @param texts its lines, top to bottom
     * @param dot   the colour of the dot before the first line, null for none
     * @param id    what a click on it opens; empty for nothing
     */
    private record CardPart(String kind, List<String> texts, Color dot, String id) {
        CardPart(String kind, List<String> texts, Color dot) {
            this(kind, texts, dot, "");
        }
    }

    /**
     * Bring the card up to date. What it is to show is put together first and compared with what it shows:
     * nothing changed touches nothing, a changed line changes that line, and only another set of rows builds
     * the rows anew, which then replace the old ones in one step. The card is never empty in between.
     */
    private void fillCard(Instant now) {
        Optional<WorldShapes.Country> country = shapes.byKey(selectedKey);
        String name = country.map(WorldShapes.Country::name).orElse("");
        if (!name.equals(cardTitle.getText())) cardTitle.setText(name);
        List<CardPart> parts = country.map(value -> cardParts(value, now)).orElse(List.of());
        if (!parts.equals(cardShown)) {
            if (sameRows(parts, cardShown)) {
                for (int row = 0; row < parts.size(); row++) {
                    if (!parts.get(row).equals(cardShown.get(row))) rewrite(cardRows.getChildren().get(row), parts.get(row));
                }
            } else {
                // Another set of rows: a row that is shown already keeps its node, one of the same kind in the
                // same place gets the new text, and only the rest is built. Then all change places in one step.
                List<Node> shown = new ArrayList<>(cardRows.getChildren());
                boolean[] used = new boolean[shown.size()];
                List<Node> rows = new ArrayList<>();
                for (int row = 0; row < parts.size(); row++) {
                    CardPart part = parts.get(row);
                    int kept = -1;
                    for (int old = 0; old < cardShown.size() && kept < 0; old++) {
                        if (!used[old] && cardShown.get(old).equals(part)) kept = old;
                    }
                    if (kept < 0 && row < cardShown.size() && !used[row] && sameRows(List.of(part), List.of(cardShown.get(row)))
                            && !parts.contains(cardShown.get(row))) {
                        kept = row;
                        rewrite(shown.get(row), part);
                    }
                    if (kept >= 0) {
                        used[kept] = true;
                        rows.add(shown.get(kept));
                    } else {
                        rows.add(build(part));
                    }
                }
                cardRows.getChildren().setAll(rows);
            }
            cardShown = parts;
        }
        if (card.isVisible() != country.isPresent()) {
            card.setVisible(country.isPresent());
            card.setManaged(country.isPresent());
        }
    }

    private List<CardPart> cardParts(WorldShapes.Country country, Instant now) {
        List<CardPart> parts = new ArrayList<>();
        List<MarketCentre> here = centres.stream().filter(centre -> centre.countryCode().equals(country.code())).toList();
        if (briefCard()) {
            facts.apply(country.code()).stream().flatMap(section -> section.rows().stream()).limit(1)
                    .forEach(line -> parts.add(new CardPart("row", List.of(whole(line.text())), null)));
            return parts;
        }
        for (MarketCentre centre : here) {
            parts.add(new CardPart("place", List.of(centre.city() + " · " + centre.exchange(), WorldText.session(centre, now),
                    WorldText.localTime(centre, now)), color(centre.sessionAt(now).phase())));
        }
        for (CardSection section : facts.apply(country.code())) {
            parts.add(new CardPart("heading", List.of(section.heading()), null));
            for (CardRow line : section.rows()) {
                String text = whole(line.text());
                parts.add(new CardPart(line.id().isEmpty() ? "row" : "link", line.note().isEmpty() ? List.of(text) : List.of(text, line.note()), null, line.id()));
            }
        }
        if (parts.isEmpty()) parts.add(new CardPart("note", List.of("Kein Handelsplatz und keine Termine hinterlegt."), null));
        return parts;
    }

    /** A number and its unit stay on one line. */
    private static String whole(String text) {
        return text.replace(" %", "\u00a0%");
    }

    /** True when both states have the same rows of the same kinds, so only texts differ. */
    private static boolean sameRows(List<CardPart> one, List<CardPart> other) {
        if (one.size() != other.size()) return false;
        for (int row = 0; row < one.size(); row++) {
            if (!one.get(row).kind().equals(other.get(row).kind())
                    || one.get(row).texts().size() != other.get(row).texts().size()) return false;
        }
        return true;
    }

    private static Node build(CardPart part) {
        List<String> texts = part.texts();
        switch (part.kind()) {
            case "note":
                return line(texts.get(0), "globe-card-note", false);
            case "heading":
                return line(texts.get(0), "globe-card-heading", false);
            case "place": {
                Label name = line(texts.get(0), "globe-card-place", false);
                name.setGraphic(new Circle(4, part.dot()));
                name.setGraphicTextGap(7);
                return row(name, line(texts.get(1), "globe-card-session", true), line(texts.get(2), "globe-card-note", true));
            }
            default: {
                Label text = line(texts.get(0), "globe-card-headline", true);
                VBox row = texts.size() == 1 ? row(text) : row(text, line(texts.get(1), "globe-card-note", true));
                if (!part.id().isEmpty()) row.getStyleClass().add("globe-card-link");
                row.setUserData(part.id());
                return row;
            }
        }
    }

    private static Label line(String text, String styleClass, boolean wrap) {
        Label label = new Label(text);
        label.getStyleClass().add(styleClass);
        label.setWrapText(wrap);
        // A line may stand in the card before it is in a window; its sign turns only while it is shown.
        label.sceneProperty().addListener((observable, before, scene) -> {
            if (label.getProperties().get(TURNING) instanceof Animation turning) {
                if (scene == null) turning.stop();
                else turning.play();
            }
        });
        showWaiting(label);
        return label;
    }

    /** How a line of the card ends that only says that something is still being read. */
    static final String WAITING = "geladen …";
    private static final String TURNING = "globe-waiting-sign";

    /**
     * A line that says something is still being read gets a small turning sign before its text, so that it
     * is plain that the program is at work; any other text takes the sign away again and stops it.
     */
    private static void showWaiting(Label label) {
        boolean waiting = label.getText() != null && label.getText().endsWith(WAITING);
        Object turning = label.getProperties().get(TURNING);
        if (waiting == (turning != null)) return;
        if (!waiting) {
            ((Animation) turning).stop();
            label.getProperties().remove(TURNING);
            label.setGraphic(null);
            return;
        }
        Arc arc = new Arc(0, 0, 4.5, 4.5, 0, 270);
        arc.setType(ArcType.OPEN);
        arc.setFill(null);
        arc.setStrokeWidth(1.5);
        arc.getStyleClass().add("globe-waiting");
        // The arc alone would wobble while turning, because its bounds are not round; the unseen circle holds them.
        Circle hold = new Circle(5.5, Color.TRANSPARENT);
        Group sign = new Group(hold, arc);
        RotateTransition turn = new RotateTransition(Duration.millis(900), arc);
        turn.setByAngle(360);
        turn.setInterpolator(Interpolator.LINEAR);
        turn.setCycleCount(Animation.INDEFINITE);
        label.setGraphic(sign);
        label.setGraphicTextGap(6);
        label.getProperties().put(TURNING, turn);
        if (label.getScene() != null) turn.play();
    }

    private static VBox row(Label... lines) {
        VBox row = new VBox(1, lines);
        row.getStyleClass().add("globe-card-row");
        return row;
    }

    /** Put the texts of a row of the same kind into the labels that are there. */
    private static void rewrite(Node node, CardPart part) {
        List<Node> lines = node instanceof Label ? List.of(node) : ((VBox) node).getChildren();
        for (int index = 0; index < lines.size(); index++) {
            Label label = (Label) lines.get(index);
            if (!part.texts().get(index).equals(label.getText())) {
                label.setText(part.texts().get(index));
                showWaiting(label);
            }
        }
        if (node instanceof VBox) node.setUserData(part.id());
        if (part.dot() != null && ((Label) lines.get(0)).getGraphic() instanceof Circle dot && !part.dot().equals(dot.getFill())) {
            dot.setFill(part.dot());
        }
    }

    /**
     * Fit the camera to the window, then place the halo, the rings and the names of the trading places that face
     * the camera. A name goes where it is free of the panels and of the other names, or is left out.
     */
    private void layoutOverlay() {
        if (!threeD || closed) return;
        double width = getWidth();
        double height = getHeight();
        if (width <= 0 || height <= 0) return;
        // The field of view spans the smaller side, so the globe is fitted to the window and not cut off.
        camera.setVerticalFieldOfView(height <= width);
        double distance = distance();
        double scale = scale();
        halo.setCenterX(width / 2);
        halo.setCenterY(height / 2);
        halo.setRadius(GlobeGeometry.rim(scale, RADIUS, distance) * 1.09);

        placedFor = new double[] {spin.getAngle(), tilt.getAngle(), distance};
        boolean restyled = overlayRestyled;
        overlayRestyled = false;
        List<double[]> taken = new ArrayList<>();
        for (Node panel : List.of(card, moment, legend)) {
            if (!panel.isVisible()) continue;
            Bounds bounds = panel.getBoundsInParent();
            taken.add(new double[] {bounds.getMinX(), bounds.getMinY(), bounds.getWidth(), bounds.getHeight()});
        }
        layoutBadges(width, height, distance, scale, restyled, taken);
        for (MarketCentre centre : labelOrder) {
            Label label = labels.get(centre.id());
            Circle ring = rings.get(centre.id());
            // Position in the scene's own space; the perspective is applied here.
            Point3D point = markers.get(centre.id()).localToScene(Point3D.ZERO);
            double facing = -distance * point.getZ() - RADIUS * RADIUS;
            if (facing <= 0.04 * RADIUS * RADIUS) {
                label.setVisible(false);
                ring.setUserData(null);
                ring.setVisible(false);
                continue;
            }
            double x = width / 2 + point.getX() / (point.getZ() + distance) * scale;
            double y = height / 2 + point.getY() / (point.getZ() + distance) * scale;
            ring.setCenterX(x);
            ring.setCenterY(y);
            // The marker's radius on screen; the ring beats around it while the place is open.
            ring.setUserData(open.contains(centre.id()) ? MARKER_RADIUS * scale / (point.getZ() + distance) : null);
            if (ring.getUserData() == null) ring.setVisible(false);
            // refresh() has changed the label's style class (open places are bold); without this the
            // width is still the one of the old style and the name is cut off with dots.
            if (restyled) label.applyCss();
            double labelWidth = label.prefWidth(-1);
            double labelHeight = label.prefHeight(-1);
            double[] place = GlobeGeometry.labelPlace(x, y, labelWidth, labelHeight, width, height, taken);
            label.setVisible(place != null);
            if (place == null) continue;
            taken.add(place);
            label.resizeRelocate(place[0], place[1], labelWidth, labelHeight);
        }
    }

    /**
     * The counts are what the globe is looked at for, so they are placed first and the names of cities around them. Where
     * countries are so close that their counts would cover each other, the higher one stays; closer up both are there.
     */
    private void layoutBadges(double width, double height, double distance, double scale, boolean restyled, List<double[]> taken) {
        List<Map.Entry<String, Label>> order = new ArrayList<>(badges.entrySet());
        order.sort(Comparator.comparing((Map.Entry<String, Label> entry) -> counts.getOrDefault(entry.getKey(), 0)).reversed()
                .thenComparing(Map.Entry::getKey));
        for (Map.Entry<String, Label> entry : order) {
            Label badge = entry.getValue();
            double[] anchor = (double[]) badge.getUserData();
            double[] direction = GlobeGeometry.direction(anchor[0], anchor[1]);
            Point3D point = globe.localToScene(direction[0] * RADIUS, direction[1] * RADIUS, direction[2] * RADIUS);
            boolean facing = -distance * point.getZ() - RADIUS * RADIUS > 0.04 * RADIUS * RADIUS;
            if (!facing) {
                badge.setVisible(false);
                continue;
            }
            if (restyled) badge.applyCss();
            double badgeWidth = badge.prefWidth(-1);
            double badgeHeight = badge.prefHeight(-1);
            double x = width / 2 + point.getX() / (point.getZ() + distance) * scale - badgeWidth / 2;
            double y = height / 2 + point.getY() / (point.getZ() + distance) * scale - badgeHeight / 2;
            // A count under a panel would be read as part of the panel.
            boolean free = taken.stream().noneMatch(box -> x + badgeWidth > box[0] && box[0] + box[2] > x
                    && y + badgeHeight > box[1] && box[1] + box[3] > y);
            badge.setVisible(free);
            if (!free) continue;
            taken.add(new double[] {x, y, badgeWidth, badgeHeight});
            badge.resizeRelocate(x, y, badgeWidth, badgeHeight);
        }
    }

    // ── Map texture ─────────────────────────────────────────────

    /**
     * Ask for the map to be painted. Several asks of one moment (news, colours and selection arrive together)
     * become one look; a look that is already on the globe or on its way costs nothing.
     */
    private void paint() {
        if (paintAsked) return;
        paintAsked = true;
        Platform.runLater(() -> {
            paintAsked = false;
            if (closed) return;
            Look look = look();
            if (look.equals(wanted)) return;
            wanted = look;
            if (painting == null) startPainting();
        });
    }

    /** The colour of every country as things stand, in the order of the shapes. */
    private Look look() {
        List<java.awt.Color> colour = new ArrayList<>();
        for (WorldShapes.Country country : shapes.countries()) colour.add(colours.apply(country.code()));
        return new Look(colour, colour, selectedKey);
    }

    /**
     * Paint the look asked for on a worker, one at a time: while data arrives in steps, a newer look waits for
     * the running one instead of painting beside it. The pictures are finished there as well, so the interface
     * only has to put them on.
     */
    private void startPainting() {
        Look look = wanted;
        Look before = painted;
        painting = look;
        boolean surfaceChanged = before == null || !look.surface().equals(before.surface())
                || !Objects.equals(look.selected(), before.selected());
        boolean glowChanged = threeD && (before == null || !look.glow().equals(before.glow()));
        List<WorldShapes.Country> countries = shapes.countries();
        worker.execute(() -> {
            Image surfaceImage = null;
            Image glowImage = null;
            try {
                Map<WorldShapes.Country, java.awt.Color> surfaceFill = new java.util.IdentityHashMap<>();
                Map<WorldShapes.Country, java.awt.Color> glowFill = new java.util.IdentityHashMap<>();
                for (int index = 0; index < countries.size(); index++) {
                    surfaceFill.put(countries.get(index), look.surface().get(index));
                    glowFill.put(countries.get(index), look.glow().get(index));
                }
                if (surfaceChanged) {
                    surfaceImage = image(WorldTexture.surface(shapes, SURFACE_WIDTH, palette, surfaceFill::get, look.selected()));
                }
                if (glowChanged) glowImage = image(WorldTexture.glow(shapes, GLOW_WIDTH, palette, glowFill::get));
            } finally {
                Image surfaceDone = surfaceImage;
                Image glowDone = glowImage;
                Platform.runLater(() -> finished(look, surfaceDone, glowDone));
            }
        });
    }

    private void finished(Look look, Image surfaceImage, Image glowImage) {
        painting = null;
        if (closed) return;
        painted = look;
        if (surfaceImage != null) {
            heldSurface = surfaceImage;
            surfacesPainted++;
        }
        if (glowImage != null) heldGlow = glowImage;
        // Putting a map on costs the graphics card a moment; turning the globe comes first.
        if (!pressed) wear();
        if (!look.equals(wanted)) startPainting();
    }

    /** Put the finished pictures on the globe. */
    private void wear() {
        if (closed) return;
        if (heldSurface != null) {
            if (threeD) {
                surface.setDiffuseColor(Color.WHITE);
                surface.setDiffuseMap(heldSurface);
            } else {
                flat.setImage(heldSurface);
            }
            heldSurface = null;
            surfacesWorn++;
        }
        if (heldGlow != null) {
            surface.setSelfIlluminationMap(heldGlow);
            heldGlow = null;
        }
    }

    private static Image image(java.awt.image.BufferedImage picture) {
        return image(WorldTexture.pixels(picture), picture.getWidth(), picture.getHeight());
    }

    private static Image image(int[] pixels, int width, int height) {
        WritableImage image = new WritableImage(width, height);
        image.getPixelWriter().setPixels(0, 0, width, height, PixelFormat.getIntArgbPreInstance(), pixels, 0, width);
        return image;
    }

    /** The colour of a trading place on the globe, and of its region wherever the window names it. */
    static Color color(MarketCentre.Phase phase) {
        return switch (phase) {
            case OPEN -> OPEN;
            case BREAK -> PAUSED;
            case CLOSED -> CLOSED;
        };
    }

    private static Color fx(java.awt.Color color) {
        return Color.rgb(color.getRed(), color.getGreen(), color.getBlue(), color.getAlpha() / 255.0);
    }

    private static double clamp(double value, double low, double high) {
        return Math.max(low, Math.min(high, value));
    }

    @Override public void close() {
        closed = true;
        ticker.stop();
        pulse.stop();
        nextFrame.stop();
        if (flight != null) flight.stop();
    }
}
