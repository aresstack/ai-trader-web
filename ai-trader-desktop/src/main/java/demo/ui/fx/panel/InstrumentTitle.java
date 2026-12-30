package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.ColourGroup;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.InstrumentCodeLink;
import demo.ui.fx.ui.WindowTitle;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * What every window that shows an instrument has before its name in the title bar: a chain and the instrument's
 * code. The code is a link to choose another instrument. The chain says how the window comes by its instrument,
 * and its menu changes that:
 * <ul>
 * <li>plain: the window follows the one the user works in,</li>
 * <li>in a colour: it shows what the other windows of this colour show,</li>
 * <li>crossed out: it has an instrument of its own.</li>
 * </ul>
 */
final class InstrumentTitle extends HBox {
    static final String FOLLOW = "Verknüpft mit dem aktiven Fenster";
    static final String UNLINKED = "Unverknüpft";
    static final String GROUP = "Gruppe ";
    /** Style class of a chain that wears a colour, together with {@link #colourStyle}. */
    private static final String IN_GROUP = "in-group";

    private final FxWorkspace workspace;
    private final IconButton chain = new IconButton(Icons.LINK, FOLLOW);
    private final InstrumentCodeLink code;
    private final ContextMenu menu = new ContextMenu();
    private PanelState state;

    /** @param onChoose opens the search for another instrument */
    InstrumentTitle(PanelState state, FxWorkspace workspace, Runnable onChoose) {
        super(2);
        this.workspace = workspace;
        getStyleClass().add("instrument-title");
        setAlignment(Pos.CENTER_LEFT);
        chain.setId("window-link-" + state.panelId());
        chain.getStyleClass().add("window-link");
        chain.setFocusTraversable(true);
        chain.setOnAction(event -> openMenu());
        chain.addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() != KeyCode.ENTER && event.getCode() != KeyCode.DOWN) return;
            openMenu();
            event.consume();
        });
        // Which window leads changes without this one: ask when the tooltip opens.
        chain.getTooltip().setOnShowing(event -> chain.setTooltipText(explanation()));
        code = new InstrumentCodeLink(onChoose);
        code.setId("instrument-code-" + state.panelId());
        getChildren().addAll(chain, code);
        apply(state);
    }

    /** The code of the window's instrument; the search opens under it. */
    InstrumentCodeLink code() {
        return code;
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
        chain.setTooltipText(explanation());
        chain.setAccessibleText(explanation());
    }

    /** The instrument the window shows or waits for; null for none. */
    void show(Instrument instrument) {
        code.show(instrument);
    }

    private static String colourStyle(ColourGroup colour) {
        return "link-" + colour.name().toLowerCase(Locale.ROOT);
    }

    /** The state of the chain in a few words. */
    String explanation() {
        if (state.followsFocus()) {
            return FOLLOW + workspace.leadingWindow().filter(leader -> !leader.panelId().equals(state.panelId()))
                    .map(leader -> ": " + WindowTitle.text(name(workspace.instrument(leader.selectionGroup())), leader.kind().label())).orElse("");
        }
        return state.colour().map(colour -> GROUP + colour.label() + ": zeigt dasselbe Instrument wie alle Fenster dieser Farbe")
                .orElse(UNLINKED + ": behält sein eigenes Instrument");
    }

    void openMenu() {
        menu.getItems().setAll(menuItems());
        menu.show(chain, Side.BOTTOM, 0, 0);
    }

    void close() {
        menu.hide();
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
        javafx.scene.layout.StackPane icon = new javafx.scene.layout.StackPane(Icons.of(linked ? Icons.LINK : Icons.LINK_OFF, 12));
        icon.getStyleClass().add("window-link-sample");
        if (colour != null) icon.getStyleClass().addAll(IN_GROUP, colourStyle(colour));
        return icon;
    }

    private static String withInstrument(String text, Optional<Instrument> instrument) {
        return instrument.map(shown -> text + " " + WindowTitle.DASH + " " + name(Optional.of(shown))).orElse(text);
    }

    private static String name(Optional<Instrument> instrument) {
        return instrument.map(Instrument::name).orElse("");
    }
}
