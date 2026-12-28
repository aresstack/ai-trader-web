package demo.ui.fx.world;

import com.aresstack.aitrader.application.world.WorldNews;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.world.GeoPoint;
import com.aresstack.aitrader.domain.world.MarketCentre;
import com.aresstack.aitrader.domain.world.MarketRegion;
import com.aresstack.aitrader.domain.world.SunPosition;
import javafx.animation.Animation;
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
import javafx.scene.control.Button;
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
import javafx.scene.layout.VBox;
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

import java.awt.image.BufferedImage;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Set;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The world as the centre of the desk: a globe that turns and zooms, lit where it is day, with
 * the trading places on it and what they are doing right now.
 *
 * <p>Drag turns it, the wheel zooms, a click picks a country or a trading place. The status at
 * the top left names the three sessions; a click on one flies there. Everything shown depends
 * on one clock, so the same view can later show any other moment.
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

    /** Headlines listed on the card of a country; the rest is counted. */
    private static final int CARD_HEADLINES = 5;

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
    private final Map<MarketRegion, Button> regionButtons = new EnumMap<>(MarketRegion.class);
    private final Circle halo = new Circle();
    private final Pane labelLayer = new Pane();
    private final Label hover = new Label();
    private final Label clockLine = new Label();
    private final Label newsLine = new Label();
    private final VBox card = new VBox(6);
    private final ImageView flat = new ImageView();
    private final Timeline ticker;
    private final Timeline pulse;
    private Node status;

    private MeshView earth;
    private Timeline flight;
    private String selectedKey;
    private WorldNews news = WorldNews.none();
    /** The map mode's colour per country code; null while the globe colours by news itself. */
    private Function<String, java.awt.Color> colours;
    /** What the panel knows about a country beyond trading places and headlines. */
    private Function<String, List<CardSection>> facts = code -> List.of();
    private boolean ownStatus;
    /** Countries with headlines carry a small count on the globe, whatever the map is coloured by. */
    private final Map<String, Label> badges = new LinkedHashMap<>();
    private static final int MOST_BADGES = 14;
    private int paintGeneration;
    private int glowGeneration;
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
            getChildren().add(flat);
        }
        labelLayer.getChildren().add(hover);
        status = buildStatus();
        buildCard();
        StackPane.setAlignment(status, Pos.TOP_LEFT);
        StackPane.setAlignment(card, Pos.TOP_RIGHT);
        StackPane.setMargin(status, new Insets(14));
        StackPane.setMargin(card, new Insets(14));
        getChildren().addAll(labelLayer, status, card);
        if (!threeD) {
            // Something is wrong here, so it is said; how to use the globe is a tooltip of the title instead.
            Label notice = new Label("3D steht auf diesem Rechner nicht zur Verfügung; die Karte wird flach gezeigt.");
            notice.getStyleClass().add("globe-hint");
            notice.setMouseTransparent(true);
            StackPane.setAlignment(notice, Pos.BOTTOM_LEFT);
            StackPane.setMargin(notice, new Insets(10, 14, 10, 14));
            getChildren().add(notice);
        }

        // The overlay is placed once per frame in layoutChildren, however many of these change within it.
        spin.angleProperty().addListener(observable -> requestLayout());
        tilt.angleProperty().addListener(observable -> requestLayout());
        camera.translateZProperty().addListener(observable -> requestLayout());

        // The user's own part of the world faces the camera at the start.
        GeoPoint home = home();
        spin.setAngle(home.longitude());
        tilt.setAngle(home.latitude());
        paintGlow();
        paintSurface();
        ticker = new Timeline(new KeyFrame(Duration.seconds(15), event -> refresh()));
        ticker.setCycleCount(Animation.INDEFINITE);
        ticker.play();
        pulse = new Timeline(new KeyFrame(Duration.millis(PULSE_STEP_MILLIS), event -> beat()));
        pulse.setCycleCount(Animation.INDEFINITE);
        sceneProperty().addListener(observable -> updatePulse());
        refresh();
    }

    @Override protected void layoutChildren() {
        super.layoutChildren();
        layoutOverlay();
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
        if (!click) return;
        Node hit = event.getPickResult().getIntersectedNode();
        if (hit != null && hit.getUserData() instanceof MarketCentre centre) {
            select(shapes.byKey(centre.countryCode()).map(WorldShapes.Country::key).orElse(null));
            flyTo(centre.location().latitude(), centre.location().longitude());
            return;
        }
        select(countryAt(event).map(WorldShapes.Country::key).orElse(null));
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
        hover.autosize();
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

    private Node buildStatus() {
        Label title = new Label("WELTLAGE");
        title.getStyleClass().add("globe-title");
        if (threeD) title.setTooltip(new Tooltip("Ziehen dreht · Mausrad zoomt · Klick wählt Land oder Handelsplatz"));
        clockLine.getStyleClass().add("globe-clock");
        VBox box = new VBox(4, title, clockLine);
        for (MarketRegion region : MarketRegion.values()) {
            Button button = new Button();
            button.getStyleClass().add("globe-region");
            button.setFocusTraversable(false);
            button.setMaxWidth(Double.MAX_VALUE);
            button.setAlignment(Pos.BASELINE_LEFT);
            button.setOnAction(event -> {
                double[] view = view(region);
                flyTo(view[0], view[1]);
            });
            regionButtons.put(region, button);
            box.getChildren().add(button);
        }
        newsLine.getStyleClass().add("globe-news-line");
        newsLine.setText(WorldText.news(news));
        box.getChildren().add(newsLine);
        box.getStyleClass().add("globe-hud");
        box.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        return box;
    }

    private void buildCard() {
        card.getStyleClass().addAll("globe-hud", "globe-card");
        card.setPrefWidth(300);
        card.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        card.setVisible(false);
        card.setManaged(false);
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

    /**
     * Lay the news over the world: countries glow by how much is reported about them, and the card of the chosen
     * country lists its headlines.
     */
    public void showNews(WorldNews value) {
        news = value == null ? WorldNews.none() : value;
        if (!ownStatus) newsLine.setText(WorldText.news(news));
        paintSurface();
        fillCard(clock.get());
        showBadges();
    }

    /** One count per country with headlines, the countries with the most first. */
    private void showBadges() {
        labelLayer.getChildren().removeAll(badges.values());
        badges.clear();
        if (!threeD) return;
        news.byCountry().entrySet().stream()
                .sorted((a, b) -> Integer.compare(b.getValue().size(), a.getValue().size())).limit(MOST_BADGES)
                .forEach(entry -> shapes.byKey(entry.getKey()).ifPresent(country -> {
                    Label badge = new Label(String.valueOf(entry.getValue().size()));
                    badge.getStyleClass().add("globe-badge");
                    badge.setManaged(false);
                    badge.setVisible(false);
                    badge.setUserData(country.anchor());
                    badges.put(country.code(), badge);
                    labelLayer.getChildren().add(badge);
                }));
        requestLayout();
    }

    /**
     * A part of a country's card that the panel supplies, e.g. its index or its coming releases.
     *
     * @param heading small title above the rows
     */
    record CardSection(String heading, List<CardRow> rows) {
    }

    /** @param note smaller second line; empty for none */
    record CardRow(String text, String note) {
    }

    /**
     * Colour the countries by a map mode instead of by their news.
     *
     * @param byCode colour per ISO code, null for a country the mode says nothing about; null as a whole brings
     *               the globe's own news colours back
     */
    void showColours(Function<String, java.awt.Color> byCode) {
        colours = byCode;
        paintSurface();
        paintGlow();
    }

    /** What a chosen country's card shows between its trading places and its headlines. */
    void showFacts(Function<String, List<CardSection>> byCode) {
        facts = byCode == null ? code -> List.of() : byCode;
        fillCard(clock.get());
    }

    /** The lines under the sessions, one per kind of data; replaces the globe's own line about the news. */
    void showStatus(String lines) {
        ownStatus = true;
        newsLine.setText(lines);
    }

    /** What an advisor can name and point at: every trading place; showing one turns to it and opens its card. */
    public demo.ui.fx.present.Presentable presentation() {
        return new demo.ui.fx.present.Presentable() {
            private boolean held;
            private String before;

            @Override public String heading() {
                return "Handelsplätze auf der Karte";
            }

            @Override public List<Item> items() {
                Instant now = clock.get();
                List<Item> items = new ArrayList<>();
                for (MarketCentre centre : centres) {
                    String country = shapes.byKey(centre.countryCode()).map(WorldShapes.Country::name).orElse(centre.countryCode());
                    items.add(new Item(centre.id(), centre.city() + " · " + centre.exchange() + " · " + country + " · "
                            + WorldText.session(centre, now)));
                }
                return items;
            }

            @Override public Optional<Spot> show(String id) {
                for (MarketCentre centre : centres) {
                    if (!centre.id().equalsIgnoreCase(id)) continue;
                    if (!held) before = selectedKey;
                    held = true;
                    select(shapes.byKey(centre.countryCode()).map(WorldShapes.Country::key).orElse(null));
                    flyTo(centre.location().latitude(), centre.location().longitude());
                    return Optional.of(new Spot(card, card::getLayoutBounds));
                }
                return Optional.empty();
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
        paintSurface();
        refresh();
    }

    /** Bring everything that depends on the time up to date. */
    public void refresh() {
        if (closed) return;
        Instant now = clock.get();
        clockLine.setText(WorldText.clock(now, ZoneId.systemDefault()));
        for (MarketRegion region : MarketRegion.values()) {
            Button button = regionButtons.get(region);
            button.setText(WorldText.region(region, centres, now));
            boolean live = WorldText.openIn(region, centres, now) > 0;
            button.getStyleClass().remove("live");
            if (live) button.getStyleClass().add("live");
        }
        if (threeD) {
            GeoPoint zenith = SunPosition.subsolar(now);
            double[] direction = GlobeGeometry.direction(zenith.latitude(), zenith.longitude());
            sun.setTranslateX(direction[0] * RADIUS * 40);
            sun.setTranslateY(direction[1] * RADIUS * 40);
            sun.setTranslateZ(direction[2] * RADIUS * 40);
            for (MarketCentre centre : centres) {
                MarketCentre.Phase phase = centre.sessionAt(now).phase();
                Sphere marker = markers.get(centre.id());
                ((PhongMaterial) marker.getMaterial()).setDiffuseColor(color(phase));
                Label label = labels.get(centre.id());
                label.getStyleClass().removeAll("open", "break", "closed");
                label.getStyleClass().add(switch (phase) {
                    case OPEN -> "open";
                    case BREAK -> "break";
                    case CLOSED -> "closed";
                });
            }
        }
        fillCard(now);
        updatePulse();
        requestLayout();
    }

    /** The rings beat only while the globe is on screen and a trading place is open. */
    private void updatePulse() {
        boolean wanted = threeD && !closed && getScene() != null
                && centres.stream().anyMatch(centre -> centre.sessionAt(clock.get()).open());
        if (wanted) {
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

    private void fillCard(Instant now) {
        Optional<WorldShapes.Country> country = shapes.byKey(selectedKey);
        card.setVisible(country.isPresent());
        card.setManaged(country.isPresent());
        card.getChildren().clear();
        if (country.isEmpty()) return;
        Label title = new Label(country.get().name());
        title.getStyleClass().add("globe-card-title");
        title.setWrapText(true);
        card.getChildren().add(title);
        List<MarketCentre> here = centres.stream()
                .filter(centre -> centre.countryCode().equals(country.get().code())).toList();
        if (here.isEmpty()) {
            Label none = new Label("Kein Handelsplatz hinterlegt.");
            none.getStyleClass().add("globe-card-note");
            card.getChildren().add(none);
        }
        for (MarketCentre centre : here) {
            MarketCentre.Phase phase = centre.sessionAt(now).phase();
            Circle dot = new Circle(4, color(phase));
            Label name = new Label(centre.city() + " · " + centre.exchange(), dot);
            name.getStyleClass().add("globe-card-place");
            name.setGraphicTextGap(7);
            Label session = new Label(WorldText.session(centre, now));
            session.getStyleClass().add("globe-card-session");
            session.setWrapText(true);
            Label local = new Label(WorldText.localTime(centre, now));
            local.getStyleClass().add("globe-card-note");
            local.setWrapText(true);
            VBox place = new VBox(1, name, session, local);
            place.getStyleClass().add("globe-card-row");
            card.getChildren().add(place);
        }
        for (CardSection section : facts.apply(country.get().code())) {
            Label heading = new Label(section.heading());
            heading.getStyleClass().add("globe-card-heading");
            card.getChildren().add(heading);
            for (CardRow line : section.rows()) {
                Label text = new Label(line.text());
                text.getStyleClass().add("globe-card-headline");
                text.setWrapText(true);
                VBox row = new VBox(1, text);
                if (!line.note().isEmpty()) {
                    Label note = new Label(line.note());
                    note.getStyleClass().add("globe-card-note");
                    note.setWrapText(true);
                    row.getChildren().add(note);
                }
                row.getStyleClass().add("globe-card-row");
                card.getChildren().add(row);
            }
        }
        fillHeadlines(country.get(), now);
    }

    /** The newest headlines about the country, as many as fit beside the globe. */
    private void fillHeadlines(WorldShapes.Country country, Instant now) {
        List<NewsHeadline> headlines = news.of(country.code());
        Label heading = new Label(headlines.isEmpty() ? "Keine Meldungen zu diesem Land."
                : headlines.size() == 1 ? "1 Meldung" : headlines.size() + " Meldungen");
        heading.getStyleClass().add(headlines.isEmpty() ? "globe-card-note" : "globe-card-heading");
        card.getChildren().add(heading);
        for (NewsHeadline headline : headlines.subList(0, Math.min(CARD_HEADLINES, headlines.size()))) {
            Label title = new Label(headline.headline());
            title.getStyleClass().add("globe-card-headline");
            title.setWrapText(true);
            String time = WorldText.headlineTime(headline.time(), now, ZoneId.systemDefault());
            Label origin = new Label(time.isEmpty() ? headline.source()
                    : headline.source().isEmpty() ? time : time + " · " + headline.source());
            origin.getStyleClass().add("globe-card-note");
            VBox row = new VBox(1, title, origin);
            row.getStyleClass().add("globe-card-row");
            card.getChildren().add(row);
        }
        if (headlines.size() > CARD_HEADLINES) {
            Label more = new Label("und " + (headlines.size() - CARD_HEADLINES) + " weitere");
            more.getStyleClass().add("globe-card-note");
            card.getChildren().add(more);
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

        Instant now = clock.get();
        List<MarketCentre> order = new ArrayList<>(centres);
        order.sort(Comparator.<MarketCentre>comparingInt(centre -> centre.sessionAt(now).open() ? 0 : 1)
                .thenComparingInt(centre -> {
                    int rank = LABEL_ORDER.indexOf(centre.id());
                    return rank < 0 ? LABEL_ORDER.size() : rank;
                }));
        List<double[]> taken = new ArrayList<>();
        for (Node panel : List.of(status, card)) {
            if (!panel.isVisible()) continue;
            Bounds bounds = panel.getBoundsInParent();
            taken.add(new double[] {bounds.getMinX(), bounds.getMinY(), bounds.getWidth(), bounds.getHeight()});
        }
        for (MarketCentre centre : order) {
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
            ring.setUserData(centre.sessionAt(now).open() ? MARKER_RADIUS * scale / (point.getZ() + distance) : null);
            if (ring.getUserData() == null) ring.setVisible(false);
            // refresh() has just changed the label's style class (open places are bold); without this the
            // width is still the one of the old style and the name is cut off with dots.
            label.applyCss();
            double labelWidth = label.prefWidth(-1);
            double labelHeight = label.prefHeight(-1);
            double[] place = GlobeGeometry.labelPlace(x, y, labelWidth, labelHeight, width, height, taken);
            label.setVisible(place != null);
            if (place == null) continue;
            taken.add(place);
            label.resizeRelocate(place[0], place[1], labelWidth, labelHeight);
        }
        for (Label badge : badges.values()) {
            double[] anchor = (double[]) badge.getUserData();
            double[] direction = GlobeGeometry.direction(anchor[0], anchor[1]);
            Point3D point = globe.localToScene(direction[0] * RADIUS, direction[1] * RADIUS, direction[2] * RADIUS);
            double x = width / 2 + point.getX() / (point.getZ() + distance) * scale;
            double y = height / 2 + point.getY() / (point.getZ() + distance) * scale;
            boolean facing = -distance * point.getZ() - RADIUS * RADIUS > 0.04 * RADIUS * RADIUS;
            // A count under a panel would be read as part of the panel.
            boolean covered = false;
            for (Node panel : List.of(status, card)) {
                covered |= panel.isVisible() && panel.getBoundsInParent().contains(x, y);
            }
            badge.setVisible(facing && !covered);
            if (!badge.isVisible()) continue;
            badge.applyCss();
            double badgeWidth = badge.prefWidth(-1);
            double badgeHeight = badge.prefHeight(-1);
            badge.resizeRelocate(x - badgeWidth / 2, y - badgeHeight / 2, badgeWidth, badgeHeight);
        }
    }

    // ── Map texture ─────────────────────────────────────────────

    private void paintSurface() {
        int generation = ++paintGeneration;
        String key = selectedKey;
        WorldNews shown = news;
        int most = shown.most();
        Function<String, java.awt.Color> mode = colours;
        worker.execute(() -> {
            BufferedImage image = WorldTexture.surface(shapes, SURFACE_WIDTH, palette,
                    country -> mode != null ? mode.apply(country.code())
                            : WorldTexture.heated(palette, WorldText.heat(shown.count(country.code()), most)), key);
            int[] pixels = WorldTexture.pixels(image);
            Platform.runLater(() -> {
                // A newer selection is already being painted; this one would only flicker.
                if (closed || generation != paintGeneration) return;
                Image map = image(pixels, image.getWidth(), image.getHeight());
                if (threeD) {
                    surface.setDiffuseColor(Color.WHITE);
                    surface.setDiffuseMap(map);
                } else {
                    flat.setImage(map);
                }
            });
        });
    }

    private void paintGlow() {
        if (!threeD) return;
        Function<String, java.awt.Color> mode = colours;
        int generation = ++glowGeneration;
        worker.execute(() -> {
            BufferedImage image = WorldTexture.glow(shapes, GLOW_WIDTH, palette,
                    mode == null ? null : country -> mode.apply(country.code()));
            int[] pixels = WorldTexture.pixels(image);
            Platform.runLater(() -> {
                if (!closed && generation == glowGeneration) surface.setSelfIlluminationMap(image(pixels, image.getWidth(), image.getHeight()));
            });
        });
    }

    private static Image image(int[] pixels, int width, int height) {
        WritableImage image = new WritableImage(width, height);
        image.getPixelWriter().setPixels(0, 0, width, height, PixelFormat.getIntArgbPreInstance(), pixels, 0, width);
        return image;
    }

    private static Color color(MarketCentre.Phase phase) {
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
        if (flight != null) flight.stop();
    }
}
