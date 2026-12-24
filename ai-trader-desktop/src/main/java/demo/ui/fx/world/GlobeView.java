package demo.ui.fx.world;

import com.aresstack.aitrader.application.world.WorldNews;
import com.aresstack.aitrader.application.world.WorldSectors;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.world.GeoPoint;
import com.aresstack.aitrader.domain.world.MarketCentre;
import com.aresstack.aitrader.domain.world.MarketRegion;
import com.aresstack.aitrader.domain.world.SunPosition;
import javafx.animation.Animation;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.ScaleTransition;
import javafx.animation.Timeline;
import javafx.application.ConditionalFeature;
import javafx.application.Platform;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Point3D;
import javafx.geometry.Pos;
import javafx.scene.AmbientLight;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.PerspectiveCamera;
import javafx.scene.PointLight;
import javafx.scene.SceneAntialiasing;
import javafx.scene.SubScene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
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
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executor;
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

    private final WorldShapes shapes;
    private final List<MarketCentre> centres;
    private final Supplier<Instant> clock;
    private final Executor worker;
    private final WorldTexture.Palette palette = WorldTexture.Palette.dark();
    private final boolean threeD = Platform.isSupported(ConditionalFeature.SCENE3D);

    /** The layer that colours a country by how much is reported about it. */
    static final String LAYER_NEWS = "Meldungen";
    /** The layer that gives every country the colour of its strongest sector. */
    static final String LAYER_SECTORS = "Branchen";
    /** Sectors named in the legend and on a country's card; more would not fit beside the globe. */
    private static final int LEGEND_SECTORS = 12;
    private static final int CARD_SECTORS = 3;
    /** Headlines listed on the card of a country; the rest is counted. */
    private static final int CARD_HEADLINES = 5;

    private final Rotate spin = new Rotate(0, Rotate.Y_AXIS);
    private final Rotate tilt = new Rotate(0, Rotate.X_AXIS);
    private final Group globe = new Group();
    private final PerspectiveCamera camera = new PerspectiveCamera(true);
    private final PhongMaterial surface = new PhongMaterial();
    private final PointLight sun = new PointLight(Color.WHITE);
    private final Map<String, Sphere> markers = new LinkedHashMap<>();
    private final Map<String, ScaleTransition> pulses = new LinkedHashMap<>();
    private final Map<String, Label> labels = new LinkedHashMap<>();
    private final Map<MarketRegion, Button> regionButtons = new EnumMap<>(MarketRegion.class);
    private final Circle halo = new Circle();
    private final Pane labelLayer = new Pane();
    private final Label hover = new Label();
    private final Label clockLine = new Label();
    private final Label newsLine = new Label();
    /** Which layer colours the countries: the news, the strongest sector of each country, or one sector alone. */
    private final ComboBox<String> layerChoice = new ComboBox<>();
    private final VBox legend = new VBox(2);
    private final VBox card = new VBox(6);
    private final ImageView flat = new ImageView();
    private final Timeline ticker;

    private MeshView earth;
    private Timeline flight;
    private String selectedKey;
    private WorldNews news = WorldNews.none();
    private WorldSectors sectors = WorldSectors.none();
    private String layer = LAYER_NEWS;
    private int paintGeneration;
    private boolean closed;
    private double anchorX;
    private double anchorY;
    private double anchorSpin;
    private double anchorTilt;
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

        labelLayer.setMouseTransparent(true);
        hover.getStyleClass().add("globe-hover");
        hover.setVisible(false);
        hover.setManaged(false);
        if (threeD) {
            // A thin rim of light around the globe, drawn flat behind the scene.
            halo.setFill(new RadialGradient(0, 0, 0.5, 0.5, 0.5, true, CycleMethod.NO_CYCLE,
                    new Stop(0, Color.TRANSPARENT), new Stop(0.86, Color.TRANSPARENT),
                    new Stop(0.92, Color.web("#58b8e0", 0.28)), new Stop(1, Color.TRANSPARENT)));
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
        Node status = buildStatus();
        buildCard();
        Label hint = new Label(threeD ? "Ziehen dreht · Mausrad zoomt · Klick wählt Land oder Handelsplatz"
                : "3D steht auf diesem Rechner nicht zur Verfügung; die Karte wird flach gezeigt.");
        hint.getStyleClass().add("globe-hint");
        hint.setMouseTransparent(true);
        StackPane.setAlignment(status, Pos.TOP_LEFT);
        StackPane.setAlignment(card, Pos.TOP_RIGHT);
        StackPane.setAlignment(hint, Pos.BOTTOM_LEFT);
        StackPane.setMargin(status, new Insets(14));
        StackPane.setMargin(card, new Insets(14));
        StackPane.setMargin(hint, new Insets(10, 14, 10, 14));
        getChildren().addAll(labelLayer, status, card, hint);

        widthProperty().addListener(observable -> layoutOverlay());
        heightProperty().addListener(observable -> layoutOverlay());
        spin.angleProperty().addListener(observable -> layoutOverlay());
        tilt.angleProperty().addListener(observable -> layoutOverlay());
        camera.translateZProperty().addListener(observable -> layoutOverlay());

        // The user's own part of the world faces the camera at the start.
        GeoPoint home = home();
        spin.setAngle(home.longitude());
        tilt.setAngle(home.latitude());
        paintGlow();
        paintSurface();
        ticker = new Timeline(new KeyFrame(Duration.seconds(15), event -> refresh()));
        ticker.setCycleCount(Animation.INDEFINITE);
        ticker.play();
        refresh();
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
            Sphere marker = new Sphere(1.25);
            double[] direction = GlobeGeometry.direction(centre.location().latitude(), centre.location().longitude());
            marker.setTranslateX(direction[0] * (RADIUS + 0.7));
            marker.setTranslateY(direction[1] * (RADIUS + 0.7));
            marker.setTranslateZ(direction[2] * (RADIUS + 0.7));
            marker.setMaterial(new PhongMaterial(CLOSED));
            marker.setUserData(centre);
            markers.put(centre.id(), marker);
            globe.getChildren().add(marker);
            ScaleTransition pulse = new ScaleTransition(Duration.millis(1100), marker);
            pulse.setFromX(1);
            pulse.setFromY(1);
            pulse.setFromZ(1);
            pulse.setToX(1.7);
            pulse.setToY(1.7);
            pulse.setToZ(1.7);
            pulse.setAutoReverse(true);
            pulse.setCycleCount(Animation.INDEFINITE);
            pulses.put(centre.id(), pulse);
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
        if (flight != null) flight.stop();
        anchorX = event.getX();
        anchorY = event.getY();
        anchorSpin = spin.getAngle();
        anchorTilt = tilt.getAngle();
        dragging = false;
    }

    private void dragged(MouseEvent event) {
        if (event.getButton() != MouseButton.PRIMARY) return;
        double dx = event.getX() - anchorX;
        double dy = event.getY() - anchorY;
        if (!dragging && Math.abs(dx) + Math.abs(dy) < 4) return;
        dragging = true;
        hover.setVisible(false);
        // As many degrees per pixel as the surface under the pointer covers, so the land follows the hand at every zoom.
        double scale = getHeight() / 2 / Math.tan(Math.toRadians(FIELD_OF_VIEW) / 2);
        double degreesPerPixel = Math.toDegrees((distance() - RADIUS) / (RADIUS * Math.max(1, scale)));
        spin.setAngle(anchorSpin - dx * degreesPerPixel);
        tilt.setAngle(clamp(anchorTilt + dy * degreesPerPixel, -85, 85));
    }

    private void released(MouseEvent event) {
        if (event.getButton() != MouseButton.PRIMARY || dragging) {
            dragging = false;
            return;
        }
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
        hover.relocate(Math.min(event.getX() + 14, Math.max(0, getWidth() - hover.getWidth() - 4)), event.getY() + 14);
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
        layerChoice.getItems().setAll(LAYER_NEWS);
        layerChoice.setValue(LAYER_NEWS);
        layerChoice.getStyleClass().add("globe-layer");
        layerChoice.setFocusTraversable(false);
        layerChoice.setMaxWidth(Double.MAX_VALUE);
        layerChoice.setOnAction(event -> {
            String chosen = layerChoice.getValue();
            // Filling the list again also arrives here; only a different choice is a change.
            if (chosen == null || chosen.equals(layer)) return;
            layer = chosen;
            fillLegend();
            paintSurface();
        });
        legend.getStyleClass().add("globe-legend");
        legend.setVisible(false);
        legend.setManaged(false);
        box.getChildren().addAll(layerChoice, legend);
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
        newsLine.setText(WorldText.news(news));
        paintSurface();
        fillCard(clock.get());
    }

    /**
     * Lay the sectors over the world as layers to choose from: every country in the colour of its strongest
     * sector, or one sector alone and how strongly each country takes part in it. The card of the chosen country
     * names its strongest sectors.
     */
    public void showSectors(WorldSectors value) {
        sectors = value == null ? WorldSectors.none() : value;
        List<String> layers = new ArrayList<>();
        layers.add(LAYER_NEWS);
        if (!sectors.isEmpty()) {
            layers.add(LAYER_SECTORS);
            layers.addAll(sectors.sectors());
        }
        // A sector that is gone from the data cannot stay chosen.
        if (!layers.contains(layer)) layer = LAYER_NEWS;
        layerChoice.getItems().setAll(layers);
        layerChoice.setValue(layer);
        fillLegend();
        paintSurface();
        fillCard(clock.get());
    }

    /** Says what the colours of the chosen layer mean. */
    private void fillLegend() {
        legend.getChildren().clear();
        List<String> order = sectors.sectors();
        if (LAYER_SECTORS.equals(layer)) {
            // Only sectors that are the strongest somewhere have a colour on this map.
            java.util.Set<String> strongest = new java.util.HashSet<>();
            for (String code : sectors.byCountry().keySet()) {
                sectors.strongest(code).ifPresent(part -> strongest.add(part.sector()));
            }
            int named = 0;
            for (String sector : order) {
                if (!strongest.contains(sector)) continue;
                if (named++ == LEGEND_SECTORS) {
                    Label more = new Label("und " + (strongest.size() - LEGEND_SECTORS) + " weitere");
                    more.getStyleClass().add("globe-card-note");
                    legend.getChildren().add(more);
                    break;
                }
                legend.getChildren().add(sectorLabel(sector, order));
            }
        } else if (!LAYER_NEWS.equals(layer)) {
            Label note = new Label(WorldText.layerNote(layer, sectors), new Circle(4, fx(WorldTexture.sector(order.indexOf(layer)))));
            note.getStyleClass().add("globe-card-note");
            note.setGraphicTextGap(7);
            note.setWrapText(true);
            legend.getChildren().add(note);
        }
        legend.setVisible(!legend.getChildren().isEmpty());
        legend.setManaged(!legend.getChildren().isEmpty());
    }

    /** A sector's name beside a dot in its colour. */
    private static Label sectorLabel(String text, String sector, List<String> order) {
        Label label = new Label(text, new Circle(4, fx(WorldTexture.sector(order.indexOf(sector)))));
        label.getStyleClass().add("globe-legend-entry");
        label.setGraphicTextGap(7);
        return label;
    }

    private static Label sectorLabel(String sector, List<String> order) {
        return sectorLabel(sector, sector, order);
    }

    /** The map's colours are painted with AWT; the legend's dots are JavaFX. */
    private static Color fx(java.awt.Color colour) {
        return colour == null ? Color.TRANSPARENT : Color.rgb(colour.getRed(), colour.getGreen(), colour.getBlue());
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
                ScaleTransition pulse = pulses.get(centre.id());
                if (phase == MarketCentre.Phase.OPEN) {
                    pulse.play();
                } else {
                    pulse.stop();
                    marker.setScaleX(1);
                    marker.setScaleY(1);
                    marker.setScaleZ(1);
                }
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
        layoutOverlay();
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
        fillSectors(country.get());
        fillHeadlines(country.get(), now);
    }

    /** The strongest sectors of the country among the companies of the collected indexes. */
    private void fillSectors(WorldShapes.Country country) {
        List<WorldSectors.Part> parts = sectors.of(country.code());
        if (parts.isEmpty()) return;
        Label heading = new Label("Branchen");
        heading.getStyleClass().add("globe-card-heading");
        card.getChildren().add(heading);
        List<String> order = sectors.sectors();
        for (WorldSectors.Part part : parts.subList(0, Math.min(CARD_SECTORS, parts.size()))) {
            Label row = sectorLabel(WorldText.sector(part), part.sector(), order);
            row.setWrapText(true);
            card.getChildren().add(row);
        }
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

    /** Place the halo and the labels of the trading places that face the camera, as many as fit. */
    private void layoutOverlay() {
        if (!threeD || closed) return;
        double width = getWidth();
        double height = getHeight();
        if (width <= 0 || height <= 0) return;
        double distance = distance();
        double scale = height / 2 / Math.tan(Math.toRadians(FIELD_OF_VIEW) / 2);
        double rim = scale * RADIUS / Math.sqrt(distance * distance - RADIUS * RADIUS);
        halo.setCenterX(width / 2);
        halo.setCenterY(height / 2);
        halo.setRadius(rim * 1.09);

        Instant now = clock.get();
        List<MarketCentre> order = new ArrayList<>(centres);
        order.sort(Comparator.<MarketCentre>comparingInt(centre -> centre.sessionAt(now).open() ? 0 : 1)
                .thenComparingInt(centre -> {
                    int rank = LABEL_ORDER.indexOf(centre.id());
                    return rank < 0 ? LABEL_ORDER.size() : rank;
                }));
        List<Bounds> taken = new ArrayList<>();
        for (MarketCentre centre : order) {
            Label label = labels.get(centre.id());
            // Position in the scene's own space; the perspective is applied here.
            Point3D point = markers.get(centre.id()).localToScene(Point3D.ZERO);
            double facing = -distance * point.getZ() - RADIUS * RADIUS;
            if (facing <= 0.04 * RADIUS * RADIUS) {
                label.setVisible(false);
                continue;
            }
            double x = width / 2 + point.getX() / (point.getZ() + distance) * scale;
            double y = height / 2 + point.getY() / (point.getZ() + distance) * scale;
            // refresh() has just changed the label's style class (open places are bold); without this the
            // width is still the one of the old style and the name is cut off with dots.
            label.applyCss();
            double labelWidth = label.prefWidth(-1);
            double labelHeight = label.prefHeight(-1);
            Bounds bounds = new BoundingBox(x + 8, y - labelHeight - 2, labelWidth, labelHeight);
            boolean free = bounds.getMaxX() < width && bounds.getMinY() > 0
                    && taken.stream().noneMatch(other -> other.intersects(bounds));
            label.setVisible(free);
            if (!free) continue;
            taken.add(bounds);
            label.resizeRelocate(bounds.getMinX(), bounds.getMinY(), labelWidth, labelHeight);
        }
    }

    // ── Map texture ─────────────────────────────────────────────

    private void paintSurface() {
        int generation = ++paintGeneration;
        String key = selectedKey;
        WorldNews shown = news;
        int most = shown.most();
        String shownLayer = layer;
        WorldSectors layers = sectors;
        List<String> order = layers.sectors();
        java.util.function.Function<WorldShapes.Country, java.awt.Color> fill;
        if (LAYER_SECTORS.equals(shownLayer)) {
            fill = country -> layers.strongest(country.code())
                    .map(part -> WorldTexture.sector(order.indexOf(part.sector()))).orElse(null);
        } else if (!LAYER_NEWS.equals(shownLayer)) {
            java.awt.Color colour = WorldTexture.sector(order.indexOf(shownLayer));
            // The square root keeps a country with two companies visible beside one with two hundred.
            fill = country -> WorldTexture.tinted(palette, colour, Math.sqrt(layers.strength(country.code(), shownLayer)));
        } else {
            fill = country -> WorldTexture.heated(palette, WorldText.heat(shown.count(country.code()), most));
        }
        worker.execute(() -> {
            BufferedImage image = WorldTexture.surface(shapes, SURFACE_WIDTH, palette, fill, key);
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
        worker.execute(() -> {
            BufferedImage image = WorldTexture.glow(shapes, GLOW_WIDTH, palette);
            int[] pixels = WorldTexture.pixels(image);
            Platform.runLater(() -> {
                if (!closed) surface.setSelfIlluminationMap(image(pixels, image.getWidth(), image.getHeight()));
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
        if (flight != null) flight.stop();
        pulses.values().forEach(Animation::stop);
    }
}
