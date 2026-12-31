package demo.ui.fx.world;

import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.WorldCountries;
import com.aresstack.aitrader.domain.world.GeoPoint;
import com.aresstack.aitrader.domain.world.MarketCentre;
import com.aresstack.aitrader.domain.world.MarketRegion;
import com.aresstack.aitrader.domain.world.SunPosition;
import demo.ui.fx.ui.OnScreen;
import javafx.animation.Animation;
import javafx.animation.AnimationTimer;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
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
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.PhongMaterial;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;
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
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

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
    /** A small country is not shown larger than one of this many degrees, so its neighbours stay in sight. */
    private static final double NEAREST = 9;
    /** So many degrees around a strait or a canal are shown, enough to see what lies at its two ends. */
    private static final double AROUND_SPOT = 13;
    /** So many degrees around a country somebody shows, enough to see where in the world it lies. */
    private static final double AROUND_COUNTRY = 26;
    /** So far from the equator several countries are looked at from. */
    private static final double FARTHEST_NORTH = 40, FARTHEST_SOUTH = 25;
    /** What is farther than this from the middle of the view stands so near the rim that nobody finds it there. */
    private static final double IN_SIGHT = 76;
    /** A globe with a smaller radius on the screen has no room for the names of the trading places beside those of a share's countries. */
    private static final double CROWDED = 120;
    /** What is nearer to the camera than this is not drawn: an arc that rises beside it would cross the whole view. */
    private static final double NEAREST_DRAWN = 15;
    private static final int SURFACE_WIDTH = 4096;
    private static final int GLOW_WIDTH = 2048;
    /** Labels are placed in this order while they fit; open places always come first. */
    private static final List<String> LABEL_ORDER = List.of("frankfurt", "newyork", "tokyo", "london", "hongkong",
            "shanghai", "mumbai", "sydney", "saopaulo", "singapore", "toronto", "paris", "zurich", "seoul", "johannesburg");
    private static final Color OPEN = Color.web("#35b88a");
    private static final Color PAUSED = Color.web("#e0a84a");
    private static final Color CLOSED = Color.web("#7d8794");
    private static final double MARKER_RADIUS = 1.25;
    /** What the dark side of the globe still gets of light. */
    private static final Color NIGHT = Color.gray(0.42);
    /** One beat of the ring around an open trading place, and how often it is redrawn within it. */
    private static final double PULSE_MILLIS = 2200;
    private static final double PULSE_STEP_MILLIS = 80;
    private static final Set<Cursor> RESIZE_CURSORS = Set.of(Cursor.N_RESIZE, Cursor.S_RESIZE, Cursor.E_RESIZE,
            Cursor.W_RESIZE, Cursor.NE_RESIZE, Cursor.NW_RESIZE, Cursor.SE_RESIZE, Cursor.SW_RESIZE);

    private final WorldShapes shapes;
    private final List<MarketCentre> centres;
    private final Supplier<Instant> clock;
    private final Executor worker;
    private final boolean threeD = Platform.isSupported(ConditionalFeature.SCENE3D);

    private final Rotate spin = new Rotate(0, Rotate.Y_AXIS);
    private final Rotate tilt = new Rotate(0, Rotate.X_AXIS);
    private final Group globe = new Group();
    private final PerspectiveCamera camera = new PerspectiveCamera(true);
    private final PhongMaterial surface = new PhongMaterial();
    private final PointLight sun = new PointLight(Color.WHITE);
    private final AmbientLight night = new AmbientLight(NIGHT);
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
    private final StackPane legend = new StackPane(legendBar);
    /** Style classes of the scales: moves of prices, how much is going on, how much of a country it is. */
    private static final List<String> LEGENDS = List.of("moves", "heat", "share");
    /** How far what lies over the globe stays away from its edge. */
    static final double EDGE = 14;
    /** What is known about the chosen country. */
    private final CountryCard card = new CountryCard(this::cardChanged);
    private final ImageView flat = new ImageView();
    private final Timeline ticker;
    private final Timeline pulse;
    /** Says that this machine has no 3D; null where it has. */
    private Label notice;

    private MeshView earth;
    private Timeline flight;
    /** The flight also changes the zoom; the user's wheel then ends it. */
    private boolean zooming;
    /** Where the flight ends: latitude, longitude (as the spin angle) and distance. */
    private double[] bound = {0, 0, START_DISTANCE};
    private String selectedKey;
    private Consumer<String> onCountry = code -> {
    };
    /** The map mode's colour per country code. */
    private Function<String, java.awt.Color> colours = code -> null;
    /** The map is read like a page of an atlas: evenly lit and without the trading places. */
    private boolean atlas;
    /** What the panel knows about a country: for its card, and in a few words beside its name under the pointer. */
    private Function<String, CountryFacts> facts = code -> CountryFacts.NONE;
    private Function<String, String> hints = code -> "";
    /** What stands on the countries themselves. */
    private final GlobeSigns signs;
    /** Countries that belong together and are marked as one, such as those of a region. */
    private Set<String> marked = Set.of();
    /** Straits and other spots that are no country. */
    private final GlobePins pins = new GlobePins(labelLayer);
    /** Where the company the window is about sells and buys. */
    private final GlobeArcs arcs;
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
    private record Look(List<java.awt.Color> colours, String selected, Set<String> marked, boolean atlas) {
        WorldTexture.Palette palette() {
            return atlas ? WorldTexture.Palette.atlas() : WorldTexture.Palette.dark();
        }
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
        arcs = new GlobeArcs(labelLayer, shapes);
        signs = new GlobeSigns(labelLayer, shapes);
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

        widthProperty().addListener(observable -> card.fit(getWidth(), getHeight()));
        heightProperty().addListener(observable -> card.fit(getWidth(), getHeight()));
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
        // The rings beat twelve times a second. While nobody sees them they would keep the whole window busy.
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

    /** The card has more or less room than before, or was folded. */
    private void cardChanged() {
        fillCard(clock.get());
        placeOverlay();
    }

    CountryCard card() {
        return card;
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
        surface.setDiffuseColor(fx(WorldTexture.Palette.dark().sea()));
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

    /** Whether a click on this place narrows the events; for the few areas nobody has a code for there is nothing to narrow them to. */
    boolean clickable(WorldCountries.Place place) {
        return place.codes().isEmpty() || place.codes().stream().map(shapes::byKey).flatMap(Optional::stream).anyMatch(country -> !country.code().isEmpty());
    }

    /** The user has clicked a country, or the sea. */
    private void pick(WorldShapes.Country country) {
        select(country == null ? null : country.key());
        // A few areas belong to no country anybody has a code for; they have a card, and nothing to narrow the events to.
        onCountry.accept(country == null || country.code().isEmpty() ? null : country.code());
    }

    /** Told the ISO code of a country the user has clicked; null for the sea. */
    void onCountry(Consumer<String> listener) {
        onCountry = listener;
    }

    /** Turn the globe to a country, at the zoom of the user; the euro area is seen from its middle. An unknown code changes nothing. */
    void flyToCountry(String code) {
        double[] middle = middle(shapes, code);
        if (middle != null) flyTo(middle[0], middle[1]);
    }

    /** Where a country is on the globe, as latitude and longitude; null for an unknown code. */
    static double[] middle(WorldShapes shapes, String code) {
        return HeadlinePlaces.EURO_AREA.equals(code) ? new double[] {48, 9} : shapes.byKey(code).map(WorldShapes.Country::anchor).orElse(null);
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
            text = countryAt(event).map(country -> {
                String hint = hints.apply(country.code());
                return hint.isEmpty() ? country.name() : country.name() + " · " + hint;
            }).orElse(null);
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
        if (zooming && flight != null) flight.stop();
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
        fly(latitude, longitude, null);
    }

    /** @param distance of the camera when it has arrived; null leaves the zoom to the user, also on the way */
    private void fly(double latitude, double longitude, Double distance) {
        if (!threeD) return;
        if (flight != null) flight.stop();
        // The short way round: the spin angle is not limited to one turn.
        double targetSpin = spin.getAngle() + GeoPoint.normalizeLongitude(longitude - spin.getAngle());
        double targetTilt = clamp(latitude, -85, 85);
        List<KeyValue> target = new ArrayList<>(List.of(new KeyValue(spin.angleProperty(), targetSpin, Interpolator.EASE_BOTH),
                new KeyValue(tilt.angleProperty(), targetTilt, Interpolator.EASE_BOTH)));
        zooming = distance != null;
        double targetDistance = zooming ? clamp(distance, MIN_DISTANCE, MAX_DISTANCE) : distance();
        if (zooming) target.add(new KeyValue(camera.translateZProperty(), -targetDistance, Interpolator.EASE_BOTH));
        bound = new double[] {targetTilt, targetSpin, targetDistance};
        flight = new Timeline(new KeyFrame(Duration.millis(650), target.toArray(KeyValue[]::new)));
        flight.play();
    }

    /** Where the globe stands when it has arrived: latitude, longitude and distance; where it is when it rests. */
    private double[] bound() {
        return flying() ? bound : new double[] {tilt.getAngle(), spin.getAngle(), distance()};
    }

    /** The globe is on its way to a place it was sent to. */
    boolean flying() {
        return flight != null && flight.getStatus() == Animation.Status.RUNNING;
    }

    /**
     * Turns to these countries and goes as near as all of them stay in sight, so a region is seen whole and a single
     * country large. Without a known country among them nothing changes.
     */
    void approach(Collection<String> codes) {
        List<WorldShapes.Country> countries = HeadlinePlaces.spread(codes).stream().map(shapes::byKey).flatMap(Optional::stream).toList();
        if (countries.isEmpty()) return;
        double[] sum = new double[3];
        List<double[]> places = countries.stream().map(country -> GlobeGeometry.direction(country.anchor()[0], country.anchor()[1])).toList();
        for (double[] place : places) for (int axis = 0; axis < 3; axis++) sum[axis] += place[axis];
        double length = Math.sqrt(sum[0] * sum[0] + sum[1] * sum[1] + sum[2] * sum[2]);
        // Countries all around the world have no middle; they are seen from the first one.
        double[] middle = length < 1e-6 ? places.get(0) : new double[] {sum[0] / length, sum[1] / length, sum[2] / length};
        double farthest = 0;
        for (int index = 0; index < places.size(); index++) {
            farthest = Math.max(farthest, GlobeGeometry.angle(middle, places.get(index)) + countries.get(index).reach());
        }
        double[] at = GlobeGeometry.latLon(middle[0], middle[1], middle[2]);
        fly(at[0], at[1], GlobeGeometry.distanceFor(Math.max(NEAREST, farthest), RADIUS, FIELD_OF_VIEW, 0.8));
    }

    /**
     * Turns so that these countries are in sight together, and never so far to the north or south that the map looks
     * strange: from America to China the shortest way leads past the pole, but nobody knows the world from up there.
     *
     * @param codes the most important ones first: nobody sees the whole globe at once, so the last ones stay behind it
     */
    void survey(Collection<String> codes) {
        List<double[]> places = codes.stream().map(code -> middle(shapes, code)).filter(Objects::nonNull)
                .map(place -> GlobeGeometry.direction(place[0], place[1])).toList();
        if (places.isEmpty()) return;
        double[] from = GlobeGeometry.overlook(places, -FARTHEST_SOUTH, FARTHEST_NORTH);
        for (int seen = places.size() - 1; from[2] > IN_SIGHT && seen > 0; seen--) {
            from = GlobeGeometry.overlook(places.subList(0, seen), -FARTHEST_SOUTH, FARTHEST_NORTH);
        }
        // The arcs rise above the globe and need some room at its rim.
        fly(from[0], from[1], GlobeGeometry.distanceFor(Math.max(AROUND_COUNTRY, from[2] + 6), RADIUS, FIELD_OF_VIEW, 0.78));
    }

    /** Turns to a spot that is no country, near enough to see it. */
    void approach(GeoPoint spot) {
        fly(spot.latitude(), spot.longitude(), GlobeGeometry.distanceFor(AROUND_SPOT, RADIUS, FIELD_OF_VIEW, 0.8));
    }

    /** Back to the distance the globe is seen whole from; where it turns to right now stays in the middle. */
    void retreat() {
        double[] to = bound();
        fly(to[0], to[1], START_DISTANCE);
    }

    /** Nearer to the place it shows or turns to, or farther away. */
    void zoom(boolean nearer) {
        double[] to = bound();
        fly(to[0], to[1], RADIUS + (to[2] - RADIUS) * (nearer ? 0.6 : 1 / 0.6));
    }

    private double distance() {
        return -camera.getTranslateZ();
    }

    // ── Overlays ────────────────────────────────────────────────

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

    /** What stands on the countries, the most important first; where there is no room the later ones are left out. */
    void showSigns(List<GlobeSigns.Sign> wanted) {
        if (!threeD || !signs.show(wanted)) return;
        overlayRestyled = true;
        placeOverlay();
    }

    /** What the pointer says about a country behind its name; empty for nothing. */
    void showHints(Function<String, String> byCode) {
        hints = byCode;
    }

    /**
     * What the panel knows about a country.
     *
     * @param places   its trading places belong on the card
     * @param sections what stands below them
     * @param brief    the one line there is room for in a small window; empty for none
     * @param nothing  what the card says when there is nothing else
     */
    record CountryFacts(boolean places, List<CountryCard.Section> sections, String brief, String nothing) {
        static final CountryFacts NONE = new CountryFacts(true, List.of(), "", "Hier gibt es keinen Handelsplatz.");
    }

    /** @param byCode the map mode's colour per ISO code, null for a country the mode says nothing about */
    void showColours(Function<String, java.awt.Color> byCode) {
        showColours(byCode, false);
    }

    /** @param evenly the map is read like a page of an atlas: every colour as it is, no day and night, no trading places */
    void showColours(Function<String, java.awt.Color> byCode, boolean evenly) {
        colours = byCode == null ? code -> null : byCode;
        if (atlas != evenly) {
            atlas = evenly;
            markers.values().forEach(marker -> marker.setVisible(!evenly));
            updatePulse();
            placeOverlay();
        }
        paint();
    }

    /** What the card of a chosen country shows. */
    void showFacts(Function<String, CountryFacts> byCode) {
        facts = byCode;
        fillCard(clock.get());
    }

    /** Marks countries that belong together with a bright border, such as those of a region; none takes the mark away. */
    void mark(Set<String> codes) {
        if (marked.equals(codes)) return;
        marked = Set.copyOf(codes);
        paint();
    }

    /** Names spots that are no country, such as a strait; none takes the names away. */
    void pin(List<GlobePins.Pin> spots) {
        if (!threeD || !pins.show(spots)) return;
        overlayRestyled = true;
        placeOverlay();
    }

    /** Draws where a company sells and buys; {@link GlobeArcs.Company#NONE} takes it away. */
    void connect(GlobeArcs.Company company) {
        if (!arcs.show(company) || !threeD) return;
        overlayRestyled = true;
        placeOverlay();
    }

    GlobeArcs arcs() {
        return arcs;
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
            legendBar.getStyleClass().removeAll(LEGENDS);
            legendBar.getStyleClass().add(look);
        }
        legend(true);
    }

    /** The colours mean nothing by themselves, so there is no scale. */
    void hideLegend() {
        legend(false);
    }

    private void legend(boolean wanted) {
        if (legend.isVisible() == wanted) return;
        legend.setVisible(wanted);
        legend.setManaged(wanted);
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

    /** For tests: what stands on the countries. */
    GlobeSigns signs() {
        return signs;
    }

    /** The ISO code of the chosen country; empty for none. */
    String selected() {
        return shapes.byKey(selectedKey).map(WorldShapes.Country::code).orElse("");
    }

    /** The key of the chosen country, also for the few that have no code; empty for none. */
    String selectedKey() {
        return shapes.byKey(selectedKey).map(WorldShapes.Country::key).orElse("");
    }

    /** For tests: the style class of the scale's colours; empty while there is no scale. */
    String legendLook() {
        return legend.isVisible() ? LEGENDS.stream().filter(legendBar.getStyleClass()::contains).findFirst().orElse("") : "";
    }

    /** For tests: what the legend's tooltip says. */
    String legendMeaning() {
        return legendTip.getText();
    }

    /** The name of a country as the globe writes it; empty for a code it does not draw. */
    String name(String code) {
        return shapes.byKey(code).map(WorldShapes.Country::name).orElse("");
    }

    /** What the map mode says about a country in a few words; empty for nothing. */
    String hint(String code) {
        return hints.apply(code);
    }

    /** Everything the card of a country says, whether it is open or not. */
    List<CountryCard.Line> lines(String code) {
        return shapes.byKey(code).map(country -> cardLines(country, clock.get(), false)).orElse(List.of());
    }

    /** The countries that are marked together. */
    Set<String> marked() {
        return marked;
    }

    List<GlobePins.Pin> pins() {
        return pins.shown();
    }

    /**
     * Shows a place to somebody without choosing it: one country gets its card, several are marked together, and a strait gets
     * its name on the map. What was shown this way before makes room.
     *
     * @param near true to go as near as the place allows; false shows a single country with what lies around it
     */
    void present(WorldCountries.Place place, boolean near) {
        boolean country = place.spot() == null && place.codes().size() == 1;
        select(country ? place.codes().iterator().next() : null);
        mark(country ? Set.of() : place.codes());
        pin(place.spot() == null ? List.of() : List.of(new GlobePins.Pin(place.label(), place.spot())));
        if (place.spot() != null) approach(place.spot());
        else if (place.everywhere()) retreat();
        else if (country && !near) surround(place.codes().iterator().next());
        else approach(place.codes());
    }

    /** Turns to a country and shows it whole with its neighbours; the zoom of the user stays where it does that already. */
    private void surround(String key) {
        shapes.byKey(key).ifPresent(country -> {
            double reach = Math.max(NEAREST, country.reach());
            double nearest = GlobeGeometry.distanceFor(reach, RADIUS, FIELD_OF_VIEW, 0.8);
            double farthest = GlobeGeometry.distanceFor(Math.max(AROUND_COUNTRY, reach * 1.3), RADIUS, FIELD_OF_VIEW, 0.8);
            fly(country.anchor()[0], country.anchor()[1], clamp(bound()[2], nearest, Math.max(nearest, farthest)));
        });
    }

    /**
     * What an advisor can name and point at: the countries that have something to say and every trading place, and by name also
     * every other country, the parts of the world and the straits. Showing one turns the globe there and marks it.
     */
    demo.ui.fx.present.Presentable presentation(WorldCountries countries) {
        return new demo.ui.fx.present.Presentable() {
            private boolean held;
            private String before;
            private Set<String> markedBefore = Set.of();

            @Override public String heading() {
                return "Länder mit Angaben auf der Karte und Handelsplätze";
            }

            @Override public List<Item> items() {
                Instant now = clock.get();
                List<Item> items = new ArrayList<>();
                for (GlobeSigns.Sign sign : signs.shown()) shapes.byKey(sign.code()).ifPresent(country -> items.add(item(country)));
                for (MarketCentre centre : centres) {
                    String country = shapes.byKey(centre.countryCode()).map(WorldShapes.Country::name).orElse(centre.countryCode());
                    items.add(new Item(centre.id(), centre.city() + " · " + centre.exchange() + " · " + country + " · "
                            + WorldText.session(centre, now)));
                }
                return items;
            }

            private Item item(WorldShapes.Country country) {
                String hint = hints.apply(country.code());
                return new Item("land-" + country.key(), hint.isEmpty() ? country.name() : country.name() + " · " + hint);
            }

            /** Somebody who asks for "Chile" means the country, so the countries come before the trading places. */
            @Override public List<Item> all() {
                List<Item> items = new ArrayList<>(shapes.countries().stream().map(this::item).toList());
                for (WorldCountries.Place area : countries.areas()) items.add(new Item("gebiet-" + area.label(), area.label()));
                Set<String> known = items.stream().map(Item::id).collect(Collectors.toSet());
                items().stream().filter(item -> !known.contains(item.id())).forEach(items::add);
                return items;
            }

            @Override public Optional<Spot> show(String id) {
                String asked = id.toLowerCase(Locale.ROOT);
                if (asked.startsWith("land-")) {
                    return shapes.countries().stream().filter(country -> country.key().equalsIgnoreCase(id.substring(5))).findFirst()
                            .map(country -> hold(new WorldCountries.Place(country.name(), Set.of(country.key()), true)));
                }
                if (asked.startsWith("gebiet-")) {
                    WorldCountries.Place area = countries.place(id.substring(7));
                    return area.known() && !area.everywhere() ? Optional.of(hold(area)) : Optional.empty();
                }
                for (MarketCentre centre : centres) {
                    if (!centre.id().equalsIgnoreCase(id)) continue;
                    remember();
                    select(centre.countryCode());
                    flyTo(centre.location().latitude(), centre.location().longitude());
                    return Optional.of(spot(true));
                }
                return Optional.empty();
            }

            private Spot hold(WorldCountries.Place place) {
                remember();
                present(place, false);
                return spot(place.spot() == null && place.codes().size() == 1);
            }

            /** The card of a country is framed; for several countries there is none, so the frame goes around the globe. */
            private Spot spot(boolean country) {
                return country ? new Spot(card, card::getLayoutBounds) : new Spot(GlobeView.this, GlobeView.this::getLayoutBounds);
            }

            private void remember() {
                if (held) return;
                before = selectedKey;
                markedBefore = marked;
                held = true;
            }

            @Override public void release() {
                if (held) {
                    select(before);
                    mark(markedBefore);
                    pin(List.of());
                }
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
        boolean beating = threeD && !closed && !atlas && OnScreen.seen(this) && !open.isEmpty();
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

    /** Brings the card up to date; it changes only what differs. */
    private void fillCard(Instant now) {
        Optional<WorldShapes.Country> country = shapes.byKey(selectedKey);
        if (country.isEmpty()) card.clear();
        else card.show(country.get().name(), cardLines(country.get(), now, card.brief()));
    }

    private List<CountryCard.Line> cardLines(WorldShapes.Country country, Instant now, boolean brief) {
        CountryFacts known = facts.apply(country.code());
        if (brief) return known.brief().isEmpty() ? List.of() : List.of(new CountryCard.Row(known.brief(), ""));
        List<CountryCard.Line> lines = new ArrayList<>();
        if (known.places()) {
            for (MarketCentre centre : centres) {
                if (!centre.countryCode().equals(country.code())) continue;
                lines.add(new CountryCard.Place(centre.city() + " · " + centre.exchange(), WorldText.session(centre, now),
                        WorldText.localTime(centre, now), color(centre.sessionAt(now).phase())));
            }
        }
        for (CountryCard.Section section : known.sections()) {
            lines.add(new CountryCard.Heading(section.heading(), section.about()));
            lines.addAll(section.lines());
        }
        if (lines.isEmpty()) lines.add(new CountryCard.Note(known.nothing()));
        return lines;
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
        UnaryOperator<double[]> screen = direction -> {
            Point3D point = globe.localToScene(direction[0] * RADIUS, direction[1] * RADIUS, direction[2] * RADIUS);
            boolean facing = -distance * point.getZ() - RADIUS * RADIUS > 0.04 * RADIUS * RADIUS;
            return facing ? new double[] {width / 2 + point.getX() / (point.getZ() + distance) * scale,
                    height / 2 + point.getY() / (point.getZ() + distance) * scale} : null;
        };
        pins.place(screen, width, height, taken);
        arcs.place(point -> {
            Point3D at = globe.localToScene(point[0] * RADIUS, point[1] * RADIUS, point[2] * RADIUS);
            double depth = at.getZ() + distance;
            if (depth < NEAREST_DRAWN || GlobeGeometry.hidden(new double[] {at.getX(), at.getY(), at.getZ()}, RADIUS, distance)) return null;
            return new double[] {width / 2 + at.getX() / depth * scale, height / 2 + at.getY() / depth * scale};
        }, width, height, taken);
        // They are what the globe is looked at for, so they are placed first and the names of cities around them.
        signs.place(1 / GlobeGeometry.degreesPerPixel(scale, RADIUS, distance), restyled, screen, taken);
        // On a small globe the countries of a share need the room.
        boolean crowded = !arcs.shown().ways().isEmpty() && halo.getRadius() < CROWDED;
        for (MarketCentre centre : labelOrder) {
            Label label = labels.get(centre.id());
            Circle ring = rings.get(centre.id());
            // Position in the scene's own space; the perspective is applied here.
            Point3D point = markers.get(centre.id()).localToScene(Point3D.ZERO);
            double facing = -distance * point.getZ() - RADIUS * RADIUS;
            if (atlas || facing <= 0.04 * RADIUS * RADIUS) {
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
            double[] place = crowded ? null : GlobeGeometry.labelPlace(x, y, labelWidth, labelHeight, width, height, taken);
            label.setVisible(place != null);
            if (place == null) continue;
            taken.add(place);
            label.resizeRelocate(place[0], place[1], labelWidth, labelHeight);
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
        return new Look(colour, selectedKey, marked, atlas);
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
        boolean surfaceChanged = !look.equals(before);
        // Evenly lit, the globe needs no glow that keeps its dark side readable.
        boolean glowChanged = threeD && surfaceChanged && !(before != null && look.atlas() && before.atlas());
        List<WorldShapes.Country> countries = shapes.countries();
        worker.execute(() -> {
            Image surfaceImage = null;
            Image glowImage = null;
            try {
                Map<WorldShapes.Country, java.awt.Color> fill = new java.util.IdentityHashMap<>();
                for (int index = 0; index < countries.size(); index++) fill.put(countries.get(index), look.colours().get(index));
                if (surfaceChanged) {
                    surfaceImage = image(WorldTexture.surface(shapes, SURFACE_WIDTH, look.palette(), fill::get, look.selected(), look.marked()));
                }
                if (glowChanged) {
                    glowImage = image(look.atlas() ? WorldTexture.glow(shapes, GLOW_WIDTH, look.palette())
                            : WorldTexture.glow(shapes, GLOW_WIDTH, look.palette(), fill::get, look.selected(), look.marked()));
                }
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
        // The light changes together with the colours made for it.
        if (painted != null && threeD) {
            sun.setLightOn(!painted.atlas());
            night.setColor(painted.atlas() ? Color.WHITE : NIGHT);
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
