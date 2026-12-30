package demo.ui.fx.setup.access;

import com.aresstack.aitrader.application.port.Subscription;
import demo.ui.fx.setup.access.Access.Step;
import demo.ui.fx.setup.access.AccessState.Kind;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.stage.Window;

import java.util.Optional;

/**
 * One sentence in a window that cannot do its work without an access, and the one click that helps: to log in, to
 * ask KeePass again, or the line of the settings in which the key is entered. It is gone as soon as the access
 * works, and stays away while nothing is known yet.
 *
 * <pre>{@code
 * setTop(new VBox(toolbar, AccessHint.of("sec-filings", "Insidergeschäfte nennt die SEC nur mit deinem Namen.").then(this::refresh)));
 * }</pre>
 */
public final class AccessHint extends HBox {
    private final Accesses accesses;
    private final Access access;
    private final String sentence;
    private final Label text = new Label();
    private final Hyperlink way = new Hyperlink();
    private Runnable then = () -> { };
    /** The access was seen missing, so its coming is news. */
    private boolean lacked;

    /**
     * The hint in the running program. In a program without accesses, e.g. in the test of a single window, it says nothing.
     *
     * @param id       the access, see {@link Access#id()}
     * @param sentence what does not work without it; empty where the window says so already
     */
    public static AccessHint of(String id, String sentence) {
        return new AccessHint(Accesses.running().orElse(null), id, sentence);
    }

    AccessHint(Accesses accesses, String id, String sentence) {
        this.accesses = accesses;
        this.access = accesses == null ? null : accesses.find(id).orElse(null);
        this.sentence = sentence;
        setId("access-hint-" + id);
        getStyleClass().add("access-hint");
        getStylesheets().add(AccessHint.class.getResource("/demo/ui/fx/setup.css").toExternalForm());
        setAlignment(Pos.CENTER_LEFT);
        setMinWidth(0);
        text.setWrapText(true);
        text.setMinWidth(0);
        text.setMinHeight(Region.USE_PREF_SIZE);
        text.managedProperty().bind(text.textProperty().isNotEmpty());
        text.visibleProperty().bind(text.managedProperty());
        way.setMinWidth(Region.USE_PREF_SIZE);
        way.managedProperty().bind(way.visibleProperty());
        way.setOnAction(event -> go());
        getChildren().addAll(text, way);
        managedProperty().bind(visibleProperty());
        setVisible(false);
        if (access != null) follow(this, access, this::update);
    }

    /** What to do once the access is there, e.g. to load what was missing; runs on the UI thread. */
    public AccessHint then(Runnable there) {
        then = there;
        return this;
    }

    /**
     * Whether the window has to do without the access right now. The hint knows it from then on, also in a window or a list
     * that is not open yet.
     */
    public boolean lacking() {
        if (access == null) return false;
        AccessState now = access.state();
        if (now.kind() == Kind.CHECKING) return isVisible();
        if (now.waitsForTheUser()) update();
        return now.waitsForTheUser();
    }

    /**
     * Runs on the UI thread once the node is in a window, and after every change of the access while that window is open.
     * A closed window and a list that is folded up keep what is in them: they are neither told nor held any more, and catch
     * up when they open again.
     */
    public static void follow(Node node, Access access, Runnable changed) {
        ObservableValue<Boolean> open = node.sceneProperty().flatMap(Scene::windowProperty).flatMap(Window::showingProperty).orElse(false);
        Subscription[] watched = new Subscription[1];
        AccessState[] told = new AccessState[1];
        Runnable tell = () -> {
            told[0] = access.state();
            changed.run();
        };
        InvalidationListener turned = observable -> {
            if (open.getValue() && watched[0] == null) {
                watched[0] = access.observe(() -> Platform.runLater(tell));
                if (!access.state().equals(told[0])) tell.run();
            } else if (!open.getValue() && watched[0] != null) {
                watched[0].close();
                watched[0] = null;
                told[0] = null;
            }
        };
        // Told before the window opens, it opens as large as it has to be.
        InvalidationListener placed = observable -> {
            if (node.getScene() != null && !open.getValue()) tell.run();
        };
        open.addListener(turned);
        node.sceneProperty().addListener(placed);
        turned.invalidated(null);
        placed.invalidated(null);
    }

    private void update() {
        AccessState now = access.state();
        if (now.kind() == Kind.UNTRIED) accesses.worker().execute(access::look);
        if (now.kind() == Kind.CHECKING) {
            // Asked by the program itself, it has nothing to say yet; after a click it says what is going on.
            if (isVisible()) tell(now.text(), "");
        } else if (now.waitsForTheUser()) {
            lacked = true;
            tell(sentence(now), way(now));
            setVisible(true);
        } else {
            setVisible(false);
            if (!now.works() || !lacked) return;
            lacked = false;
            then.run();
        }
    }

    private void tell(String said, String click) {
        text.setText(said);
        way.setText(click);
        way.setVisible(!click.isEmpty());
    }

    private String sentence(AccessState now) {
        return switch (now.kind()) {
            case CLOSED -> "KeePass ist zu, darum fehlt der Schlüssel für " + access.offer().name() + ".";
            case REFUSED -> now.reason().isEmpty() ? access.offer().name() + " lehnt den Schlüssel ab." : now.reason();
            // After a login that did not come about it is more useful to read why.
            case SIGNED_OUT -> now.reason().isEmpty() ? sentence : now.reason();
            default -> sentence;
        };
    }

    private String way(AccessState now) {
        return switch (now.kind()) {
            case CLOSED -> "Erneut prüfen";
            case OFF -> "Einschalten";
            default -> access.step().map(Step::name).orElse("Einrichten");
        };
    }

    private void go() {
        way.setVisited(false);
        Kind kind = access.state().kind();
        Optional<Step> step = access.step();
        if (kind == Kind.CLOSED) {
            work(() -> {
                accesses.keePass().check();
                access.look();
            });
        } else if (kind == Kind.OFF) {
            work(() -> access.use(true));
        } else if (step.isPresent()) {
            work(() -> access.take(step.get()));
        } else {
            accesses.open(getScene().getWindow(), access.id());
        }
    }

    private void work(Runnable doing) {
        accesses.worker().execute(() -> {
            try {
                doing.run();
            } catch (RuntimeException failure) {
                Platform.runLater(() -> text.setText(failure.getMessage() == null ? "Das hat nicht geklappt." : failure.getMessage()));
            }
        });
    }
}
