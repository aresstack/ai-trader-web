package demo.ui.fx.panel;

import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.workspace.ColourGroup;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.present.Setting;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.InstrumentCodeLink;
import demo.ui.fx.ui.WindowTitle;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.event.Event;
import javafx.event.EventHandler;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * What every window that shows an instrument has before its name in the title bar: a chain and the instrument's
 * code. A click on the code turns it into a search field in its place, until the user chooses an instrument or
 * turns to something else; a window without an instrument has the field there from the start. The chain says how
 * the window comes by its instrument, and its menu changes that:
 * <ul>
 * <li>plain: the window follows the one the user works in,</li>
 * <li>in a colour: it shows what the other windows of this colour show,</li>
 * <li>crossed out: it has an instrument of its own.</li>
 * </ul>
 */
final class InstrumentTitle extends HBox implements WindowTitle.Lead {
    static final String FOLLOW = "Verknüpft mit dem aktiven Fenster";
    static final String UNLINKED = "Unverknüpft";
    static final String GROUP = "Gruppe ";
    /** Style class of a chain that wears a colour, together with {@link #colourStyle}. */
    private static final String IN_GROUP = "in-group";

    private final FxWorkspace workspace;
    private final IconButton chain = new IconButton(Icons.LINK, FOLLOW);
    private final InstrumentCodeLink code;
    private final CompactInstrumentSearch search;
    /** The instrument by the name people know it by. */
    private final UnaryOperator<Instrument> known;
    private final ContextMenu menu = new ContextMenu();
    /** The share behind the warrant the code stands for, while the window shows that one, and what it has to do with it. */
    private final ReadOnlyStringWrapper subject = new ReadOnlyStringWrapper(""), explanation = new ReadOnlyStringWrapper("");
    /** Belongs to the code and gives way with it; null for none. */
    private Node beside;
    private PanelState state;
    /** The code gave way to the search field. */
    private boolean searching;
    /** The scene watched for the user turning to something else. */
    private Scene watched;
    /** After the release, not on the press: the bar gets narrower again, and a button in it must not slip away under the mouse. */
    private final EventHandler<MouseEvent> releasedElsewhere = event -> {
        if (!within(event.getTarget())) Platform.runLater(this::leave);
    };
    private final ChangeListener<Node> focusElsewhere = (observable, before, owner) -> {
        if (!within(owner)) leave();
    };

    /**
     * @param search what the user looks for another instrument with; {@code onChosen} gets the one chosen
     * @param links  knows what a warrant or a certificate refers to
     */
    InstrumentTitle(PanelState state, FxWorkspace workspace, CompactInstrumentSearch search, UnaryOperator<Instrument> known,
                    ProductLinks links, Consumer<Instrument> onChosen) {
        super(2);
        this.workspace = workspace;
        this.code = new InstrumentCodeLink(this::choose, links);
        this.search = search.inTitle();
        this.known = known;
        getStyleClass().add("instrument-title");
        setAlignment(Pos.CENTER_LEFT);
        chain.setId("window-link-" + state.panelId());
        chain.getStyleClass().add("window-link");
        chain.setFocusTraversable(true);
        chain.setAccessibleText("Verknüpfung");
        AdvisorMay.choose(chain, this::menuItems).setOnAction(event -> openMenu());
        chain.addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() != KeyCode.ENTER && event.getCode() != KeyCode.DOWN) return;
            openMenu();
            event.consume();
        });
        // Which window leads changes without this one: ask when the tooltip opens.
        chain.getTooltip().setOnShowing(event -> chain.setTooltipText(linkage()));
        code.setId("instrument-code-" + state.panelId());
        search.field().setAccessibleText(Setting.INSTRUMENT);
        search.setOnChosen(instrument -> {
            leave();
            onChosen.accept(instrument);
        });
        search.finder().setOnCancelled(this::leave);
        // Two quick clicks in here are not a double click on the bar, which would maximize the window.
        addEventHandler(MouseEvent.MOUSE_CLICKED, Event::consume);
        sceneProperty().addListener((observable, before, scene) -> leave());
        getChildren().addAll(chain, code);
        apply(state);
        arrange();
    }

    InstrumentCodeLink code() {
        return code;
    }

    CompactInstrumentSearch search() {
        return search;
    }

    /** Turns the code into the search field, ready to type in. */
    void choose() {
        if (!searching && getScene() != null) {
            searching = true;
            arrange();
            watched = getScene();
            watched.addEventFilter(MouseEvent.MOUSE_RELEASED, releasedElsewhere);
            watched.focusOwnerProperty().addListener(focusElsewhere);
        }
        search.focus();
    }

    /** Shows the code again; without a choice the window keeps the instrument it has. */
    private void leave() {
        search.hide();
        if (watched != null) {
            watched.removeEventFilter(MouseEvent.MOUSE_RELEASED, releasedElsewhere);
            watched.focusOwnerProperty().removeListener(focusElsewhere);
            watched = null;
        }
        if (!searching) return;
        searching = false;
        search.field().clear();
        boolean focused = getScene() != null && within(getScene().getFocusOwner());
        arrange();
        // Else the focus would go to whatever comes next in the window.
        if (focused && code.getParent() == this) code.requestFocus();
    }

    private void arrange() {
        Node shown = searching || code.instrument() == null ? search : code;
        if (getChildren().get(1) != shown) getChildren().set(1, shown);
        if (beside == null) return;
        if (shown != code) getChildren().remove(beside);
        else if (!getChildren().contains(beside)) getChildren().add(beside);
    }

    /** Something that belongs to the code, directly behind it. */
    void setBeside(Node node) {
        beside = node;
        arrange();
    }

    private boolean within(Object target) {
        Node node = target instanceof Node inside ? inside : null;
        while (node != null && node != search) node = node.getParent();
        return node != null;
    }

    IconButton chain() {
        return chain;
    }

    /** Shows how the window is linked now. */
    void apply(PanelState updated) {
        state = updated;
        chain.setIcon(state.linked() ? Icons.LINK : Icons.LINK_OFF);
        chain.getStyleClass().removeIf(style -> style.equals(IN_GROUP) || style.startsWith("link-"));
        state.colour().ifPresent(colour -> chain.getStyleClass().addAll(IN_GROUP, colourStyle(colour)));
        chain.setTooltipText(linkage());
        chain.setAccessibleHelp(linkage());
    }

    /** The instrument the window shows or waits for; null for none. */
    void show(Instrument instrument) {
        code.show(instrument == null ? null : known.apply(instrument));
        arrange();
    }

    /** What the window shows when it is not the instrument itself, and why; both empty when it is. */
    void about(String name, String why) {
        subject.set(name);
        explanation.set(why);
    }

    @Override public ObservableValue<String> subject() {
        return subject.getReadOnlyProperty();
    }

    @Override public ObservableValue<String> explanation() {
        return explanation.getReadOnlyProperty();
    }

    private static String colourStyle(ColourGroup colour) {
        return "link-" + colour.name().toLowerCase(Locale.ROOT);
    }

    /** The state of the chain in a few words. */
    String linkage() {
        if (state.followsFocus()) {
            return FOLLOW + workspace.leadingWindow().filter(leader -> !leader.panelId().equals(state.panelId()))
                    .map(leader -> ": " + WindowTitle.text(name(workspace.instrument(leader.selectionGroup())), leader.kind().label())).orElse("");
        }
        return state.colour().map(colour -> GROUP + colour.label() + ": zeigt dasselbe Wertpapier wie alle Fenster dieser Farbe")
                .orElse(UNLINKED + ": behält sein eigenes Wertpapier");
    }

    void openMenu() {
        menu.getItems().setAll(menuItems());
        menu.show(chain, Side.BOTTOM, 0, 0);
    }

    void close() {
        menu.hide();
        leave();
    }

    /** Every way the window can come by its instrument, each with the chain the window has then. */
    List<MenuItem> menuItems() {
        List<MenuItem> items = new ArrayList<>();
        items.add(item(FOLLOW, chainIcon(null, true), state.followsFocus(), WorkspaceState.FOCUS_GROUP, false));
        items.add(new SeparatorMenuItem());
        for (ColourGroup colour : ColourGroup.values()) {
            boolean worn = state.colour().filter(colour::equals).isPresent();
            Optional<Instrument> shown = worn ? workspace.instrument(state.selectionGroup())
                    : workspace.instrumentOf(colour, state.panelId());
            items.add(item(withInstrument(GROUP + colour.label(), shown), chainIcon(colour, true), worn, colour.id(), false));
        }
        items.add(new SeparatorMenuItem());
        Optional<Instrument> shown = workspace.instrument(state.selectionGroup());
        Optional<Instrument> own = workspace.instrument(PanelState.ownGroup(state.panelId()));
        // The instrument the window had last when it was unlinked; without one it keeps what it shows.
        items.add(item(withInstrument(UNLINKED, own.or(() -> shown)), chainIcon(null, false), !state.linked(), null, false));
        boolean other = state.linked() && own.isPresent() && shown.filter(now -> !now.sameAs(own.get())).isPresent();
        if (other) items.add(item(withInstrument(UNLINKED, shown), chainIcon(null, false), false, null, true));
        return items;
    }

    private MenuItem item(String text, Node icon, boolean selected, String group, boolean keepShown) {
        RadioMenuItem item = new RadioMenuItem(text);
        item.setGraphic(icon);
        item.setSelected(selected);
        item.setOnAction(event -> {
            if (!selected) workspace.execute(new WorkspaceCommand.LinkPanel(state.panelId(), group, keepShown));
        });
        return item;
    }

    /** The chain as it stands in the title, for the menu. */
    private static Node chainIcon(ColourGroup colour, boolean linked) {
        StackPane icon = new StackPane(Icons.of(linked ? Icons.LINK : Icons.LINK_OFF, 12));
        icon.getStyleClass().add("window-link-sample");
        if (colour != null) icon.getStyleClass().addAll(IN_GROUP, colourStyle(colour));
        return icon;
    }

    private String withInstrument(String text, Optional<Instrument> instrument) {
        return instrument.isEmpty() ? text : text + " " + WindowTitle.DASH + " " + name(instrument);
    }

    private String name(Optional<Instrument> instrument) {
        return instrument.map(known).map(Instrument::name).orElse("");
    }
}
