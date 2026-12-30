package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.ColourGroup;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.MarketScope;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.WindowTitle;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The chain at the left of a window's title bar. It says what the window has in common with the others, and its
 * menu changes that. A window that shows an instrument
 * <ul>
 * <li>follows the one the user works in, with a plain chain,</li>
 * <li>shows what the other windows of its colour show, with a coloured one,</li>
 * <li>has an instrument of its own, with one that is crossed out.</li>
 * </ul>
 * With a list it is the same the other way round: what the user picks there, or narrows it to, is meant for all
 * linked windows, for those of the colour, or for no other one.
 */
final class WindowChain extends IconButton {
    static final String FOLLOW = "Verknüpft mit dem aktiven Fenster";
    static final String LINKED = "Verknüpft";
    static final String UNLINKED = "Unverknüpft";
    static final String GROUP = "Gruppe ";
    /** Style class of a chain that wears a colour, together with {@link #colourStyle}. */
    private static final String IN_GROUP = "in-group";

    private final FxWorkspace workspace;
    /** The instrument by the name people know it by. */
    private final UnaryOperator<Instrument> known;
    private final ContextMenu menu = new ContextMenu();
    private PanelState state;

    WindowChain(PanelState state, FxWorkspace workspace, UnaryOperator<Instrument> known) {
        super(Icons.LINK, FOLLOW);
        this.workspace = workspace;
        this.known = known;
        setId("window-link-" + state.panelId());
        getStyleClass().add("window-link");
        setFocusTraversable(true);
        setAccessibleText("Verknüpfung");
        AdvisorMay.choose(this, this::menuItems).setOnAction(event -> openMenu());
        addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() != KeyCode.ENTER && event.getCode() != KeyCode.DOWN) return;
            openMenu();
            event.consume();
        });
        // Which window leads changes without this one: ask when the tooltip opens.
        getTooltip().setOnShowing(event -> setTooltipText(explanation()));
        apply(state);
    }

    /** Shows how the window is linked now. */
    void apply(PanelState updated) {
        state = updated;
        setIcon(state.linked() ? Icons.LINK : Icons.LINK_OFF);
        getStyleClass().removeIf(style -> style.equals(IN_GROUP) || style.startsWith("link-"));
        state.colour().ifPresent(colour -> getStyleClass().addAll(IN_GROUP, colourStyle(colour)));
        setTooltipText(explanation());
        setAccessibleHelp(explanation());
    }

    private static String colourStyle(ColourGroup colour) {
        return "link-" + colour.name().toLowerCase(Locale.ROOT);
    }

    /** The state of the chain in a few words. */
    String explanation() {
        if (!state.kind().instrumentBound()) return ofAList();
        if (state.followsFocus()) {
            return FOLLOW + workspace.leadingWindow().filter(leader -> !leader.panelId().equals(state.panelId()))
                    .map(leader -> ": " + WindowTitle.text(name(workspace.instrument(leader.selectionGroup())), leader.kind().label())).orElse("");
        }
        return state.colour().map(colour -> GROUP + colour.label() + ": zeigt dasselbe Wertpapier wie alle Fenster dieser Farbe")
                .orElse(UNLINKED + ": behält sein eigenes Wertpapier");
    }

    private String ofAList() {
        if (state.followsFocus()) return LINKED + ": Was du hier wählst, gilt für alle verknüpften Fenster";
        return state.colour().map(colour -> GROUP + colour.label() + ": Was du hier wählst, gilt für die Fenster dieser Farbe")
                .orElse(UNLINKED + (state.kind().narrowedBy().isEmpty() ? ": Was du hier wählst, ändert kein anderes Fenster"
                        : ": behält seine eigene Auswahl"));
    }

    void openMenu() {
        menu.getItems().setAll(menuItems());
        menu.show(this, Side.BOTTOM, 0, 0);
    }

    void close() {
        menu.hide();
    }

    /** Every link the window can have, each with the chain it has then and what it shows with it. */
    List<MenuItem> menuItems() {
        boolean list = !state.kind().instrumentBound();
        MarketScope scope = workspace.state().scopeOf(state);
        List<MenuItem> items = new ArrayList<>();
        items.add(item(list ? LINKED : FOLLOW, chainIcon(null, true), state.followsFocus(), WorkspaceState.FOCUS_GROUP, false));
        items.add(new SeparatorMenuItem());
        for (ColourGroup colour : ColourGroup.values()) {
            boolean worn = state.colour().filter(colour::equals).isPresent();
            Optional<Instrument> shown = worn ? workspace.instrument(state.selectionGroup())
                    : workspace.instrumentOf(colour, state.panelId());
            MarketScope narrowed = worn ? scope : workspace.scopeOf(colour, state.panelId()).only(state.kind().narrowedBy());
            items.add(item(with(GROUP + colour.label(), shown, narrowed), chainIcon(colour, true), worn, colour.id(), false));
        }
        items.add(new SeparatorMenuItem());
        if (list) {
            // It keeps the place and the line of business it is narrowed to; an instrument it only passes on.
            items.add(item(with(UNLINKED, Optional.empty(), scope), chainIcon(null, false), !state.linked(), null, false));
            return items;
        }
        Optional<Instrument> shown = workspace.instrument(state.selectionGroup());
        Optional<Instrument> own = workspace.instrument(PanelState.ownGroup(state.panelId()));
        // The instrument the window had last when it was unlinked; without one it keeps what it shows.
        items.add(item(with(UNLINKED, own.or(() -> shown), scope), chainIcon(null, false), !state.linked(), null, false));
        boolean other = state.linked() && own.isPresent() && shown.filter(now -> !now.sameAs(own.get())).isPresent();
        if (other) items.add(item(with(UNLINKED, shown, scope), chainIcon(null, false), false, null, true));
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

    private String with(String text, Optional<Instrument> instrument, MarketScope scope) {
        String shown = Stream.of(name(instrument), scope.name()).filter(part -> !part.isEmpty()).collect(Collectors.joining(", "));
        return shown.isEmpty() ? text : text + " " + WindowTitle.DASH + " " + shown;
    }

    private String name(Optional<Instrument> instrument) {
        return instrument.map(known).map(Instrument::name).orElse("");
    }
}
