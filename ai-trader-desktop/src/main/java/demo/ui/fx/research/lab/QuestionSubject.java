package demo.ui.fx.research.lab;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Isin;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.search.InstrumentFinder;
import demo.ui.fx.ui.InstrumentCard;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.event.EventHandler;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Popup;

import java.util.Optional;

/**
 * What the ready questions are about: the share the user looks at, behind a warrant the one it follows, until they name
 * another one here. Whatever they did last counts. The name is the link to the search, as in the title of every window: a
 * click turns it into the field in its place, and turning to something else brings the name back.
 */
final class QuestionSubject extends StackPane implements AutoCloseable {
    private static final double HITS_WIDTH = 360;

    private final FxWorkspace workspace;
    private final MarketOverview overview;
    private final ProductLinks links;
    private final Runnable changed;
    private final Label name = new Label();
    private final TextField field = new TextField();
    private final InstrumentFinder finder;
    private final Subscription elsewhere, news;
    /** What the user looks at in the other windows, and what they named last, here or there. */
    private Instrument focus, named;
    private boolean closed;
    /** The scene watched for the user turning to something else while they search. */
    private Scene watched;
    private final EventHandler<MouseEvent> releasedElsewhere = event -> {
        if (!within(event.getTarget())) Platform.runLater(this::leave);
    };
    private final ChangeListener<Node> focusElsewhere = (observable, before, owner) -> {
        if (!within(owner)) leave();
    };

    /** @param changed runs whenever the questions are about something else, or more is known about it */
    QuestionSubject(DesktopContext context, FxWorkspace workspace, Runnable changed) {
        this.workspace = workspace;
        this.changed = changed;
        overview = context.overview();
        links = context.research().findOr(ProductLinks.class, ProductLinks.none());
        setAlignment(Pos.CENTER_LEFT);
        setMaxWidth(Region.USE_PREF_SIZE);
        name.setId("lab-subject");
        name.getStyleClass().add("lab-subject");
        name.setMinWidth(0);
        name.setFocusTraversable(true);
        name.setAccessibleRole(AccessibleRole.HYPERLINK);
        name.addEventHandler(MouseEvent.MOUSE_CLICKED, event -> {
            if (event.getButton() == MouseButton.PRIMARY && event.isStillSincePress()) search();
        });
        name.addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() != KeyCode.ENTER && event.getCode() != KeyCode.SPACE) return;
            search();
            event.consume();
        });
        InstrumentCard.install(name, () -> value().orElse(named), links);
        field.setId("lab-subject-search");
        field.setPromptText("Name, WKN, ISIN");
        field.setAccessibleText("Worum es geht");
        field.setPrefColumnCount(18);
        finder = new InstrumentFinder(field, overview, context.worker(), this::place, (instrument, shift, alt) -> choose(instrument));
        finder.setOnCancelled(this::leave);
        sceneProperty().addListener((observable, before, scene) -> leave());
        getChildren().add(field);
        elsewhere = workspace.onEvent(event -> follow());
        news = links.onChange(link -> Platform.runLater(() -> learned(link)));
        follow();
    }

    // ── What it is ─────────────────────────────────────────────

    /** What the questions are about; empty while nothing is chosen or nobody knows what the product follows. */
    Optional<Instrument> value() {
        return named == null ? Optional.empty() : Optional.of(links.find(named)).filter(link -> !link.product() || link.known()).map(ProductLink::subject);
    }

    /** Why there is no {@link #value}, in a sentence for the user; empty when there is one. */
    String why() {
        if (value().isPresent()) return "";
        if (named == null) return "Dafür muss erst ein Wertpapier gewählt sein.";
        return links.find(named).state() == ProductLink.State.SEARCHING ? "Der Basiswert wird noch gesucht." : "Der Basiswert ist nicht bekannt.";
    }

    /** The warrant, knock-out or certificate the user looks at; empty for a share. */
    Optional<Instrument> product() {
        return Optional.ofNullable(named).filter(one -> links.find(one).product());
    }

    /** What a script finds it by: its ISIN, or its name when it has none, as a currency. */
    static String key(Instrument value) {
        return Isin.valid(value.isin()) ? value.isin() : value.name();
    }

    /** What a script finds a product by; its name says little and fits several. */
    static String productKey(Instrument product) {
        return Isin.valid(product.isin()) || product.wkn().isBlank() ? key(product) : product.wkn();
    }

    /** The name people know it by. */
    String name(Instrument value) {
        return overview.commonName(value);
    }

    /** A product by its share and its number, e.g. "SAP · SY5ABC": of the many on one share only the number tells them apart. */
    String productName(Instrument product) {
        String number = product.wkn().isBlank() ? product.isin() : product.wkn();
        return value().filter(share -> !number.isBlank()).map(share -> name(share) + " · " + number).orElseGet(() -> name(product));
    }

    /** Takes what the user names, here or by dropping it onto the page. */
    void choose(Instrument instrument) {
        named = instrument;
        links.focus(instrument);
        write();
        leave();
        changed.run();
    }

    void choose(InstrumentTransfer dropped) {
        String id = dropped.instrumentId();
        choose(dropped.resolved() ? dropped.instrument() : ProductLinks.instrument(new InstrumentRef(id, "", Isin.valid(id) ? id : "", dropped.label())));
    }

    /** Turning to another security in any window counts like naming it here; another venue or interval does not. */
    private void follow() {
        Instrument now = workspace.focusSelection().map(Selection::instrument).orElse(null);
        if (closed || now == null || focus != null && focus.sameAs(now)) return;
        focus = now;
        choose(now);
    }

    private void learned(ProductLink link) {
        if (closed || named == null || !InstrumentRef.of(link.instrument()).sameInstrument(InstrumentRef.of(named))) return;
        write();
        changed.run();
    }

    private void write() {
        String text = product().map(this::productName).orElseGet(() -> name(named));
        name.setText(text);
        name.setAccessibleText(text + ", anderes Wertpapier wählen");
        if (watched == null) getChildren().setAll(name);
    }

    // ── The search in its place ────────────────────────────────

    /** Turns the name into the field, ready to type in. */
    private void search() {
        if (watched == null && getScene() != null) {
            getChildren().setAll(field);
            watched = getScene();
            watched.addEventFilter(MouseEvent.MOUSE_RELEASED, releasedElsewhere);
            watched.focusOwnerProperty().addListener(focusElsewhere);
        }
        field.requestFocus();
    }

    /** Shows the name again; without a choice the questions stay about what they were about. */
    private void leave() {
        finder.hide();
        if (watched == null) return;
        boolean here = within(watched.getFocusOwner());
        watched.removeEventFilter(MouseEvent.MOUSE_RELEASED, releasedElsewhere);
        watched.focusOwnerProperty().removeListener(focusElsewhere);
        watched = null;
        field.clear();
        if (named == null) return;
        getChildren().setAll(name);
        // Else the focus would go to whatever comes next in the window.
        if (here) name.requestFocus();
    }

    private boolean within(Object target) {
        Node node = target instanceof Node inside ? inside : null;
        while (node != null && node != this) node = node.getParent();
        return node != null;
    }

    private void place(Popup popup, Region content) {
        Bounds bounds = field.localToScreen(field.getBoundsInLocal());
        if (bounds == null) return;
        content.setPrefWidth(HITS_WIDTH);
        popup.show(field, bounds.getMinX(), bounds.getMaxY() + 4);
    }

    @Override public void close() {
        closed = true;
        leave();
        elsewhere.close();
        news.close();
    }
}
